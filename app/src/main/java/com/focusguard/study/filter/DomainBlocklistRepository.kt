package com.focusguard.study.filter

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

data class FilterSource(
    val id: String,
    val name: String,
    val url: String,
    val isBuiltIn: Boolean,
    val enabled: Boolean,
    val domainCount: Int,
    val lastUpdated: Long,
    val lastError: String
)

data class BlocklistUiState(
    val sources: List<FilterSource> = emptyList(),
    val totalBlockedDomains: Int = 0,
    val isBusy: Boolean = false,
    val statusMessage: String = "",
    val lastUpdatedAll: Long = 0L
)

/**
 * AdGuard-Home-style streaming domain blocklist engine backed by indexed SQLite.
 * Handles 1.2M+ domains with <1MB RAM usage and fast suffix-walk lookups.
 */
class DomainBlocklistRepository private constructor(context: Context) {

    private val appContext: Context = context.applicationContext ?: context
    private val dbHelper = BlocklistDatabaseHelper(appContext)
    private val prefs: SharedPreferences = resolvePrefs(appContext)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeMutex = Mutex()

    private val _uiState = MutableStateFlow(BlocklistUiState())
    val uiState: StateFlow<BlocklistUiState> = _uiState.asStateFlow()

    @Volatile
    private var enabledSourceIds: Set<String> = emptySet()

    // Tiny bounded LRU-like negative cache for hot domains to avoid repeated disk lookups
    private val recentLookupCache = ConcurrentHashMap<String, Boolean>()

    companion object {
        private const val TAG = "FocusGuard_Blocklist"
        private const val PREFS_NAME = "focus_guard_blocklist_prefs"
        private const val KEY_SEEDED_VERSION = "builtin_adult_seeded_version"
        private const val KEY_LAST_UPDATE_ALL = "last_update_all_ms"
        private const val KEY_DEFAULTS_INIT = "default_sources_initialized"

        private const val BUILTIN_ID = "builtin_adult"
        private const val BUILTIN_ASSET_PATH = "blocklists/adult_blocklist.txt.bin"
        private const val BUILTIN_VERSION = 1
        private const val BATCH_SIZE = 10_000
        private const val MAX_CACHE_ENTRIES = 512

        private val PROTECTED_ROOT_DOMAINS = setOf(
            "google.com", "youtube.com", "youtu.be", "googleapis.com", "gstatic.com",
            "android.com", "gmail.com", "drive.google.com", "docs.google.com",
            "github.com", "github.io", "gitlab.com", "cloudflare.com", "pages.dev",
            "tumblr.com", "blogspot.com", "wordpress.com", "medium.com",
            "facebook.com", "instagram.com", "whatsapp.com", "twitter.com", "x.com",
            "reddit.com", "telegram.org", "t.me", "wikipedia.org", "wikimedia.org"
        )

        // Verified free community blocklists; pre-loaded as disabled so user enables whichever they want
        // (enabling is one-tap; disabling later requires Admin PIN).
        private val DEFAULT_URL_SOURCES = listOf(
            Triple(
                "preset_hagezi_nsfw",
                "HaGeZi NSFW List",
                "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/adblock/nsfw.txt"
            ),
            Triple(
                "preset_oisd_nsfw",
                "OISD NSFW Filter",
                "https://nsfw.oisd.nl/domainswild"
            ),
            Triple(
                "preset_oisd_nsfw_small",
                "OISD NSFW Small (Compact)",
                "https://nsfw-small.oisd.nl/domainswild"
            ),
            Triple(
                "preset_stevenblack_porn",
                "StevenBlack Porn Hosts",
                "https://raw.githubusercontent.com/StevenBlack/hosts/master/alternates/porn/hosts"
            ),
            Triple(
                "preset_blp_porn",
                "Block List Project – Porn",
                "https://blocklistproject.github.io/Lists/porn.txt"
            ),
            Triple(
                "preset_blp_gambling",
                "Block List Project – Gambling",
                "https://blocklistproject.github.io/Lists/gambling.txt"
            ),
            Triple(
                "preset_blp_abuse",
                "Block List Project – Abuse",
                "https://blocklistproject.github.io/Lists/abuse.txt"
            ),
            Triple(
                "preset_oisd_big",
                "OISD Big (Ads, Malware & Trackers)",
                "https://big.oisd.nl/domainswild"
            )
        )

        @Volatile
        private var instance: DomainBlocklistRepository? = null

        fun getInstance(context: Context): DomainBlocklistRepository {
            return instance ?: synchronized(this) {
                instance ?: DomainBlocklistRepository(context).also { instance = it }
            }
        }

        fun getInstanceOrNull(): DomainBlocklistRepository? = instance

        private fun resolvePrefs(context: Context): SharedPreferences {
            val deCtx = try {
                context.createDeviceProtectedStorageContext()
            } catch (_: Exception) {
                context
            }
            return deCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }

        /**
         * Parses a single line from plain-domain, hosts, or Adblock filter files.
         * Returns normalized lowercase domain, or null if the line should be skipped.
         */
        internal fun parseFilterLine(rawLine: String): String? {
            var line = rawLine.trim()
            if (line.isEmpty()) return null
            if (line.startsWith("#") || line.startsWith("!") || line.startsWith(";") ||
                line.startsWith("//") || line.startsWith("@@")
            ) {
                return null
            }

            // Strip inline comments
            val hashIdx = line.indexOf('#')
            if (hashIdx > 0) line = line.substring(0, hashIdx).trim()

            // Hosts format: "0.0.0.0 domain.com" or "127.0.0.1 domain.com"
            if (line.startsWith("0.0.0.0") || line.startsWith("127.0.0.1") || line.startsWith("::")) {
                val parts = line.split(Regex("\\s+"))
                if (parts.size < 2) return null
                line = parts[1].trim()
            }

            // Adblock format: "||domain.com^" or "||domain.com^$options"
            if (line.startsWith("||")) {
                line = line.removePrefix("||")
                val caretIdx = line.indexOfAny(charArrayOf('^', '/', '$', '*'))
                if (caretIdx >= 0) {
                    line = line.substring(0, caretIdx)
                }
            } else if (line.startsWith("*.")) {
                line = line.removePrefix("*.")
            } else if (line.contains("/") || line.contains("$") || line.contains(" ")) {
                return null
            }

            val domain = line.trim().lowercase(Locale.US).trimEnd('.')
            if (domain.isEmpty() || domain.length > 253 || !domain.contains('.')) return null
            if (domain == "localhost" || domain == "localdomain" || domain.endsWith(".local")) return null
            if (PROTECTED_ROOT_DOMAINS.contains(domain)) return null

            // Fast character sanity check (avoid heavy regex inside 1.2M-line loop)
            var hasAlpha = false
            for (ch in domain) {
                val valid = (ch in 'a'..'z') || (ch in '0'..'9') || ch == '-' || ch == '.'
                if (!valid) return null
                if (ch in 'a'..'z') hasAlpha = true
            }
            if (!hasAlpha || domain.startsWith(".") || domain.startsWith("-")) return null
            return domain
        }
    }

    init {
        scope.launch {
            try {
                ensureDefaultSourcesExist()
                refreshState()
            } catch (e: Exception) {
                Log.w(TAG, "Background init notice: ${e.message}")
            }
        }
    }

    /**
     * Fast suffix-walk lookup against indexed SQLite.
     * e.g. "a.b.site.com" checks "a.b.site.com", "b.site.com", "site.com".
     */
    fun isDomainBlocked(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase(Locale.US).split(":")[0].trimEnd('.')
        if (host.isEmpty() || !host.contains('.')) return false

        val activeIds = enabledSourceIds
        if (activeIds.isEmpty()) return false

        recentLookupCache[host]?.let { return it }

        val candidates = ArrayList<String>(4)
        var current = host
        while (current.contains('.')) {
            candidates.add(current)
            val dot = current.indexOf('.')
            if (dot < 0 || dot >= current.length - 1) break
            current = current.substring(dot + 1)
            if (!current.contains('.')) break
        }
        if (candidates.isEmpty()) return false

        val blocked = try {
            val db = dbHelper.readableDatabase
            val placeholders = candidates.joinToString(",") { "?" }
            val sql = """
                SELECT 1 FROM ${BlocklistDatabaseHelper.TABLE_DOMAINS} bd
                INNER JOIN ${BlocklistDatabaseHelper.TABLE_SOURCES} fs
                    ON bd.${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID} = fs.${BlocklistDatabaseHelper.COL_SOURCE_ID}
                WHERE bd.${BlocklistDatabaseHelper.COL_DOMAIN} IN ($placeholders)
                    AND fs.${BlocklistDatabaseHelper.COL_SOURCE_ENABLED} = 1
                LIMIT 1
            """.trimIndent()
            db.rawQuery(sql, candidates.toTypedArray()).use { cursor ->
                cursor.moveToFirst()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Lookup notice for $host: ${e.message}")
            false
        }

        if (recentLookupCache.size >= MAX_CACHE_ENTRIES) {
            recentLookupCache.clear()
        }
        recentLookupCache[host] = blocked
        return blocked
    }

    /**
     * Triggers one-time background seeding of the bundled compressed adult_blocklist.txt.gz.
     */
    fun ensureBuiltInSeededAsync() {
        scope.launch {
            seedBuiltInIfNeeded()
        }
    }

    private suspend fun seedBuiltInIfNeeded() {
        writeMutex.withLock {
            try {
                val seededVersion = prefs.getInt(KEY_SEEDED_VERSION, 0)
                val existingCount = getSourceDomainCount(BUILTIN_ID)
                if (seededVersion == BUILTIN_VERSION && existingCount > 0) {
                    return
                }

                updateUiBusy(true, "Seeding built-in blocklist...")
                val progressiveFirstSeed = existingCount == 0
                val count = appContext.assets.open(BUILTIN_ASSET_PATH).use { rawStream ->
                    GZIPInputStream(rawStream).use { gzStream ->
                        if (progressiveFirstSeed) {
                            // Progressive commit: domains become active immediately chunk-by-chunk
                            importStreamProgressive(
                                sourceId = BUILTIN_ID,
                                inputStream = gzStream,
                                progressLabel = "Seeding built-in"
                            )
                        } else {
                            // Existing data present: atomic swap keeps old list intact during upgrade
                            importStreamAtomically(
                                sourceId = BUILTIN_ID,
                                inputStream = gzStream,
                                progressLabel = "Updating built-in"
                            )
                        }
                    }
                }
                if (count > 0) {
                    prefs.edit().putInt(KEY_SEEDED_VERSION, BUILTIN_VERSION).apply()
                    updateUiBusy(false, "Built-in list ready ($count domains)")
                } else {
                    updateUiBusy(false, "Built-in seed failed: 0 domains imported")
                }
                recentLookupCache.clear()
                refreshState()
            } catch (e: Exception) {
                Log.e(TAG, "Built-in seed failed: ${e.message}", e)
                updateSourceError(BUILTIN_ID, e.message ?: "Seed error")
                updateUiBusy(false, "Built-in seed error: ${e.message}")
                refreshState()
            }
        }
    }

    /**
     * Adds a new filter subscription URL (no PIN required: one-way hardening).
     */
    fun addCustomUrl(nameRaw: String, urlRaw: String): Result<FilterSource> {
        val url = urlRaw.trim()
        val lowerUrl = url.lowercase(Locale.US)
        if (!lowerUrl.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Only valid https:// URLs are allowed."))
        }
        val cleanName = nameRaw.trim().ifEmpty {
            try {
                URL(url).host.ifEmpty { "Custom Filter" }
            } catch (_: Exception) {
                "Custom Filter"
            }
        }

        val currentSources = loadSources()
        if (currentSources.any { it.url.equals(url, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("This URL is already in the list."))
        }

        val id = "custom_${UUID.randomUUID().toString().take(8)}"
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put(BlocklistDatabaseHelper.COL_SOURCE_ID, id)
            put(BlocklistDatabaseHelper.COL_SOURCE_NAME, cleanName)
            put(BlocklistDatabaseHelper.COL_SOURCE_URL, url)
            put(BlocklistDatabaseHelper.COL_SOURCE_BUILTIN, 0)
            put(BlocklistDatabaseHelper.COL_SOURCE_ENABLED, 1)
            put(BlocklistDatabaseHelper.COL_SOURCE_COUNT, 0)
            put(BlocklistDatabaseHelper.COL_SOURCE_UPDATED, 0L)
            put(BlocklistDatabaseHelper.COL_SOURCE_ERROR, "")
        }
        db.insertWithOnConflict(
            BlocklistDatabaseHelper.TABLE_SOURCES,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
        recentLookupCache.clear()
        refreshState()
        return Result.success(
            FilterSource(id, cleanName, url, false, true, 0, 0L, "")
        )
    }

    /**
     * Enables or disables a source. Caller MUST verify Admin PIN before disabling!
     */
    fun setSourceEnabled(sourceId: String, enabled: Boolean): Boolean {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put(BlocklistDatabaseHelper.COL_SOURCE_ENABLED, if (enabled) 1 else 0)
        }
        val updated = db.update(
            BlocklistDatabaseHelper.TABLE_SOURCES,
            values,
            "${BlocklistDatabaseHelper.COL_SOURCE_ID} = ?",
            arrayOf(sourceId)
        ) > 0
        if (updated) {
            recentLookupCache.clear()
            refreshState()
        }
        return updated
    }

    /**
     * Removes a non-built-in source and its domains. Caller MUST verify Admin PIN first!
     */
    fun removeCustomSource(sourceId: String): Boolean {
        if (sourceId == BUILTIN_ID) return false
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        return try {
            db.delete(
                BlocklistDatabaseHelper.TABLE_DOMAINS,
                "${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID} = ?",
                arrayOf(sourceId)
            )
            val rows = db.delete(
                BlocklistDatabaseHelper.TABLE_SOURCES,
                "${BlocklistDatabaseHelper.COL_SOURCE_ID} = ? AND ${BlocklistDatabaseHelper.COL_SOURCE_BUILTIN} = 0",
                arrayOf(sourceId)
            )
            db.setTransactionSuccessful()
            recentLookupCache.clear()
            refreshState()
            rows > 0
        } catch (e: Exception) {
            Log.e(TAG, "Failed to remove source $sourceId: ${e.message}", e)
            false
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Non-blocking UI-safe wrappers (run on Dispatchers.IO so UI thread never hits ANR).
     */
    fun addCustomUrlAsync(nameRaw: String, urlRaw: String, onDone: (Result<FilterSource>) -> Unit) {
        scope.launch {
            val result = addCustomUrl(nameRaw, urlRaw)
            launch(Dispatchers.Main) { onDone(result) }
        }
    }

    fun setSourceEnabledAsync(sourceId: String, enabled: Boolean, onDone: ((Boolean) -> Unit)? = null) {
        scope.launch {
            val ok = setSourceEnabled(sourceId, enabled)
            if (onDone != null) {
                launch(Dispatchers.Main) { onDone(ok) }
            }
        }
    }

    fun removeCustomSourceAsync(sourceId: String, onDone: ((Boolean) -> Unit)? = null) {
        scope.launch {
            val ok = removeCustomSource(sourceId)
            if (onDone != null) {
                launch(Dispatchers.Main) { onDone(ok) }
            }
        }
    }

    fun refreshStateAsync() {
        scope.launch {
            refreshState()
        }
    }

    /**
     * One-click update for all enabled URL sources (also ensures built-in list is seeded).
     */
    fun updateAllEnabledSourcesAsync() {
        scope.launch {
            seedBuiltInIfNeeded()
            writeMutex.withLock {
                val urlSources = loadSources().filter { !it.isBuiltIn && it.enabled && it.url.isNotBlank() }
                if (urlSources.isEmpty()) {
                    updateUiBusy(false, "No enabled filter URLs to update.")
                    return@withLock
                }

                var successCount = 0
                var failCount = 0
                urlSources.forEachIndexed { index, source ->
                    updateUiBusy(true, "Updating ${index + 1}/${urlSources.size}: ${source.name}...")
                    val ok = downloadAndUpdateSource(source)
                    if (ok) successCount++ else failCount++
                }

                prefs.edit().putLong(KEY_LAST_UPDATE_ALL, System.currentTimeMillis()).apply()
                recentLookupCache.clear()
                val summary = if (failCount == 0) {
                    "Updated $successCount filter list(s) successfully."
                } else {
                    "Updated $successCount list(s), $failCount failed."
                }
                updateUiBusy(false, summary)
                refreshState()
            }
        }
    }

    private fun downloadAndUpdateSource(source: FilterSource): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(source.url)
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("User-Agent", "FocusGuard-Android/1.0")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }

            val rawStream = conn.inputStream
            val stream = if ("gzip".equals(conn.contentEncoding, ignoreCase = true)) {
                GZIPInputStream(rawStream)
            } else {
                rawStream
            }

            val count = stream.use { input ->
                importStreamAtomically(
                    sourceId = source.id,
                    inputStream = input,
                    progressLabel = "Updating ${source.name}"
                )
            }
            if (count <= 0) {
                updateSourceError(source.id, "Empty or invalid filter file")
                false
            } else {
                true
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed updating ${source.name}: ${e.message}", e)
            updateSourceError(source.id, e.message ?: "Download failed")
            false
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * First-time progressive seed: commits each batch directly into sourceId so
     * domains start getting blocked immediately without waiting for all 1.22M rows.
     */
    private fun importStreamProgressive(
        sourceId: String,
        inputStream: InputStream,
        progressLabel: String
    ): Int {
        val db = dbHelper.writableDatabase
        var inserted = 0
        val insertSql =
            "INSERT OR IGNORE INTO ${BlocklistDatabaseHelper.TABLE_DOMAINS} " +
                "(${BlocklistDatabaseHelper.COL_DOMAIN}, ${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID}) VALUES (?, ?)"

        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 32 * 1024).use { reader ->
            val stmt = db.compileStatement(insertSql)
            var inBatch = 0
            db.beginTransaction()
            try {
                while (true) {
                    val line = reader.readLine() ?: break
                    val domain = parseFilterLine(line) ?: continue
                    stmt.clearBindings()
                    stmt.bindString(1, domain)
                    stmt.bindString(2, sourceId)
                    stmt.executeInsert()
                    inserted++
                    inBatch++
                    if (inBatch >= BATCH_SIZE) {
                        db.setTransactionSuccessful()
                        db.endTransaction()
                        val values = ContentValues().apply {
                            put(BlocklistDatabaseHelper.COL_SOURCE_COUNT, inserted)
                            put(BlocklistDatabaseHelper.COL_SOURCE_UPDATED, System.currentTimeMillis())
                            put(BlocklistDatabaseHelper.COL_SOURCE_ERROR, "")
                        }
                        db.update(
                            BlocklistDatabaseHelper.TABLE_SOURCES,
                            values,
                            "${BlocklistDatabaseHelper.COL_SOURCE_ID} = ?",
                            arrayOf(sourceId)
                        )
                        recentLookupCache.clear()
                        if (inserted == BATCH_SIZE || inserted % 50_000 == 0) {
                            refreshState()
                            updateUiBusy(true, "$progressLabel: $inserted domains active...")
                        }
                        Thread.sleep(5L)
                        db.beginTransaction()
                        inBatch = 0
                    }
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
                stmt.close()
            }
        }

        if (inserted > 0) {
            val values = ContentValues().apply {
                put(BlocklistDatabaseHelper.COL_SOURCE_COUNT, inserted)
                put(BlocklistDatabaseHelper.COL_SOURCE_UPDATED, System.currentTimeMillis())
                put(BlocklistDatabaseHelper.COL_SOURCE_ERROR, "")
            }
            db.update(
                BlocklistDatabaseHelper.TABLE_SOURCES,
                values,
                "${BlocklistDatabaseHelper.COL_SOURCE_ID} = ?",
                arrayOf(sourceId)
            )
            recentLookupCache.clear()
            refreshState()
        }
        return inserted
    }

    /**
     * Streams lines into a temporary source_id in batched transactions, then atomically swaps.
     * Existing domains remain intact if parsing or download fails mid-way.
     */
    private fun importStreamAtomically(
        sourceId: String,
        inputStream: InputStream,
        progressLabel: String
    ): Int {
        val db = dbHelper.writableDatabase
        val tmpId = "__tmp__$sourceId"
        var inserted = 0

        // Clean any leftover temp rows
        db.delete(
            BlocklistDatabaseHelper.TABLE_DOMAINS,
            "${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID} = ?",
            arrayOf(tmpId)
        )

        val insertSql =
            "INSERT OR IGNORE INTO ${BlocklistDatabaseHelper.TABLE_DOMAINS} " +
                "(${BlocklistDatabaseHelper.COL_DOMAIN}, ${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID}) VALUES (?, ?)"

        try {
            BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8), 32 * 1024).use { reader ->
                val stmt = db.compileStatement(insertSql)
                var inBatch = 0
                db.beginTransaction()
                try {
                    while (true) {
                        val line = reader.readLine() ?: break
                        val domain = parseFilterLine(line) ?: continue
                        stmt.clearBindings()
                        stmt.bindString(1, domain)
                        stmt.bindString(2, tmpId)
                        stmt.executeInsert()
                        inserted++
                        inBatch++
                        if (inBatch >= BATCH_SIZE) {
                            db.setTransactionSuccessful()
                            db.endTransaction()
                            if (inserted % 50_000 == 0) {
                                updateUiBusy(true, "$progressLabel: $inserted domains...")
                            }
                            // Briefly release writer lock so user toggles/deletes never stall
                            Thread.sleep(5L)
                            db.beginTransaction()
                            inBatch = 0
                        }
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                    stmt.close()
                }
            }

            if (inserted <= 0) {
                db.delete(
                    BlocklistDatabaseHelper.TABLE_DOMAINS,
                    "${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID} = ?",
                    arrayOf(tmpId)
                )
                return 0
            }

            // Atomic swap
            db.beginTransaction()
            try {
                db.delete(
                    BlocklistDatabaseHelper.TABLE_DOMAINS,
                    "${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID} = ?",
                    arrayOf(sourceId)
                )
                db.execSQL(
                    "UPDATE ${BlocklistDatabaseHelper.TABLE_DOMAINS} " +
                        "SET ${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID} = ? " +
                        "WHERE ${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID} = ?",
                    arrayOf(sourceId, tmpId)
                )
                val now = System.currentTimeMillis()
                val values = ContentValues().apply {
                    put(BlocklistDatabaseHelper.COL_SOURCE_COUNT, inserted)
                    put(BlocklistDatabaseHelper.COL_SOURCE_UPDATED, now)
                    put(BlocklistDatabaseHelper.COL_SOURCE_ERROR, "")
                }
                db.update(
                    BlocklistDatabaseHelper.TABLE_SOURCES,
                    values,
                    "${BlocklistDatabaseHelper.COL_SOURCE_ID} = ?",
                    arrayOf(sourceId)
                )
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            return inserted
        } catch (e: Exception) {
            try {
                db.delete(
                    BlocklistDatabaseHelper.TABLE_DOMAINS,
                    "${BlocklistDatabaseHelper.COL_DOMAIN_SOURCE_ID} = ?",
                    arrayOf(tmpId)
                )
            } catch (_: Exception) {
            }
            throw e
        }
    }

    private fun ensureDefaultSourcesExist() {
        val db = dbHelper.writableDatabase
        // Always ensure built-in row exists
        val builtInValues = ContentValues().apply {
            put(BlocklistDatabaseHelper.COL_SOURCE_ID, BUILTIN_ID)
            put(BlocklistDatabaseHelper.COL_SOURCE_NAME, "Built-in Adult Blocklist")
            put(BlocklistDatabaseHelper.COL_SOURCE_URL, "")
            put(BlocklistDatabaseHelper.COL_SOURCE_BUILTIN, 1)
            put(BlocklistDatabaseHelper.COL_SOURCE_ENABLED, 1)
            put(BlocklistDatabaseHelper.COL_SOURCE_COUNT, 0)
            put(BlocklistDatabaseHelper.COL_SOURCE_UPDATED, 0L)
            put(BlocklistDatabaseHelper.COL_SOURCE_ERROR, "")
        }
        db.insertWithOnConflict(
            BlocklistDatabaseHelper.TABLE_SOURCES,
            null,
            builtInValues,
            SQLiteDatabase.CONFLICT_IGNORE
        )

        // Use CONFLICT_IGNORE per preset so newly added presets appear for existing installs too
        DEFAULT_URL_SOURCES.forEach { (id, name, url) ->
            val values = ContentValues().apply {
                put(BlocklistDatabaseHelper.COL_SOURCE_ID, id)
                put(BlocklistDatabaseHelper.COL_SOURCE_NAME, name)
                put(BlocklistDatabaseHelper.COL_SOURCE_URL, url)
                put(BlocklistDatabaseHelper.COL_SOURCE_BUILTIN, 0)
                put(BlocklistDatabaseHelper.COL_SOURCE_ENABLED, 0)
                put(BlocklistDatabaseHelper.COL_SOURCE_COUNT, 0)
                put(BlocklistDatabaseHelper.COL_SOURCE_UPDATED, 0L)
                put(BlocklistDatabaseHelper.COL_SOURCE_ERROR, "")
            }
            db.insertWithOnConflict(
                BlocklistDatabaseHelper.TABLE_SOURCES,
                null,
                values,
                SQLiteDatabase.CONFLICT_IGNORE
            )
        }
    }

    private fun loadSources(): List<FilterSource> {
        val list = ArrayList<FilterSource>()
        val db = dbHelper.readableDatabase
        val cursor = db.rawQuery(
            """
            SELECT ${BlocklistDatabaseHelper.COL_SOURCE_ID},
                   ${BlocklistDatabaseHelper.COL_SOURCE_NAME},
                   ${BlocklistDatabaseHelper.COL_SOURCE_URL},
                   ${BlocklistDatabaseHelper.COL_SOURCE_BUILTIN},
                   ${BlocklistDatabaseHelper.COL_SOURCE_ENABLED},
                   ${BlocklistDatabaseHelper.COL_SOURCE_COUNT},
                   ${BlocklistDatabaseHelper.COL_SOURCE_UPDATED},
                   ${BlocklistDatabaseHelper.COL_SOURCE_ERROR}
            FROM ${BlocklistDatabaseHelper.TABLE_SOURCES}
            ORDER BY ${BlocklistDatabaseHelper.COL_SOURCE_BUILTIN} DESC, ${BlocklistDatabaseHelper.COL_SOURCE_NAME} ASC
            """.trimIndent(),
            null
        )
        cursor.use {
            while (it.moveToNext()) {
                list.add(
                    FilterSource(
                        id = it.getString(0),
                        name = it.getString(1),
                        url = it.getString(2),
                        isBuiltIn = it.getInt(3) == 1,
                        enabled = it.getInt(4) == 1,
                        domainCount = it.getInt(5),
                        lastUpdated = it.getLong(6),
                        lastError = it.getString(7) ?: ""
                    )
                )
            }
        }
        return list
    }

    private fun getSourceDomainCount(sourceId: String): Int {
        val db = dbHelper.readableDatabase
        return db.rawQuery(
            "SELECT ${BlocklistDatabaseHelper.COL_SOURCE_COUNT} FROM ${BlocklistDatabaseHelper.TABLE_SOURCES} WHERE ${BlocklistDatabaseHelper.COL_SOURCE_ID} = ?",
            arrayOf(sourceId)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun updateSourceError(sourceId: String, error: String) {
        try {
            val db = dbHelper.writableDatabase
            val values = ContentValues().apply {
                put(BlocklistDatabaseHelper.COL_SOURCE_ERROR, error.take(180))
            }
            db.update(
                BlocklistDatabaseHelper.TABLE_SOURCES,
                values,
                "${BlocklistDatabaseHelper.COL_SOURCE_ID} = ?",
                arrayOf(sourceId)
            )
        } catch (_: Exception) {
        }
    }

    private fun updateUiBusy(busy: Boolean, message: String) {
        val current = _uiState.value
        _uiState.value = current.copy(isBusy = busy, statusMessage = message)
    }

    fun refreshState() {
        try {
            val sources = loadSources()
            enabledSourceIds = sources.filter { it.enabled && it.domainCount > 0 }.map { it.id }.toSet()
            val totalSum = sources.filter { it.enabled }.sumOf { it.domainCount }
            val current = _uiState.value
            _uiState.value = current.copy(
                sources = sources,
                totalBlockedDomains = totalSum,
                lastUpdatedAll = prefs.getLong(KEY_LAST_UPDATE_ALL, 0L)
            )
        } catch (e: Exception) {
            Log.w(TAG, "refreshState notice: ${e.message}")
        }
    }
}

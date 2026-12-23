package com.focusguard.essentials.data.backup

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Base64
import com.focusguard.essentials.data.database.DailyEssentialsDatabaseHelper
import com.focusguard.policy.PolicyConfig
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.study.filter.CustomBlockedFilterRepository
import com.focusguard.study.filter.FocusInputFilter
import com.focusguard.study.filter.StudyNavigationGuard
import com.focusguard.study.model.ApprovedWebsite
import com.focusguard.study.repository.StudyWebsiteRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class BackupSummary(
    val timestampMillis: Long,
    val totalDatabaseRows: Int,
    val tableRowCounts: Map<String, Int>,
    val studyWebsitesCount: Int,
    val customKeywordsCount: Int,
    val customDomainsCount: Int,
    val policyIncluded: Boolean,
    val streakIncluded: Boolean
)

/**
 * Handles full JSON backup and restore of Focus Guard user data via Android SAF
 * (supporting Google Drive, local storage, and other document providers).
 */
object FocusGuardBackupManager {

    private const val BACKUP_APP_ID = "FocusGuard"
    private const val BACKUP_SCHEMA_VERSION = 1

    private const val MAX_BACKUP_BYTES = 10 * 1024 * 1024 // 10 MB hard cap to prevent OOM
    private const val MAX_TABLE_ROWS = 50_000
    private const val MAX_WEBSITES = 200
    private const val MAX_CUSTOM_FILTERS = 1_000
    private const val MAX_POLICY_LIST_ENTRIES = 500
    private const val MAX_STREAK_RESET_DATES = 10_000
    private const val MAX_TEXT_FIELD_LENGTH = 2048

    private const val PREFS_BACKUP = "focus_guard_backup_prefs"
    private const val KEY_LAST_BACKUP_MILLIS = "last_backup_time_millis"
    private const val PREFS_STREAK = "focus_guard_streak_prefs"

    private const val KEY_STREAK_START_DATE = "streak_start_date"
    private const val KEY_STREAK_BEST = "best_streak"
    private const val KEY_STREAK_RESET_DATES = "reset_dates"
    private const val KEY_STREAK_ORIGIN_DATE = "streak_origin_date"

    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")
    private val IPV4_OR_NUMERIC_HOST_REGEX = Regex(
        "^(?:0x[0-9a-f]+|0[0-7]+|\\d+)(?:\\.(?:0x[0-9a-f]+|0[0-7]+|\\d+)){0,3}$",
        RegexOption.IGNORE_CASE
    )

    // Ordered parent-before-child for foreign-key-safe inserts
    private val ORDERED_TABLES = listOf(
        DailyEssentialsDatabaseHelper.TABLE_SALAH,
        DailyEssentialsDatabaseHelper.TABLE_BOOKS,
        DailyEssentialsDatabaseHelper.TABLE_READING,
        DailyEssentialsDatabaseHelper.TABLE_QURAN_HADITH,
        DailyEssentialsDatabaseHelper.TABLE_QAZA_SETTINGS,
        DailyEssentialsDatabaseHelper.TABLE_QAZA_DAILY,
        DailyEssentialsDatabaseHelper.TABLE_TUITIONS,
        DailyEssentialsDatabaseHelper.TABLE_TUITION_ATTENDANCE,
        DailyEssentialsDatabaseHelper.TABLE_TUITION_PAYMENTS,
        DailyEssentialsDatabaseHelper.TABLE_SLEEP,
        DailyEssentialsDatabaseHelper.TABLE_WASTE_OF_TIME
    )

    // Child-before-parent order for foreign-key-safe clears
    private val DELETE_ORDER_TABLES = listOf(
        DailyEssentialsDatabaseHelper.TABLE_READING,
        DailyEssentialsDatabaseHelper.TABLE_TUITION_ATTENDANCE,
        DailyEssentialsDatabaseHelper.TABLE_TUITION_PAYMENTS,
        DailyEssentialsDatabaseHelper.TABLE_BOOKS,
        DailyEssentialsDatabaseHelper.TABLE_TUITIONS,
        DailyEssentialsDatabaseHelper.TABLE_SALAH,
        DailyEssentialsDatabaseHelper.TABLE_QURAN_HADITH,
        DailyEssentialsDatabaseHelper.TABLE_QAZA_SETTINGS,
        DailyEssentialsDatabaseHelper.TABLE_QAZA_DAILY,
        DailyEssentialsDatabaseHelper.TABLE_SLEEP,
        DailyEssentialsDatabaseHelper.TABLE_WASTE_OF_TIME
    )

    fun suggestedFileName(): String {
        val today = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
        return "FocusGuard_Backup_$today.json"
    }

    fun getLastBackupTimeMillis(context: Context): Long {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_BACKUP, Context.MODE_PRIVATE)
        return prefs.getLong(KEY_LAST_BACKUP_MILLIS, 0L)
    }

    private fun saveLastBackupTimeMillis(context: Context, timestampMillis: Long) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_BACKUP, Context.MODE_PRIVATE)
        prefs.edit().putLong(KEY_LAST_BACKUP_MILLIS, timestampMillis).apply()
    }

    fun exportBackupToUri(context: Context, uri: Uri): Result<BackupSummary> {
        return try {
            val appCtx = context.applicationContext
            val now = System.currentTimeMillis()
            val (root, summary) = buildBackupJson(appCtx, now)

            val outputStream = appCtx.contentResolver.openOutputStream(uri, "wt")
                ?: appCtx.contentResolver.openOutputStream(uri)
                ?: return Result.failure(IllegalStateException("Could not open destination file for writing"))

            outputStream.use { os ->
                OutputStreamWriter(os, StandardCharsets.UTF_8).use { writer ->
                    writer.write(root.toString(2))
                    writer.flush()
                }
            }

            saveLastBackupTimeMillis(appCtx, now)
            Result.success(summary)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun buildBackupJson(appCtx: Context, now: Long): Pair<JSONObject, BackupSummary> {
            val root = JSONObject()
            root.put("app", BACKUP_APP_ID)
            root.put("schemaVersion", BACKUP_SCHEMA_VERSION)
            root.put("exportedAtMillis", now)
            root.put("databaseVersion", DailyEssentialsDatabaseHelper.DATABASE_VERSION)

            // 1. Export all SQLite tables from a consistent snapshot
            val dbHelper = DailyEssentialsDatabaseHelper.getInstance(appCtx)
            val db = dbHelper.readableDatabase
            val dbJson = JSONObject()
            val tableCounts = LinkedHashMap<String, Int>()
            var totalRows = 0

            db.beginTransactionNonExclusive()
            try {
                for (table in ORDERED_TABLES) {
                    val rowsArray = exportTable(db, table)
                    dbJson.put(table, rowsArray)
                    tableCounts[table] = rowsArray.length()
                    totalRows += rowsArray.length()
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            root.put("database", dbJson)

            // 2. Export PolicyConfigRepository
            val policyJsonRaw = PolicyConfigRepository.getInstance(appCtx).exportJson()
            root.put("policyConfig", JSONObject(policyJsonRaw))

            // 3. Export StudyWebsiteRegistry
            val websites = StudyWebsiteRegistry(appCtx).loadWebsites()
            val websitesArray = JSONArray()
            for (site in websites) {
                val obj = JSONObject()
                obj.put("id", site.id)
                obj.put("title", site.title)
                obj.put("url", site.url)
                obj.put("domain", site.domain)
                obj.put("iconName", site.iconName)
                obj.put("isPredefined", site.isPredefined)
                obj.put("addedTimestamp", site.addedTimestamp)
                if (site.note != null) {
                    obj.put("note", site.note)
                }
                websitesArray.put(obj)
            }
            root.put("studyWebsites", websitesArray)

            // 4. Export CustomBlockedFilterRepository
            val filterRepo = CustomBlockedFilterRepository(appCtx)
            val customKeywords = filterRepo.getCustomKeywords()
            val customDomains = filterRepo.getCustomDomains()
            val filtersObj = JSONObject()
            filtersObj.put("keywords", JSONArray(customKeywords.sorted()))
            filtersObj.put("domains", JSONArray(customDomains.sorted()))
            root.put("customBlockedFilters", filtersObj)

            // 5. Export focus_guard_streak_prefs & StreakReport data
            val streakPrefs = appCtx.getSharedPreferences(PREFS_STREAK, Context.MODE_PRIVATE)
            val streakObj = exportSharedPreferences(streakPrefs.all)
            root.put("streakPrefs", streakObj)

            val srRepo = com.focusguard.streakreport.data.StreakRepository(appCtx)
            val srData = srRepo.load()
            root.put("streakReportData", JSONObject(srRepo.exportBackupJson(srData)))

            return root to BackupSummary(
                    timestampMillis = now,
                    totalDatabaseRows = totalRows,
                    tableRowCounts = tableCounts,
                    studyWebsitesCount = websites.size,
                    customKeywordsCount = customKeywords.size,
                    customDomainsCount = customDomains.size,
                    policyIncluded = true,
                    streakIncluded = streakObj.length() > 0
                )
    }

    fun restoreBackupFromUri(context: Context, uri: Uri): Result<BackupSummary> {
        return try {
            val appCtx = context.applicationContext
            val inputStream = appCtx.contentResolver.openInputStream(uri)
                ?: return Result.failure(IllegalStateException("Could not open backup file for reading"))

            val rawJson = inputStream.use { ins ->
                val buffer = ByteArray(8192)
                val out = ByteArrayOutputStream()
                var totalRead = 0
                while (true) {
                    val read = ins.read(buffer)
                    if (read == -1) break
                    totalRead += read
                    if (totalRead > MAX_BACKUP_BYTES) {
                        return Result.failure(
                            IllegalArgumentException("Backup file exceeds maximum allowed size (10 MB)")
                        )
                    }
                    out.write(buffer, 0, read)
                }
                out.toString(StandardCharsets.UTF_8.name())
            }

            if (rawJson.isBlank()) {
                return Result.failure(IllegalArgumentException("Backup file is empty"))
            }

            val root = JSONObject(rawJson)
            val appId = root.optString("app", "")
            val schemaVersion = root.optInt("schemaVersion", -1)
            val dbJson = root.optJSONObject("database")
            if (appId != BACKUP_APP_ID || dbJson == null) {
                return Result.failure(IllegalArgumentException("Invalid Focus Guard backup file"))
            }
            if (schemaVersion < 1 || schemaVersion > BACKUP_SCHEMA_VERSION) {
                return Result.failure(IllegalArgumentException("Unsupported backup schema version: $schemaVersion"))
            }

            // Pre-validate database table arrays before modifying any local state
            for (table in ORDERED_TABLES) {
                if (dbJson.has(table) && !dbJson.isNull(table)) {
                    val rowsArray = dbJson.optJSONArray(table)
                        ?: return Result.failure(IllegalArgumentException("Malformed table data for '$table'"))
                    if (rowsArray.length() > MAX_TABLE_ROWS) {
                        return Result.failure(
                            IllegalArgumentException("Backup table '$table' exceeds maximum allowed row count")
                        )
                    }
                }
            }

            // 1. Restore SQLite tables inside a single atomic transaction
            val dbHelper = DailyEssentialsDatabaseHelper.getInstance(appCtx)
            val db = dbHelper.writableDatabase
            val tableCounts = LinkedHashMap<String, Int>()
            var totalRows = 0

            db.beginTransaction()
            try {
                for (table in DELETE_ORDER_TABLES) {
                    db.delete(table, null, null)
                }

                for (table in ORDERED_TABLES) {
                    val rowsArray = dbJson.optJSONArray(table) ?: JSONArray()
                    val validColumns = getTableColumns(db, table)
                    var insertedCount = 0

                    for (i in 0 until rowsArray.length()) {
                        val rowObj = rowsArray.optJSONObject(i)
                            ?: throw IllegalArgumentException("Malformed row at index $i in table '$table'")
                        val cv = jsonToContentValues(rowObj, validColumns)
                        if (cv.size() > 0) {
                            val rowId = db.insertWithOnConflict(table, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                            if (rowId == -1L) {
                                throw IllegalStateException("Failed to restore row $i in table '$table'")
                            }
                            insertedCount++
                        }
                    }

                    tableCounts[table] = insertedCount
                    totalRows += insertedCount
                }

                // Ensure default qaza_settings singleton row exists even if backup had 0 rows
                if ((tableCounts[DailyEssentialsDatabaseHelper.TABLE_QAZA_SETTINGS] ?: 0) == 0) {
                    val defaultQaza = ContentValues().apply {
                        put("id", 1)
                        put("is_configured", 0)
                        put("start_date", LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE))
                        put("fajr_initial", 0)
                        put("dhuhr_initial", 0)
                        put("asr_initial", 0)
                        put("maghrib_initial", 0)
                        put("isha_initial", 0)
                        put("updated_at", System.currentTimeMillis())
                    }
                    db.insertWithOnConflict(
                        DailyEssentialsDatabaseHelper.TABLE_QAZA_SETTINGS,
                        null,
                        defaultQaza,
                        SQLiteDatabase.CONFLICT_IGNORE
                    )
                }

                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            // 2. Restore PolicyConfigRepository with strict allowlist & type sanitization
            var policyRestored = false
            val policyObj = root.optJSONObject("policyConfig")
            if (policyObj != null) {
                val sanitizedPolicy = sanitizePolicyConfigJson(policyObj)
                policyRestored = PolicyConfigRepository.getInstance(appCtx).importJson(sanitizedPolicy.toString())
            }

            // 3. Restore StudyWebsiteRegistry with full URL/domain/blocklist/explicit-content sanitization
            var restoredWebsitesCount = 0
            val websitesArray = root.optJSONArray("studyWebsites")
            if (websitesArray != null) {
                val restoredSites = sanitizeStudyWebsites(websitesArray)
                if (restoredSites.isNotEmpty()) {
                    StudyWebsiteRegistry(appCtx).saveWebsites(restoredSites)
                    restoredWebsitesCount = restoredSites.size
                }
            }

            // 4. Restore CustomBlockedFilterRepository (only reconcile arrays explicitly present)
            var restoredKeywordsCount = 0
            var restoredDomainsCount = 0
            val filtersObj = root.optJSONObject("customBlockedFilters")
            if (filtersObj != null) {
                val filterRepo = CustomBlockedFilterRepository(appCtx)

                val kwArray = filtersObj.optJSONArray("keywords")
                if (kwArray != null) {
                    val targetKeywords = LinkedHashSet<String>()
                    val kwLimit = minOf(kwArray.length(), MAX_CUSTOM_FILTERS)
                    for (i in 0 until kwLimit) {
                        val kw = kwArray.optString(i, "").trim().lowercase(Locale.US)
                        if (kw.length in 3..128 && !kw.all { it == 'x' }) {
                            targetKeywords.add(kw)
                        }
                    }
                    for (existingKw in filterRepo.getCustomKeywords()) {
                        if (existingKw !in targetKeywords) {
                            filterRepo.removeKeyword(existingKw)
                        }
                    }
                    for (kw in targetKeywords) {
                        filterRepo.addKeyword(kw)
                    }
                }

                val dmArray = filtersObj.optJSONArray("domains")
                if (dmArray != null) {
                    val targetDomains = LinkedHashSet<String>()
                    val dmLimit = minOf(dmArray.length(), MAX_CUSTOM_FILTERS)
                    for (i in 0 until dmLimit) {
                        val cleaned = cleanCustomDomain(dmArray.optString(i, ""))
                        if (cleaned != null) {
                            targetDomains.add(cleaned)
                        }
                    }
                    for (existingDm in filterRepo.getCustomDomains()) {
                        if (existingDm !in targetDomains) {
                            filterRepo.removeDomain(existingDm)
                        }
                    }
                    for (dm in targetDomains) {
                        filterRepo.addDomain(dm)
                    }
                }

                restoredKeywordsCount = filterRepo.getCustomKeywordCount()
                restoredDomainsCount = filterRepo.getCustomDomainCount()
            }

            // 5. Restore focus_guard_streak_prefs & StreakReport data
            var streakRestored = false
            val streakObj = root.optJSONObject("streakPrefs")
            if (streakObj != null) {
                val streakPrefs = appCtx.getSharedPreferences(PREFS_STREAK, Context.MODE_PRIVATE)
                streakRestored = restoreStreakPreferences(streakPrefs, streakObj)
            }
            val srObj = root.optJSONObject("streakReportData")
            if (srObj != null) {
                val srRepo = com.focusguard.streakreport.data.StreakRepository(appCtx)
                val mergedSr = srRepo.importBackupJson(srRepo.load(), srObj.toString())
                if (mergedSr != null) {
                    srRepo.save(mergedSr)
                    streakRestored = true
                }
            }

            Result.success(
                BackupSummary(
                    timestampMillis = root.optLong("exportedAtMillis", System.currentTimeMillis()),
                    totalDatabaseRows = totalRows,
                    tableRowCounts = tableCounts,
                    studyWebsitesCount = restoredWebsitesCount,
                    customKeywordsCount = restoredKeywordsCount,
                    customDomainsCount = restoredDomainsCount,
                    policyIncluded = policyRestored,
                    streakIncluded = streakRestored
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun isRawIpAddress(host: String): Boolean {
        val h = host.trim()
        if (h.startsWith("[") || h.contains(":")) return true
        return IPV4_OR_NUMERIC_HOST_REGEX.matches(h)
    }

    private fun isValidPackageName(pkg: String): Boolean {
        return pkg.length in 3..255 && PACKAGE_NAME_REGEX.matches(pkg)
    }

    private fun cleanCustomDomain(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 512) return null
        var clean = trimmed.lowercase(Locale.US)
        clean = clean.removePrefix("https://").removePrefix("http://")
        clean = clean.split("/")[0].split("?")[0].split("#")[0]
        if (clean.contains("@")) {
            clean = clean.substringAfterLast("@")
        }
        clean = clean.split(":")[0].trim().trimEnd('.')
        if (clean.isEmpty() || clean.length > 253 || !clean.contains(".") || clean.any { it.isWhitespace() || it.isISOControl() }) {
            return null
        }
        return clean
    }

    private fun sanitizeStudyWebsites(websitesArray: JSONArray): List<ApprovedWebsite> {
        val restoredSites = mutableListOf<ApprovedWebsite>()
        val seenIds = HashSet<String>()
        val seenDomains = HashSet<String>()
        val limit = minOf(websitesArray.length(), MAX_WEBSITES)

        for (i in 0 until limit) {
            val obj = websitesArray.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim().take(128)
            val title = obj.optString("title", "").trim().take(200)
            val rawUrl = obj.optString("url", "").trim().take(MAX_TEXT_FIELD_LENGTH)
            if (id.isEmpty() || title.isEmpty() || rawUrl.isEmpty()) continue

            val scheme = rawUrl.substringBefore("://", "").lowercase(Locale.US)
            if (scheme != "http" && scheme != "https") continue

            val (parsedHost, _) = StudyNavigationGuard.parseUriHostAndPath(rawUrl)
            val normalizedHost = parsedHost?.lowercase(Locale.US)?.trim()?.trimEnd('.') ?: ""
            if (normalizedHost.isEmpty() || !normalizedHost.contains(".") || isRawIpAddress(normalizedHost)) {
                continue
            }

            val note = obj.optString("note", "").trim().take(500).takeIf { it.isNotBlank() }

            if (FocusInputFilter.explicitHit(rawUrl) != null ||
                FocusInputFilter.explicitHit(title) != null ||
                (note != null && FocusInputFilter.explicitHit(note) != null)
            ) {
                continue
            }

            if (StudyNavigationGuard.isHostBlocked(normalizedHost) ||
                StudyNavigationGuard.isCategoricallyForbidden(normalizedHost) ||
                StudyNavigationGuard.isYoutubeHost(normalizedHost)
            ) {
                continue
            }

            if (!seenIds.add(id) || !seenDomains.add(normalizedHost)) continue

            val iconName = obj.optString("iconName", "globe").trim().take(64).ifEmpty { "globe" }
            val isPredefined = obj.optBoolean("isPredefined", false)
            val addedTimestamp = obj.optLong("addedTimestamp", System.currentTimeMillis()).coerceAtLeast(0L)

            restoredSites.add(
                ApprovedWebsite(
                    id = id,
                    title = title,
                    url = rawUrl,
                    domain = normalizedHost,
                    iconName = iconName,
                    isPredefined = isPredefined,
                    addedTimestamp = addedTimestamp,
                    note = note
                )
            )
        }
        return restoredSites
    }

    private fun sanitizePolicyConfigJson(raw: JSONObject): JSONObject {
        val out = JSONObject()

        fun copyBool(key: String, defaultValue: Boolean) {
            val v = raw.opt(key)
            out.put(key, if (v is Boolean) v else defaultValue)
        }

        fun copyInt(key: String, defaultValue: Int, minVal: Int, maxVal: Int) {
            val v = raw.opt(key)
            val num = if (v is Number) v.toInt() else defaultValue
            out.put(key, num.coerceIn(minVal, maxVal))
        }

        fun readPackageArray(key: String, defaultValues: Set<String>): LinkedHashSet<String> {
            val arr = raw.optJSONArray(key) ?: return LinkedHashSet(defaultValues)
            val set = LinkedHashSet<String>()
            val limit = minOf(arr.length(), MAX_POLICY_LIST_ENTRIES)
            for (i in 0 until limit) {
                val pkg = arr.optString(i, "").trim()
                if (isValidPackageName(pkg)) {
                    set.add(pkg)
                }
            }
            return set
        }

        copyBool("autoSuspendNewInstalls", true)
        copyBool("blockSideloading", true)

        val blockedOverrides = readPackageArray("blockedOverrides", emptySet())
        val allowedOverrides = readPackageArray("allowedOverrides", emptySet())
            .filterTo(LinkedHashSet()) { it !in blockedOverrides }
        out.put("blockedOverrides", JSONArray(blockedOverrides.toList()))
        out.put("allowedOverrides", JSONArray(allowedOverrides.toList()))

        val limitsOut = JSONObject()
        val rawLimits = raw.optJSONObject("dailyLimitsMinutes")
        if (rawLimits != null) {
            val keys = rawLimits.keys()
            var count = 0
            while (keys.hasNext() && count < MAX_POLICY_LIST_ENTRIES) {
                val rawKey = keys.next()
                val pkg = rawKey.trim()
                val rawVal = rawLimits.opt(rawKey)
                if (isValidPackageName(pkg) && rawVal is Number) {
                    limitsOut.put(pkg, rawVal.toInt().coerceIn(5, 720))
                    count++
                }
            }
        } else {
            for ((pkg, mins) in PolicyConfig.DEFAULT_DAILY_LIMITS) {
                limitsOut.put(pkg, mins)
            }
        }
        out.put("dailyLimitsMinutes", limitsOut)

        copyBool("downtimeEnabled", true)
        copyInt("downtimeStartHour", 23, 0, 23)
        copyInt("downtimeStartMinute", 0, 0, 59)
        copyInt("downtimeEndHour", 6, 0, 23)
        copyInt("downtimeEndMinute", 0, 0, 59)

        val downtimeAllowed = readPackageArray("downtimeAllowedPackages", PolicyConfig.DEFAULT_DOWNTIME_ALLOWED)
        out.put("downtimeAllowedPackages", JSONArray(downtimeAllowed.toList()))

        copyBool("inputFilterEnabled", true)
        copyInt("coolingOffThreshold", 10, 3, 30)
        copyInt("coolingOffDurationMinutes", 60, 5, 240)
        copyBool("blockGoogleSearchLens", true)
        copyBool("blockWhatsAppChannels", true)
        copyBool("privateDnsEnabled", true)

        val rawDns = raw.opt("privateDnsHost") as? String ?: ""
        out.put("privateDnsHost", PolicyConfig.sanitizePrivateDnsHost(rawDns))

        copyBool("blockSafeBoot", true)
        copyBool("blockVpnConfig", true)
        copyBool("blockPrivateSpace", true)
        copyBool("blockSecureFolder", true)
        copyBool("lockAccessibilityService", true)

        return out
    }

    private fun exportTable(db: SQLiteDatabase, tableName: String): JSONArray {
        require(tableName in ORDERED_TABLES) { "Invalid table name: $tableName" }
        val result = JSONArray()
        db.rawQuery("SELECT * FROM $tableName", null).use { cursor ->
            val colCount = cursor.columnCount
            while (cursor.moveToNext()) {
                val row = JSONObject()
                for (i in 0 until colCount) {
                    val colName = cursor.getColumnName(i)
                    when (cursor.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> row.put(colName, JSONObject.NULL)
                        Cursor.FIELD_TYPE_INTEGER -> row.put(colName, cursor.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> row.put(colName, cursor.getDouble(i))
                        Cursor.FIELD_TYPE_STRING -> row.put(colName, cursor.getString(i))
                        Cursor.FIELD_TYPE_BLOB -> {
                            val bytes = cursor.getBlob(i)
                            row.put(colName, Base64.encodeToString(bytes, Base64.NO_WRAP))
                        }
                    }
                }
                result.put(row)
            }
        }
        return result
    }

    private fun getTableColumns(db: SQLiteDatabase, tableName: String): Set<String> {
        require(tableName in ORDERED_TABLES) { "Invalid table name: $tableName" }
        val columns = LinkedHashSet<String>()
        db.rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0) {
                    columns.add(cursor.getString(nameIdx))
                }
            }
        }
        return columns
    }

    private fun jsonToContentValues(row: JSONObject, validColumns: Set<String>): ContentValues {
        val cv = ContentValues()
        val keys = row.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key !in validColumns) continue
            if (row.isNull(key)) {
                cv.putNull(key)
                continue
            }
            when (val value = row.get(key)) {
                is Int -> cv.put(key, value)
                is Long -> cv.put(key, value)
                is Double -> cv.put(key, value)
                is Float -> cv.put(key, value)
                is Boolean -> cv.put(key, if (value) 1 else 0)
                is String -> cv.put(key, value.take(MAX_TEXT_FIELD_LENGTH))
                is JSONObject, is JSONArray -> continue
                else -> cv.put(key, value.toString().take(MAX_TEXT_FIELD_LENGTH))
            }
        }
        return cv
    }

    private fun exportSharedPreferences(entries: Map<String, *>): JSONObject {
        val obj = JSONObject()
        for ((key, value) in entries) {
            if (value == null) continue
            val item = JSONObject()
            when (value) {
                is String -> {
                    item.put("type", "string")
                    item.put("value", value)
                }
                is Int -> {
                    item.put("type", "int")
                    item.put("value", value)
                }
                is Long -> {
                    item.put("type", "long")
                    item.put("value", value)
                }
                is Float -> {
                    item.put("type", "float")
                    item.put("value", value.toDouble())
                }
                is Boolean -> {
                    item.put("type", "boolean")
                    item.put("value", value)
                }
                is Set<*> -> {
                    item.put("type", "string_set")
                    val arr = JSONArray()
                    for (element in value) {
                        if (element != null) arr.put(element.toString())
                    }
                    item.put("value", arr)
                }
                else -> continue
            }
            obj.put(key, item)
        }
        return obj
    }

    private fun isValidIsoDate(raw: String): Boolean {
        return try {
            LocalDate.parse(raw, DateTimeFormatter.ISO_LOCAL_DATE)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun restoreStreakPreferences(prefs: SharedPreferences, obj: JSONObject): Boolean {
        val editor = prefs.edit()
        editor.clear()
        var wroteAny = false

        fun readIsoDate(key: String): String? {
            val typedObj = obj.optJSONObject(key) ?: return null
            if (typedObj.optString("type") != "string") return null
            val v = typedObj.optString("value", "").trim()
            return if (isValidIsoDate(v)) v else null
        }

        readIsoDate(KEY_STREAK_START_DATE)?.let {
            editor.putString(KEY_STREAK_START_DATE, it)
            wroteAny = true
        }

        readIsoDate(KEY_STREAK_ORIGIN_DATE)?.let {
            editor.putString(KEY_STREAK_ORIGIN_DATE, it)
            wroteAny = true
        }

        obj.optJSONObject(KEY_STREAK_BEST)?.let { typedObj ->
            if (typedObj.optString("type") == "int") {
                val rawVal = typedObj.opt("value")
                if (rawVal is Number) {
                    editor.putInt(KEY_STREAK_BEST, rawVal.toInt().coerceAtLeast(0))
                    wroteAny = true
                }
            }
        }

        obj.optJSONObject(KEY_STREAK_RESET_DATES)?.let { typedObj ->
            if (typedObj.optString("type") == "string_set") {
                val arr = typedObj.optJSONArray("value")
                if (arr != null) {
                    val set = LinkedHashSet<String>()
                    val limit = minOf(arr.length(), MAX_STREAK_RESET_DATES)
                    for (i in 0 until limit) {
                        val v = arr.optString(i, "").trim()
                        if (isValidIsoDate(v)) {
                            set.add(v)
                        }
                    }
                    editor.putStringSet(KEY_STREAK_RESET_DATES, set)
                    wroteAny = true
                }
            }
        }

        editor.commit()
        return wroteAny
    }
}

package com.focusguard.study.filter

import android.content.Context
import android.os.UserManager
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

sealed class AddFilterResult {
    data class Success(val message: String, val totalCount: Int) : AddFilterResult()
    data class AlreadyExists(val message: String) : AddFilterResult()
    data class Error(val message: String) : AddFilterResult()
}

/**
 * Manages blocked keywords and domains added by the administrator.
 * Persists state in device-protected custom_blocked_filters.json with CE-to-DE migration,
 * and automatically synchronizes custom filters with FocusInputFilter and StudyNavigationGuard.
 */
class CustomBlockedFilterRepository(
    private val context: Context? = null,
    private val customStorageDir: File? = null
) {

    private val storageFile: File by lazy {
        File(resolveStorageDir(), FILE_NAME)
    }

    private val customKeywords = mutableSetOf<String>()
    private val customDomains = mutableSetOf<String>()

    companion object {
        private const val TAG = "FocusGuard_CustomFilter"
        private const val FILE_NAME = "custom_blocked_filters.json"
    }

    init {
        loadFilters()
        syncToEngine()
    }

    private fun resolveStorageDir(): File {
        if (customStorageDir != null) return customStorageDir
        val appCtx = context?.applicationContext ?: context ?: return File(".")
        val deDir = try {
            appCtx.createDeviceProtectedStorageContext().filesDir
        } catch (_: Exception) {
            appCtx.filesDir
        }
        migrateFromCeIfNeeded(appCtx, deDir)
        return deDir
    }

    private fun migrateFromCeIfNeeded(appCtx: Context, deDir: File) {
        try {
            val um = appCtx.getSystemService(UserManager::class.java)
            if (um != null && um.isUserUnlocked) {
                val ceFile = File(appCtx.filesDir, FILE_NAME)
                val deFile = File(deDir, FILE_NAME)
                if (!deFile.exists() && ceFile.exists() && ceFile.canonicalPath != deFile.canonicalPath) {
                    deDir.mkdirs()
                    val tempFile = File(deDir, "custom_blocked_filters.json.migrate.tmp")
                    ceFile.copyTo(tempFile, overwrite = true)
                    if (!tempFile.renameTo(deFile)) {
                        ceFile.copyTo(deFile, overwrite = true)
                        tempFile.delete()
                    }
                    Log.i(TAG, "Migrated custom blocked filters from CE storage to DE storage.")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "CE-to-DE custom filter migration notice: ${e.message}")
        }
    }

    @Synchronized
    fun addKeyword(rawKeyword: String): AddFilterResult {
        val trimmed = rawKeyword.trim()
        if (trimmed.isEmpty()) {
            return AddFilterResult.Error("Keyword cannot be empty")
        }
        if (trimmed.length < 3) {
            return AddFilterResult.Error("Keyword must be at least 3 characters")
        }
        if (trimmed.all { it == 'x' }) {
            return AddFilterResult.Error("Invalid keyword")
        }

        val lower = trimmed.lowercase()
        val normalized = FocusInputFilter.inputNorm(lower)

        // 1. Check if already in predefined list or blocked by filter engine
        val alreadyInPredefined = FocusInputFilter.BLOCKED_INPUT_WORDS.any {
            it.equals(lower, ignoreCase = true) || FocusInputFilter.inputNorm(it) == normalized
        } || FocusInputFilter.isBlocked(lower)
        if (alreadyInPredefined) {
            return AddFilterResult.AlreadyExists("Already added to the blocklist")
        }

        // 2. Check if already in custom list
        val alreadyInCustom = customKeywords.any {
            it.equals(lower, ignoreCase = true) || FocusInputFilter.inputNorm(it) == normalized
        }
        if (alreadyInCustom) {
            return AddFilterResult.AlreadyExists("Already added to the blocklist")
        }

        // 3. Add to custom list & persist
        customKeywords.add(lower)
        if (!saveFilters()) {
            customKeywords.remove(lower)
            syncToEngine()
            return AddFilterResult.Error("Could not save permanently; keyword was not added")
        }
        FocusInputFilter.addCustomKeyword(lower)
        Log.i(TAG, "Added new custom blocked keyword. Total custom: ${customKeywords.size}")

        return AddFilterResult.Success(
            "Keyword added to blocklist",
            getTotalKeywordCount()
        )
    }

    @Synchronized
    fun addDomain(rawDomainOrUrl: String): AddFilterResult {
        val trimmed = rawDomainOrUrl.trim()
        if (trimmed.isEmpty()) {
            return AddFilterResult.Error("Domain cannot be empty")
        }

        // Clean domain: strip scheme, path, query parameters, fragment, userinfo@, port, trailing dots
        var cleanDomain = trimmed.lowercase()
        cleanDomain = cleanDomain.removePrefix("https://").removePrefix("http://")
        cleanDomain = cleanDomain.split("/")[0].split("?")[0].split("#")[0]
        if (cleanDomain.contains("@")) {
            cleanDomain = cleanDomain.substringAfterLast("@")
        }
        cleanDomain = cleanDomain.split(":")[0].trim().trimEnd('.')

        if (cleanDomain.isEmpty()) {
            return AddFilterResult.Error("Please enter a valid domain")
        }

        // 1. Check predefined blocked hosts
        if (StudyNavigationGuard.STUDY_BLOCKED_HOSTS.contains(cleanDomain) ||
            StudyNavigationGuard.CATEGORICAL_BLOCKED_HOSTS.contains(cleanDomain)
        ) {
            return AddFilterResult.AlreadyExists("Already added to the blocklist")
        }

        // 2. Check predefined wildcards
        val matchesWildcard = StudyNavigationGuard.STUDY_BLOCKED_WILDCARDS.any { pattern ->
            val base = pattern.removePrefix("*.")
            cleanDomain == base || cleanDomain.endsWith(".$base")
        }
        if (matchesWildcard) {
            return AddFilterResult.AlreadyExists("Already added to the blocklist")
        }

        // 2b. Check SQLite 1.22M+ built-in and enabled URL blocklists
        if (DomainBlocklistRepository.getInstanceOrNull()?.isDomainBlocked(cleanDomain) == true) {
            return AddFilterResult.AlreadyExists("Already added to the blocklist")
        }

        // 3. Check custom domains
        if (customDomains.contains(cleanDomain)) {
            return AddFilterResult.AlreadyExists("Already added to the blocklist")
        }

        // 4. Add to custom list & persist
        customDomains.add(cleanDomain)
        if (!saveFilters()) {
            customDomains.remove(cleanDomain)
            syncToEngine()
            return AddFilterResult.Error("Could not save permanently; domain was not added")
        }
        StudyNavigationGuard.addCustomDomain(cleanDomain)
        Log.i(TAG, "Added new custom blocked domain: $cleanDomain. Total custom: ${customDomains.size}")

        return AddFilterResult.Success(
            "Domain added to blocklist",
            getTotalDomainCount()
        )
    }

    @Synchronized
    fun getTotalKeywordCount(): Int {
        return FocusInputFilter.BLOCKED_INPUT_WORDS.size + customKeywords.size
    }

    @Synchronized
    fun getTotalDomainCount(): Int {
        return StudyNavigationGuard.STUDY_BLOCKED_HOSTS.size + customDomains.size
    }

    @Synchronized
    fun getCustomKeywordCount(): Int {
        return customKeywords.size
    }

    @Synchronized
    fun getCustomDomainCount(): Int {
        return customDomains.size
    }

    @Synchronized
    fun getCustomKeywords(): Set<String> {
        return customKeywords.toSet()
    }

    @Synchronized
    fun getCustomDomains(): Set<String> {
        return customDomains.toSet()
    }

    @Synchronized
    fun removeKeyword(keyword: String): Boolean {
        val norm = keyword.trim().lowercase()
        if (!customKeywords.remove(norm)) return false
        saveFilters()
        syncToEngine()
        return true
    }

    @Synchronized
    fun removeDomain(domain: String): Boolean {
        val norm = domain.trim().lowercase()
        if (!customDomains.remove(norm)) return false
        saveFilters()
        syncToEngine()
        return true
    }

    private fun syncToEngine() {
        FocusInputFilter.setCustomKeywords(customKeywords)
        StudyNavigationGuard.setCustomBlockedHosts(customDomains)
    }

    private fun loadFilters() {
        if (!storageFile.exists()) return
        try {
            val content = storageFile.readText()
            val json = JSONObject(content)

            customKeywords.clear()
            val kwArray = json.optJSONArray("keywords")
            var hadInvalid = false
            if (kwArray != null) {
                for (i in 0 until kwArray.length()) {
                    val kw = kwArray.optString(i, "").trim().lowercase()
                    if (kw.length >= 3 && !kw.all { it == 'x' }) {
                        customKeywords.add(kw)
                    } else if (kw.isNotEmpty()) {
                        hadInvalid = true
                    }
                }
            }

            customDomains.clear()
            val dmArray = json.optJSONArray("domains")
            if (dmArray != null) {
                for (i in 0 until dmArray.length()) {
                    val dm = dmArray.optString(i, "").trim().lowercase()
                    if (dm.isNotEmpty()) customDomains.add(dm)
                }
            }

            if (hadInvalid) {
                saveFilters()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load custom blocked filters: ${e.message}", e)
        }
    }

    private fun saveFilters(): Boolean {
        try {
            storageFile.parentFile?.mkdirs()
            val json = JSONObject()

            val kwArray = JSONArray()
            for (kw in customKeywords) {
                kwArray.put(kw)
            }
            json.put("keywords", kwArray)

            val dmArray = JSONArray()
            for (dm in customDomains) {
                dmArray.put(dm)
            }
            json.put("domains", dmArray)

            val tempFile = File(storageFile.parentFile ?: File("."), "custom_blocked_filters.json.tmp")
            tempFile.writeText(json.toString(2))
            if (!tempFile.renameTo(storageFile)) {
                storageFile.writeText(json.toString(2))
                tempFile.delete()
            }
            return true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save custom blocked filters: ${e.message}", e)
            return false
        }
    }
}

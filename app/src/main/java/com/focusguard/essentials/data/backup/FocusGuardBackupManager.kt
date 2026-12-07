package com.focusguard.essentials.data.backup

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Base64
import com.focusguard.essentials.data.database.DailyEssentialsDatabaseHelper
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.study.filter.CustomBlockedFilterRepository
import com.focusguard.study.model.ApprovedWebsite
import com.focusguard.study.repository.StudyWebsiteRegistry
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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

    private const val PREFS_BACKUP = "focus_guard_backup_prefs"
    private const val KEY_LAST_BACKUP_MILLIS = "last_backup_time_millis"
    private const val PREFS_STREAK = "focus_guard_streak_prefs"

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
        DailyEssentialsDatabaseHelper.TABLE_TUITION_PAYMENTS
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
        DailyEssentialsDatabaseHelper.TABLE_QAZA_DAILY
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
            val root = JSONObject()
            root.put("app", BACKUP_APP_ID)
            root.put("schemaVersion", BACKUP_SCHEMA_VERSION)
            root.put("exportedAtMillis", now)
            root.put("databaseVersion", DailyEssentialsDatabaseHelper.DATABASE_VERSION)

            // 1. Export all SQLite tables
            val dbHelper = DailyEssentialsDatabaseHelper.getInstance(appCtx)
            val db = dbHelper.readableDatabase
            val dbJson = JSONObject()
            val tableCounts = LinkedHashMap<String, Int>()
            var totalRows = 0

            for (table in ORDERED_TABLES) {
                val rowsArray = exportTable(db, table)
                dbJson.put(table, rowsArray)
                tableCounts[table] = rowsArray.length()
                totalRows += rowsArray.length()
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

            // 5. Export focus_guard_streak_prefs
            val streakPrefs = appCtx.getSharedPreferences(PREFS_STREAK, Context.MODE_PRIVATE)
            val streakObj = exportSharedPreferences(streakPrefs.all)
            root.put("streakPrefs", streakObj)

            // Write formatted JSON to SAF Uri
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

            Result.success(
                BackupSummary(
                    timestampMillis = now,
                    totalDatabaseRows = totalRows,
                    tableRowCounts = tableCounts,
                    studyWebsitesCount = websites.size,
                    customKeywordsCount = customKeywords.size,
                    customDomainsCount = customDomains.size,
                    policyIncluded = true,
                    streakIncluded = streakObj.length() > 0
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun restoreBackupFromUri(context: Context, uri: Uri): Result<BackupSummary> {
        return try {
            val appCtx = context.applicationContext
            val inputStream = appCtx.contentResolver.openInputStream(uri)
                ?: return Result.failure(IllegalStateException("Could not open backup file for reading"))

            val rawJson = inputStream.use { ins ->
                BufferedReader(InputStreamReader(ins, StandardCharsets.UTF_8)).use { reader ->
                    reader.readText()
                }
            }

            if (rawJson.isBlank()) {
                return Result.failure(IllegalArgumentException("Backup file is empty"))
            }

            val root = JSONObject(rawJson)
            val appId = root.optString("app", "")
            val dbJson = root.optJSONObject("database")
            if (appId != BACKUP_APP_ID || dbJson == null) {
                return Result.failure(IllegalArgumentException("Invalid Focus Guard backup file"))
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
                        val rowObj = rowsArray.optJSONObject(i) ?: continue
                        val cv = jsonToContentValues(rowObj, validColumns)
                        if (cv.size() > 0) {
                            db.insertWithOnConflict(table, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                            insertedCount++
                        }
                    }

                    tableCounts[table] = insertedCount
                    totalRows += insertedCount
                }

                // Ensure default qaza_settings singleton row exists even if backup had 0 rows
                if ((tableCounts[DailyEssentialsDatabaseHelper.TABLE_QAZA_SETTINGS] ?: 0) == 0) {
                    db.execSQL(
                        """
                        INSERT OR IGNORE INTO ${DailyEssentialsDatabaseHelper.TABLE_QAZA_SETTINGS}
                        (id, is_configured, start_date, fajr_initial, dhuhr_initial, asr_initial, maghrib_initial, isha_initial, updated_at)
                        VALUES (1, 0, '${LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)}', 0, 0, 0, 0, 0, ${System.currentTimeMillis()});
                        """.trimIndent()
                    )
                }

                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }

            // 2. Restore PolicyConfigRepository
            var policyRestored = false
            val policyObj = root.optJSONObject("policyConfig")
            if (policyObj != null) {
                policyRestored = PolicyConfigRepository.getInstance(appCtx).importJson(policyObj.toString())
            }

            // 3. Restore StudyWebsiteRegistry
            var restoredWebsitesCount = 0
            val websitesArray = root.optJSONArray("studyWebsites")
            if (websitesArray != null) {
                val restoredSites = mutableListOf<ApprovedWebsite>()
                for (i in 0 until websitesArray.length()) {
                    val obj = websitesArray.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    val title = obj.optString("title", "").trim()
                    val url = obj.optString("url", "").trim()
                    val domain = obj.optString("domain", "").trim()
                    if (id.isNotEmpty() && title.isNotEmpty() && url.isNotEmpty() && domain.isNotEmpty()) {
                        restoredSites.add(
                            ApprovedWebsite(
                                id = id,
                                title = title,
                                url = url,
                                domain = domain,
                                iconName = obj.optString("iconName", "globe"),
                                isPredefined = obj.optBoolean("isPredefined", false),
                                addedTimestamp = obj.optLong("addedTimestamp", System.currentTimeMillis()),
                                note = obj.optString("note", "").takeIf { it.isNotBlank() }
                            )
                        )
                    }
                }
                if (restoredSites.isNotEmpty()) {
                    StudyWebsiteRegistry(appCtx).saveWebsites(restoredSites)
                    restoredWebsitesCount = restoredSites.size
                }
            }

            // 4. Restore CustomBlockedFilterRepository
            var restoredKeywordsCount = 0
            var restoredDomainsCount = 0
            val filtersObj = root.optJSONObject("customBlockedFilters")
            if (filtersObj != null) {
                val filterRepo = CustomBlockedFilterRepository(appCtx)
                val targetKeywords = mutableSetOf<String>()
                val kwArray = filtersObj.optJSONArray("keywords")
                if (kwArray != null) {
                    for (i in 0 until kwArray.length()) {
                        val kw = kwArray.optString(i, "").trim().lowercase()
                        if (kw.isNotEmpty()) targetKeywords.add(kw)
                    }
                }
                val targetDomains = mutableSetOf<String>()
                val dmArray = filtersObj.optJSONArray("domains")
                if (dmArray != null) {
                    for (i in 0 until dmArray.length()) {
                        val dm = dmArray.optString(i, "").trim().lowercase()
                        if (dm.isNotEmpty()) targetDomains.add(dm)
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

                for (existingDm in filterRepo.getCustomDomains()) {
                    if (existingDm !in targetDomains) {
                        filterRepo.removeDomain(existingDm)
                    }
                }
                for (dm in targetDomains) {
                    filterRepo.addDomain(dm)
                }

                restoredKeywordsCount = filterRepo.getCustomKeywordCount()
                restoredDomainsCount = filterRepo.getCustomDomainCount()
            }

            // 5. Restore focus_guard_streak_prefs
            var streakRestored = false
            val streakObj = root.optJSONObject("streakPrefs")
            if (streakObj != null) {
                val streakPrefs = appCtx.getSharedPreferences(PREFS_STREAK, Context.MODE_PRIVATE)
                restoreSharedPreferences(streakPrefs, streakObj)
                streakRestored = true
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

    private fun exportTable(db: SQLiteDatabase, tableName: String): JSONArray {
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
                is String -> cv.put(key, value)
                else -> cv.put(key, value.toString())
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

    private fun restoreSharedPreferences(prefs: android.content.SharedPreferences, obj: JSONObject) {
        val editor = prefs.edit()
        editor.clear()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val typedObj = obj.optJSONObject(key)
            if (typedObj != null && typedObj.has("type")) {
                when (typedObj.optString("type")) {
                    "string" -> editor.putString(key, typedObj.optString("value", ""))
                    "int" -> editor.putInt(key, typedObj.optInt("value", 0))
                    "long" -> editor.putLong(key, typedObj.optLong("value", 0L))
                    "float" -> editor.putFloat(key, typedObj.optDouble("value", 0.0).toFloat())
                    "boolean" -> editor.putBoolean(key, typedObj.optBoolean("value", false))
                    "string_set" -> {
                        val arr = typedObj.optJSONArray("value") ?: JSONArray()
                        val set = LinkedHashSet<String>()
                        for (i in 0 until arr.length()) {
                            val v = arr.optString(i, "")
                            if (v.isNotEmpty()) set.add(v)
                        }
                        editor.putStringSet(key, set)
                    }
                }
            }
        }
        editor.commit()
    }
}

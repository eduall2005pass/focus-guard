package com.focusguard.essentials.data.backup

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.essentials.data.database.DailyEssentialsDatabaseHelper
import com.focusguard.essentials.data.backup.MediaStoreBackupStorage.Companion.FOCUS_GUARD_FILE_NAME
import com.focusguard.essentials.data.backup.MediaStoreBackupStorage.Companion.MAX_VERIFICATION_BYTES
import com.focusguard.essentials.data.backup.MediaStoreBackupStorage.Companion.STREAK_REPORT_FILE_NAME
import com.focusguard.essentials.data.backup.MediaStoreBackupStorage.Companion.isValidFocusGuardJson
import com.focusguard.essentials.data.backup.MediaStoreBackupStorage.Companion.isValidStreakReportJson
import com.focusguard.streakreport.data.StreakRepository
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.time.ZoneId

data class LocalBackupResult(
    val focusGuardSizeBytes: Long,
    val streakReportSizeBytes: Long,
    val completedAtMillis: Long
)

data class BackupInspection(
    val uri: Uri,
    val exportedAtMillis: Long,
    val localDataNewer: Boolean,
    val sizeBytes: Long
)

object LocalAutoBackupManager {
    const val PREFS_NAME = "focus_guard_local_auto_backup"
    const val KEY_AUTO_BACKUP_ENABLED = "autoBackupEnabled"
    const val KEY_STATUS = "status"
    const val KEY_LAST_SUCCESS_MILLIS = "lastSuccessMillis"
    const val KEY_LAST_BACKUP_SIZE_BYTES = "lastBackupSizeBytes"
    const val KEY_LAST_STREAK_BACKUP_SIZE_BYTES = "lastStreakBackupSizeBytes"
    const val KEY_LAST_ERROR = "lastError"
    const val KEY_NEXT_SCHEDULED_MILLIS = "nextScheduledMillis"
    const val KEY_LAST_TIMEZONE_ID = "lastTimezoneId"
    const val KEY_FOCUS_GUARD_URI = "focusGuardMediaStoreUri"
    const val KEY_STREAK_REPORT_URI = "streakReportMediaStoreUri"

    fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        preferences(context).getBoolean(KEY_AUTO_BACKUP_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY_AUTO_BACKUP_ENABLED, enabled).apply()
        if (enabled) DailyBackupScheduler.ensureScheduled(context)
        else DailyBackupScheduler.cancelScheduled(context)
    }

    fun markStatus(context: Context, status: String, error: String? = null) {
        preferences(context).edit()
            .putString(KEY_STATUS, status)
            .putString(KEY_LAST_ERROR, error.orEmpty())
            .apply()
    }

    suspend fun performLocalBackup(context: Context): LocalBackupResult {
        val appCtx = context.applicationContext
        val now = System.currentTimeMillis()
        markStatus(appCtx, "RUNNING")
        try {
            val (root, _) = FocusGuardBackupManager.buildBackupJson(appCtx, now)
            val customAllowed = AllowlistRepository(appCtx).customAllowedPackagesFlow.first()
            root.put("customAllowedPackages", JSONArray(customAllowed.sorted()))

            val streakRepository = StreakRepository(appCtx)
            val streakJson = streakRepository.exportBackupJson(streakRepository.load())
            if (!isValidFocusGuardJson(root.toString()) || !isValidStreakReportJson(streakJson)) {
                throw IllegalArgumentException("Generated backup JSON failed validation")
            }
            val storage = MediaStoreBackupStorage(appCtx)
            val prefs = preferences(appCtx)
            val focus = storage.save(
                FOCUS_GUARD_FILE_NAME,
                root.toString(2),
                prefs.getString(KEY_FOCUS_GUARD_URI, null)
            )
            val streak = storage.save(
                STREAK_REPORT_FILE_NAME,
                streakJson,
                prefs.getString(KEY_STREAK_REPORT_URI, null)
            )
            prefs.edit()
                .putString(KEY_FOCUS_GUARD_URI, focus.uri.toString())
                .putString(KEY_STREAK_REPORT_URI, streak.uri.toString())
                .putLong(KEY_LAST_SUCCESS_MILLIS, now)
                .putLong(KEY_LAST_BACKUP_SIZE_BYTES, focus.sizeBytes)
                .putLong(KEY_LAST_STREAK_BACKUP_SIZE_BYTES, streak.sizeBytes)
                .putLong(KEY_NEXT_SCHEDULED_MILLIS, BackupScheduleCalculator.calculate(now).nextScheduledMillis)
                .putString(KEY_LAST_TIMEZONE_ID, ZoneId.systemDefault().id)
                .putString(KEY_STATUS, "SUCCESS")
                .putString(KEY_LAST_ERROR, "")
                .apply()
            return LocalBackupResult(focus.sizeBytes, streak.sizeBytes, now)
        } catch (e: Exception) {
            markStatus(appCtx, "FAILED", e.message ?: e.javaClass.simpleName)
            throw e
        }
    }

    fun inspectBackupFile(context: Context, uri: Uri): BackupInspection {
        val raw = MediaStoreBackupStorage(context.applicationContext).readVerified(uri)
        if (!isValidFocusGuardJson(raw)) throw IllegalArgumentException("Invalid Focus Guard backup")
        val exportedAt = JSONObject(raw).optLong("exportedAtMillis", -1L)
        val size = context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.SIZE),
            null,
            null,
            null
        )?.use { if (it.moveToFirst()) it.getLong(0) else raw.toByteArray().size.toLong() }
            ?: raw.toByteArray().size.toLong()
        if (size > MAX_VERIFICATION_BYTES) throw IOException("Backup exceeds the 15 MB verification limit")
        val newestLocalChange = newestLocalDataModified(context.applicationContext)
        return BackupInspection(uri, exportedAt, shouldBlockRestore(newestLocalChange, exportedAt, false), size)
    }

    fun inspectLocalBackup(context: Context): BackupInspection {
        val appCtx = context.applicationContext
        val uri = preferences(appCtx).getString(KEY_FOCUS_GUARD_URI, null)?.let(Uri::parse)
            ?: findDownloadUri(appCtx, FOCUS_GUARD_FILE_NAME)
            ?: throw IllegalStateException("Local Focus Guard backup was not found")
        return inspectBackupFile(appCtx, uri)
    }

    fun shouldBlockRestore(
        localDataModifiedMillis: Long,
        backupExportedAtMillis: Long,
        forceOverwriteNewerData: Boolean
    ): Boolean = !forceOverwriteNewerData &&
        localDataModifiedMillis > 0L && localDataModifiedMillis > backupExportedAtMillis

    fun restoreLocalBackup(
        context: Context,
        forceOverwriteNewerData: Boolean
    ): Result<BackupSummary> {
        return try {
            val appCtx = context.applicationContext
            val prefs = preferences(appCtx)
            val focusUri = prefs.getString(KEY_FOCUS_GUARD_URI, null)?.let(Uri::parse)
                ?: findDownloadUri(appCtx, FOCUS_GUARD_FILE_NAME)
                ?: return Result.failure(IllegalStateException("Local Focus Guard backup was not found"))
            val inspection = inspectBackupFile(appCtx, focusUri)
            if (shouldBlockRestore(newestLocalDataModified(appCtx), inspection.exportedAtMillis, forceOverwriteNewerData)) {
                return Result.failure(IllegalStateException("Local Data Is Newer"))
            }
            val restored = FocusGuardBackupManager.restoreBackupFromUri(appCtx, focusUri)
            if (restored.isFailure) return restored

            val streakUri = prefs.getString(KEY_STREAK_REPORT_URI, null)?.let(Uri::parse)
                ?: findDownloadUri(appCtx, STREAK_REPORT_FILE_NAME)
            if (streakUri != null) {
                val rawStreak = MediaStoreBackupStorage(appCtx).readVerified(streakUri)
                if (isValidStreakReportJson(rawStreak) &&
                    rawStreak.toByteArray().size <= MAX_VERIFICATION_BYTES
                ) {
                    val repository = StreakRepository(appCtx)
                    val merged = repository.importBackupJson(repository.load(), rawStreak)
                        ?: throw IllegalArgumentException("StreakReport backup contains no restorable data")
                    repository.save(merged)
                }
            }
            restored
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun findDownloadUri(context: Context, fileName: String): Uri? {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            arrayOf(fileName, MediaStoreBackupStorage.RELATIVE_PATH),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                return Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0).toString())
            }
        }
        return null
    }

    private fun newestLocalDataModified(context: Context): Long {
        val database = context.getDatabasePath(DailyEssentialsDatabaseHelper.DATABASE_NAME)
        val candidates = buildList {
            add(database)
            add(java.io.File(database.path + "-wal"))
            add(java.io.File(database.path + "-shm"))
            context.filesDir.walkTopDown().filter { it.isFile }.forEach(::add)
            listOf(
                java.io.File(context.applicationInfo.dataDir, "shared_prefs"),
                java.io.File(
                    context.createDeviceProtectedStorageContext().applicationInfo.dataDir,
                    "shared_prefs"
                )
            ).forEach { directory ->
                directory.listFiles()?.filter {
                    it.isFile && it.name !in setOf(
                        "$PREFS_NAME.xml",
                        "focus_guard_backup_prefs.xml"
                    )
                }?.forEach(::add)
            }
        }
        return candidates.asSequence()
            .filter { it.exists() && it.isFile }
            .map { it.lastModified() }
            .maxOrNull() ?: 0L
    }
}

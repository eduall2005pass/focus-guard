package com.focusguard.essentials.data.backup

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets

data class StoredBackup(val uri: Uri, val sizeBytes: Long)

class MediaStoreBackupStorage(private val context: Context) {
    fun save(fileName: String, rawJson: String, savedUri: String?): StoredBackup {
        require(isValidJson(fileName, rawJson)) { "Invalid JSON for $fileName" }
        val staging = File.createTempFile("focus_guard_backup_", ".json", context.cacheDir)
        try {
            FileOutputStream(staging).use { it.write(rawJson.toByteArray(StandardCharsets.UTF_8)) }
            if (staging.length() > MAX_VERIFICATION_BYTES) {
                throw IOException("Backup exceeds the 15 MB verification limit")
            }
            val existing = findExisting(fileName, savedUri)
            val uri = existing ?: insertPending(fileName)
            try {
                val output = context.contentResolver.openOutputStream(uri, "wt")
                    ?: throw IOException("Could not open $fileName for writing")
                output.use { input -> staging.inputStream().use { it.copyTo(input) } }
                if (!isValidJson(fileName, readVerified(uri))) {
                    throw IOException("Written backup failed JSON validation: $fileName")
                }
                context.contentResolver.update(uri, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null)
                val size = querySize(uri) ?: staging.length()
                return StoredBackup(uri, size)
            } catch (e: Exception) {
                if (existing == null) context.contentResolver.delete(uri, null, null)
                throw e
            }
        } finally {
            staging.delete()
        }
    }

    fun readVerified(uri: Uri): String {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Could not open backup for reading")
        val bytes = stream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_VERIFICATION_BYTES) {
                    throw IOException("Backup exceeds the 15 MB verification limit")
                }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
        return String(bytes, StandardCharsets.UTF_8)
    }

    private fun isValidJson(fileName: String, raw: String): Boolean = when (fileName) {
        FOCUS_GUARD_FILE_NAME -> isValidFocusGuardJson(raw)
        STREAK_REPORT_FILE_NAME -> isValidStreakReportJson(raw)
        else -> false
    }

    private fun findExisting(fileName: String, savedUri: String?): Uri? {
        savedUri?.let { runCatching { Uri.parse(it) }.getOrNull() }?.let { candidate ->
            if (candidate.scheme == "content" && isExpectedLocation(candidate, fileName)) return candidate
        }
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            arrayOf(fileName, RELATIVE_PATH),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                return Uri.withAppendedPath(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    cursor.getLong(0).toString()
                )
            }
        }
        return null
    }

    private fun insertPending(fileName: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_PATH)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Could not create $fileName in Downloads")
    }

    private fun isExpectedLocation(uri: Uri, fileName: String): Boolean =
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH),
            null,
            null,
            null
        )?.use { cursor ->
            cursor.moveToFirst() &&
                cursor.getString(0) == fileName &&
                cursor.getString(1) == RELATIVE_PATH
        } == true

    private fun querySize(uri: Uri): Long? =
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.SIZE), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }

    companion object {
        const val FOLDER_PATH = "Download/FocusGuard/"
        const val RELATIVE_PATH = "Download/FocusGuard/"
        const val FOCUS_GUARD_FILE_NAME = "focus_guard_backup.json"
        const val STREAK_REPORT_FILE_NAME = "streak_report_backup.json"
        const val MAX_VERIFICATION_BYTES = 15 * 1024 * 1024

        fun isValidFocusGuardJson(raw: String): Boolean = runCatching {
            val root = JSONObject(raw)
            root.optString("app") == "FocusGuard" &&
                root.optInt("schemaVersion", -1) >= 1 &&
                root.optJSONObject("database") != null &&
                root.optLong("exportedAtMillis", -1L) >= 0L
        }.getOrDefault(false)

        fun isValidStreakReportJson(raw: String): Boolean = runCatching {
            val root = JSONObject(raw)
            // The exporter writes settings flat ("plans", "acts", "letter") with no "cfg" object.
            root.optJSONObject("days") != null &&
                (root.optJSONArray("log") != null || root.optJSONObject("cfg") != null)
        }.getOrDefault(false)
    }
}

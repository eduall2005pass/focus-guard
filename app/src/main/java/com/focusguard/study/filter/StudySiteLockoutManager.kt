package com.focusguard.study.filter

import android.content.Context
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

sealed class SiteLockoutEvent {
    data class Allowed(val fastCount: Int, val slowCount: Int) : SiteLockoutEvent()
    data class Triggered(val lockoutUntilMillis: Long, val durationMinutes: Int, val reason: String) : SiteLockoutEvent()
    data class AlreadyLocked(val lockoutUntilMillis: Long, val remainingMillis: Long, val reason: String) : SiteLockoutEvent()
}

/**
 * Tracks frequent study site additions and locks the Study Sites tab when burst thresholds are hit:
 * - 5 site additions within 2 minutes  -> Study Sites tab locked for 6 hours (360 minutes)
 * - 10 site additions within 10 minutes -> Study Sites tab locked for 12 hours (720 minutes)
 *
 * During lockout, ONLY deleting custom sites is permitted; adding, editing, opening sites,
 * and Telegram are blocked. Persisted in device-protected storage with monotonic clock backup.
 */
class StudySiteLockoutManager(
    private val context: Context? = null,
    private val customStorageDir: File? = null,
    private val nowProvider: () -> Long = { System.currentTimeMillis() },
    private val monotonicProvider: () -> Long = { defaultMonotonicNow() }
) {
    private val storageFile: File by lazy {
        File(resolveStorageDir(), FILE_NAME)
    }

    private val storageKey: String by lazy {
        try {
            storageFile.canonicalPath
        } catch (_: Exception) {
            storageFile.absolutePath
        }
    }

    companion object {
        private const val TAG = "FocusGuard_SiteLockout"
        private const val FILE_NAME = "study_site_lockout.json"

        const val FAST_WINDOW_MILLIS = 2 * 60 * 1000L       // 2 minutes
        const val FAST_THRESHOLD = 5                         // 5 additions -> 6 hours
        const val FAST_LOCKOUT_MINUTES = 6 * 60              // 360 minutes

        const val SLOW_WINDOW_MILLIS = 10 * 60 * 1000L      // 10 minutes
        const val SLOW_THRESHOLD = 10                        // 10 additions -> 12 hours
        const val SLOW_LOCKOUT_MINUTES = 12 * 60             // 720 minutes

        private val STORAGE_LOCK = Any()
        private val pathVersions = ConcurrentHashMap<String, AtomicLong>()

        @Volatile
        private var sharedInstance: StudySiteLockoutManager? = null

        fun getInstance(context: Context): StudySiteLockoutManager {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: StudySiteLockoutManager(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }

        fun formatRemainingTime(remainingMillis: Long): String {
            val totalSeconds = (remainingMillis / 1000L).coerceAtLeast(0L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }

        private fun defaultMonotonicNow(): Long {
            return try {
                val elapsed = SystemClock.elapsedRealtime()
                if (elapsed > 0L) elapsed else System.nanoTime() / 1_000_000L
            } catch (_: Throwable) {
                System.nanoTime() / 1_000_000L
            }
        }
    }

    private val additionTimestamps = mutableListOf<Long>()
    private var lockoutUntil: Long = 0L
    private var lockoutUntilElapsed: Long = 0L
    private var lockoutStartElapsed: Long = 0L
    private var lockoutReason: String = ""
    private var lastLoadedVersion: Long = -1L
    private var lastLoadedModified: Long = -1L

    init {
        synchronized(STORAGE_LOCK) {
            syncFromDiskIfNeeded()
            pruneExpired()
        }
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
                    val tempFile = File(deDir, "$FILE_NAME.migrate.tmp")
                    ceFile.copyTo(tempFile, overwrite = true)
                    if (!tempFile.renameTo(deFile)) {
                        ceFile.copyTo(deFile, overwrite = true)
                        tempFile.delete()
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "CE-to-DE site lockout migration notice: ${e.message}")
        }
    }

    private fun computeRemainingMillis(
        now: Long = nowProvider(),
        elapsed: Long = monotonicProvider()
    ): Long {
        val wallRemaining = if (lockoutUntil > now) lockoutUntil - now else 0L
        val monoRemaining = if (lockoutUntilElapsed > 0L && elapsed >= lockoutStartElapsed && lockoutUntilElapsed > elapsed) {
            lockoutUntilElapsed - elapsed
        } else {
            0L
        }
        return maxOf(wallRemaining, monoRemaining)
    }

    private fun extendLockout(now: Long, durationMillis: Long) {
        val elapsed = monotonicProvider()
        val newWallUntil = now + durationMillis
        val prevMonoUntil = if (lockoutUntilElapsed > 0L && elapsed >= lockoutStartElapsed) {
            lockoutUntilElapsed
        } else {
            0L
        }
        val newMonoUntil = elapsed + durationMillis
        lockoutUntil = maxOf(lockoutUntil, newWallUntil)
        lockoutStartElapsed = elapsed
        lockoutUntilElapsed = maxOf(prevMonoUntil, newMonoUntil)
    }

    fun isLocked(): Boolean = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        pruneExpired()
        computeRemainingMillis() > 0L
    }

    fun getRemainingMillis(): Long = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        pruneExpired()
        computeRemainingMillis()
    }

    fun getLockoutReason(): String = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        pruneExpired()
        if (computeRemainingMillis() > 0L) lockoutReason else ""
    }

    fun getFastWindowCount(): Int = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        pruneExpired()
        val now = nowProvider()
        additionTimestamps.count { now - it <= FAST_WINDOW_MILLIS }
    }

    fun getSlowWindowCount(): Int = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        pruneExpired()
        additionTimestamps.size
    }

    /**
     * Records a new site addition (or domain-changing edit) attempt.
     * Rejects and triggers lockout if:
     * - Already locked
     * - 5th addition within 2 minutes (locks for 6 hours)
     * - 10th addition within 10 minutes (locks for 12 hours)
     */
    fun recordSiteAdditionAttempt(): SiteLockoutEvent = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        val now = nowProvider()
        pruneExpired(now)

        val existingRemaining = computeRemainingMillis(now)
        if (existingRemaining > 0L) {
            return@synchronized SiteLockoutEvent.AlreadyLocked(
                lockoutUntilMillis = lockoutUntil,
                remainingMillis = existingRemaining,
                reason = lockoutReason.ifBlank {
                    "Study Sites locked (${formatRemainingTime(existingRemaining)} remaining). Only deleting sites is allowed."
                }
            )
        }

        additionTimestamps.add(now)
        val fastCount = additionTimestamps.count { now - it <= FAST_WINDOW_MILLIS }
        val slowCount = additionTimestamps.size

        if (slowCount >= SLOW_THRESHOLD) {
            val durationMillis = SLOW_LOCKOUT_MINUTES * 60_000L
            extendLockout(now, durationMillis)
            lockoutReason = "10 sites added within 10 minutes — Study Sites locked for 12 hours. Only deleting sites is allowed."
            additionTimestamps.clear()
            saveState()
            Log.w(TAG, lockoutReason)
            return@synchronized SiteLockoutEvent.Triggered(lockoutUntil, SLOW_LOCKOUT_MINUTES, lockoutReason)
        }

        if (fastCount >= FAST_THRESHOLD) {
            val durationMillis = FAST_LOCKOUT_MINUTES * 60_000L
            extendLockout(now, durationMillis)
            lockoutReason = "5 sites added within 2 minutes — Study Sites locked for 6 hours. Only deleting sites is allowed."
            additionTimestamps.clear()
            saveState()
            Log.w(TAG, lockoutReason)
            return@synchronized SiteLockoutEvent.Triggered(lockoutUntil, FAST_LOCKOUT_MINUTES, lockoutReason)
        }

        saveState()
        SiteLockoutEvent.Allowed(fastCount, slowCount)
    }

    fun adminClearLockout() {
        synchronized(STORAGE_LOCK) {
            syncFromDiskIfNeeded()
            lockoutUntil = 0L
            lockoutUntilElapsed = 0L
            lockoutStartElapsed = 0L
            lockoutReason = ""
            additionTimestamps.clear()
            saveState()
            Log.i(TAG, "Admin cleared Study Sites lockout.")
        }
    }

    private fun pruneExpired(now: Long = nowProvider()) {
        val elapsed = monotonicProvider()
        var dirty = false

        val cutoff = now - SLOW_WINDOW_MILLIS
        val removed = additionTimestamps.removeAll { it < cutoff || it > now + 60_000L }
        if (removed) dirty = true

        if ((lockoutUntil > 0L || lockoutUntilElapsed > 0L) && computeRemainingMillis(now, elapsed) <= 0L) {
            lockoutUntil = 0L
            lockoutUntilElapsed = 0L
            lockoutStartElapsed = 0L
            lockoutReason = ""
            dirty = true
        }

        if (dirty) {
            saveState()
        }
    }

    private fun syncFromDiskIfNeeded() {
        val currentVersion = pathVersions[storageKey]?.get() ?: 0L
        val currentModified = if (storageFile.exists()) storageFile.lastModified() else 0L
        if (lastLoadedVersion != currentVersion || lastLoadedModified != currentModified) {
            loadState()
            lastLoadedVersion = currentVersion
            lastLoadedModified = currentModified
        }
    }

    private fun loadState() {
        if (!storageFile.exists()) {
            additionTimestamps.clear()
            lockoutUntil = 0L
            lockoutUntilElapsed = 0L
            lockoutStartElapsed = 0L
            lockoutReason = ""
            return
        }
        try {
            val json = JSONObject(storageFile.readText())
            lockoutUntil = json.optLong("lockoutUntil", 0L)
            lockoutUntilElapsed = json.optLong("lockoutUntilElapsed", 0L)
            lockoutStartElapsed = json.optLong("lockoutStartElapsed", 0L)
            lockoutReason = json.optString("lockoutReason", "")
            val arr = json.optJSONArray("additionTimestamps") ?: JSONArray()
            additionTimestamps.clear()
            for (i in 0 until arr.length()) {
                additionTimestamps.add(arr.getLong(i))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load study site lockout state: ${e.message}")
        }
    }

    private fun saveState() {
        try {
            storageFile.parentFile?.mkdirs()
            val json = JSONObject().apply {
                put("lockoutUntil", lockoutUntil)
                put("lockoutUntilElapsed", lockoutUntilElapsed)
                put("lockoutStartElapsed", lockoutStartElapsed)
                put("lockoutReason", lockoutReason)
                put("additionTimestamps", JSONArray(additionTimestamps))
            }
            val tmpFile = File(storageFile.parentFile ?: File("."), "$FILE_NAME.tmp")
            tmpFile.writeText(json.toString(2))
            if (!tmpFile.renameTo(storageFile)) {
                storageFile.writeText(json.toString(2))
                tmpFile.delete()
            }
            val version = pathVersions.computeIfAbsent(storageKey) { AtomicLong(0L) }.incrementAndGet()
            lastLoadedVersion = version
            lastLoadedModified = storageFile.lastModified()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save study site lockout state: ${e.message}")
        }
    }
}

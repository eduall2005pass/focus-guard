package com.focusguard.study.filter

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.policy.PolicyConfigRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

sealed class CoolingOffEvent {
    data class Warning(val currentAttempts: Int, val remainingUntilLock: Int) : CoolingOffEvent()
    data class Triggered(val lockoutUntilMillis: Long, val durationMinutes: Int) : CoolingOffEvent()
}

/**
 * Manages the sliding-window violation tracker and cooling-off lockout.
 *
 * Rule:
 * - Window: 10 minutes (600,000 ms)
 * - Threshold: configurable via PolicyConfigRepository (default 10 violations)
 * - Consequence: Emergency Restricted Mode (default 1 hour)
 * - Permitted apps during restriction: Phone, SMS, Maps, Notes, Files, Music, Islamic apps
 * - All other distraction and AI apps suspended via Device Policy Manager
 * - Persisted in device-protected storage across app restarts and reboots
 */
class StudyCoolingOffManager(
    private val context: Context? = null,
    private val customStorageDir: File? = null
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
        private const val TAG = "FocusGuard_CoolingOff"
        private const val FILE_NAME = "study_cooling_off.json"

        const val WINDOW_MILLIS = 10 * 60 * 1000L       // 10 minutes sliding window
        const val THRESHOLD_ATTEMPTS = 10                // 10 violations threshold
        const val EMERGENCY_RESTRICTION_MINUTES = 60    // 1 hour
        const val BASE_LOCKOUT_MINUTES = 60              // 1 hour
        const val ESCALATED_LOCKOUT_MINUTES = 60         // 1 hour

        private val STORAGE_LOCK = Any()
        private val DPC_LOCK = Any()
        private val dpcExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "FocusGuard-CoolingOff-DPC").apply { isDaemon = true }
        }
        private val pathVersions = ConcurrentHashMap<String, AtomicLong>()

        @Volatile
        private var sharedInstance: StudyCoolingOffManager? = null

        fun getInstance(context: Context): StudyCoolingOffManager {
            return sharedInstance ?: synchronized(this) {
                sharedInstance ?: StudyCoolingOffManager(context.applicationContext).also {
                    sharedInstance = it
                }
            }
        }
    }

    private val violationTimestamps = mutableListOf<Long>()
    private var lockoutUntil: Long = 0L
    private var lockoutUntilElapsed: Long = 0L
    private var lockoutStartElapsed: Long = 0L
    private var lockoutReason: String = ""
    private var triggerCountToday: Int = 0
    private var lastTriggerDay: Long = 0L
    private var totalViolationsCount: Int = 0
    private var lastLoadedVersion: Long = -1L
    private var lastLoadedModified: Long = -1L

    init {
        synchronized(STORAGE_LOCK) {
            syncFromDiskIfNeeded()
            pruneExpired()
        }
    }

    private fun monotonicNow(): Long {
        return try {
            val elapsed = SystemClock.elapsedRealtime()
            if (elapsed > 0L) elapsed else System.nanoTime() / 1_000_000L
        } catch (_: Throwable) {
            System.nanoTime() / 1_000_000L
        }
    }

    private fun computeRemainingMillis(
        now: Long = System.currentTimeMillis(),
        elapsed: Long = monotonicNow()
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
        val elapsed = monotonicNow()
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

    private fun runDpcSerialized(action: (Context) -> Unit) {
        val ctx = context ?: return
        val task = {
            synchronized(DPC_LOCK) {
                action(ctx)
            }
        }
        val isMainThread = try {
            Looper.myLooper() == Looper.getMainLooper()
        } catch (_: Throwable) {
            false
        }
        if (isMainThread) {
            dpcExecutor.execute { task() }
        } else {
            task()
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
                    val tempFile = File(deDir, "study_cooling_off.json.migrate.tmp")
                    ceFile.copyTo(tempFile, overwrite = true)
                    if (!tempFile.renameTo(deFile)) {
                        ceFile.copyTo(deFile, overwrite = true)
                        tempFile.delete()
                    }
                    Log.i(TAG, "Migrated cooling-off state from CE storage to DE storage.")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "CE-to-DE cooling-off migration notice: ${e.message}")
        }
    }

    private fun getCustomAllowedPackages(ctx: Context): Set<String> {
        return try {
            val repo = AllowlistRepository(ctx.applicationContext)
            runBlocking {
                withTimeoutOrNull(2000L) {
                    repo.customAllowedPackagesFlow.first()
                }
            } ?: emptySet()
        } catch (e: Exception) {
            Log.w(TAG, "Could not load custom allowlist packages: ${e.message}")
            emptySet()
        }
    }

    fun isCoolingOffActive(): Boolean = synchronized(STORAGE_LOCK) {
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
        lockoutReason
    }

    fun getRecentAttemptsCount(): Int = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        pruneExpired()
        violationTimestamps.size
    }

    fun getTotalViolationsCount(): Int = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        totalViolationsCount
    }

    fun getRemainingUntilLock(): Int = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        pruneExpired()
        val activeThreshold = PolicyConfigRepository.cachedConfig.coolingOffThreshold
        (activeThreshold - violationTimestamps.size).coerceAtLeast(0)
    }

    /**
     * Records an explicit detection attempt.
     * Evaluates the 10-minute sliding window and triggers Emergency Restricted Mode if threshold is reached.
     */
    fun recordViolation(detectedWord: String): CoolingOffEvent = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        val now = System.currentTimeMillis()
        pruneExpired()

        // If already in emergency restricted mode, keep active
        val existingRemaining = computeRemainingMillis(now)
        if (existingRemaining > 0L) {
            val remainingMin = (existingRemaining / 60000L).toInt() + 1
            return@synchronized CoolingOffEvent.Triggered(lockoutUntil, remainingMin)
        }

        violationTimestamps.add(now)
        totalViolationsCount++

        val activeThreshold = context?.let {
            PolicyConfigRepository.getInstance(it).getConfig().coolingOffThreshold
        } ?: PolicyConfigRepository.cachedConfig.coolingOffThreshold

        if (violationTimestamps.size >= activeThreshold) {
            val durationMinutes = context?.let {
                PolicyConfigRepository.getInstance(it).getConfig().coolingOffDurationMinutes
            } ?: EMERGENCY_RESTRICTION_MINUTES

            extendLockout(now, durationMinutes * 60 * 1000L)
            lockoutReason = "1-hour cooling-off mode is active. Only Phone, SMS, Maps, Notes, Files, Music, and Islamic apps are available."
            violationTimestamps.clear()
            saveState()

            runDpcSerialized { ctx ->
                try {
                    val dpc = DevicePolicyController(ctx)
                    dpc.enforceEmergencyRestrictedPolicy(true)
                } catch (e: Exception) {
                    Log.w(TAG, "Emergency policy enforcement notice: ${e.message}")
                }
            }

            Log.w(TAG, "Emergency Restricted Mode triggered: active for $durationMinutes minutes until $lockoutUntil")
            CoolingOffEvent.Triggered(lockoutUntil, durationMinutes)
        } else {
            saveState()
            val remaining = (activeThreshold - violationTimestamps.size).coerceAtLeast(0)
            CoolingOffEvent.Warning(violationTimestamps.size, remaining)
        }
    }

    /**
     * Allows Admin to clear the lockout using secure device credentials in an emergency.
     */
    fun adminClearLockout() {
        synchronized(STORAGE_LOCK) {
            syncFromDiskIfNeeded()
            lockoutUntil = 0L
            lockoutUntilElapsed = 0L
            lockoutStartElapsed = 0L
            lockoutReason = ""
            violationTimestamps.clear()
            saveState()

            runDpcSerialized { ctx ->
                try {
                    val customAllowedPackages = getCustomAllowedPackages(ctx)
                    val dpc = DevicePolicyController(ctx)
                    dpc.enforceEmergencyRestrictedPolicy(false, customAllowedPackages)
                } catch (e: Exception) {
                    Log.w(TAG, "Error reverting emergency policy: ${e.message}")
                }
            }
            Log.i(TAG, "Admin cleared emergency cooling-off lockout.")
        }
    }

    /**
     * Activates an instant user-initiated Focus Block (1h / 2h / 3h) without requiring Admin PIN.
     * Early unlock still requires Admin Security PIN via adminClearLockout().
     */
    fun activateManualFocusBlock(durationMinutes: Int): CoolingOffEvent.Triggered = synchronized(STORAGE_LOCK) {
        syncFromDiskIfNeeded()
        val safeMinutes = durationMinutes.coerceIn(15, 360)
        val now = System.currentTimeMillis()
        val prevRemaining = computeRemainingMillis(now)
        val newDurationMillis = safeMinutes * 60_000L
        extendLockout(now, newDurationMillis)
        if (newDurationMillis >= prevRemaining || lockoutReason.isBlank()) {
            val hoursLabel = if (safeMinutes % 60 == 0) "${safeMinutes / 60}h" else "${safeMinutes}m"
            lockoutReason = "Instant Focus Block ($hoursLabel) is active. Only essential apps and GTC are available."
        }
        violationTimestamps.clear()
        saveState()

        runDpcSerialized { ctx ->
            try {
                val dpc = DevicePolicyController(ctx)
                dpc.enforceEmergencyRestrictedPolicy(true)
            } catch (e: Exception) {
                Log.w(TAG, "Instant Focus Block enforcement notice: ${e.message}")
            }
        }
        val effectiveMinutes = ((computeRemainingMillis(now) + 59_999L) / 60_000L).toInt().coerceAtLeast(safeMinutes)
        Log.i(TAG, "Instant Focus Block activated for $effectiveMinutes minutes until $lockoutUntil")
        CoolingOffEvent.Triggered(lockoutUntil, effectiveMinutes)
    }

    fun forceTriggerLockout(durationMinutes: Int = EMERGENCY_RESTRICTION_MINUTES) {
        synchronized(STORAGE_LOCK) {
            syncFromDiskIfNeeded()
            val now = System.currentTimeMillis()
            val prevRemaining = computeRemainingMillis(now)
            val newDurationMillis = durationMinutes * 60 * 1000L
            extendLockout(now, newDurationMillis)
            if (newDurationMillis >= prevRemaining || lockoutReason.isBlank()) {
                lockoutReason = "Cooling-off mode is active for $durationMinutes minutes. Only essential apps are available."
            }
            violationTimestamps.clear()
            saveState()
            runDpcSerialized { ctx ->
                try {
                    DevicePolicyController(ctx).enforceEmergencyRestrictedPolicy(true)
                } catch (_: Exception) {}
            }
        }
    }

    private fun pruneExpired() {
        val now = System.currentTimeMillis()
        val elapsed = monotonicNow()
        violationTimestamps.removeAll { now - it > WINDOW_MILLIS }
        val hadLockout = lockoutUntil != 0L || lockoutUntilElapsed != 0L
        if (hadLockout && computeRemainingMillis(now, elapsed) == 0L) {
            lockoutUntil = 0L
            lockoutUntilElapsed = 0L
            lockoutStartElapsed = 0L
            lockoutReason = ""
            saveState()
            runDpcSerialized { ctx ->
                try {
                    val customAllowedPackages = getCustomAllowedPackages(ctx)
                    val dpc = DevicePolicyController(ctx)
                    dpc.enforceEmergencyRestrictedPolicy(false, customAllowedPackages)
                } catch (e: Exception) {
                    Log.w(TAG, "Error reverting emergency policy after expiry: ${e.message}")
                }
            }
        }
    }

    private fun syncFromDiskIfNeeded() {
        val versionCounter = pathVersions.computeIfAbsent(storageKey) { AtomicLong(0L) }
        val currentVersion = versionCounter.get()
        val fileExists = storageFile.exists()
        val fileModified = if (fileExists) storageFile.lastModified() else 0L

        if (lastLoadedVersion == currentVersion && lastLoadedModified == fileModified) {
            return
        }

        if (!fileExists) {
            violationTimestamps.clear()
            lockoutUntil = 0L
            lockoutUntilElapsed = 0L
            lockoutStartElapsed = 0L
            lockoutReason = ""
            triggerCountToday = 0
            lastTriggerDay = 0L
            totalViolationsCount = 0
            lastLoadedVersion = currentVersion
            lastLoadedModified = 0L
            return
        }

        try {
            val content = storageFile.readText()
            val json = JSONObject(content)
            lockoutUntil = json.optLong("lockoutUntil", 0L)
            lockoutUntilElapsed = json.optLong("lockoutUntilElapsed", 0L)
            lockoutStartElapsed = json.optLong("lockoutStartElapsed", 0L)
            lockoutReason = json.optString("lockoutReason", "")
            triggerCountToday = json.optInt("triggerCountToday", 0)
            lastTriggerDay = json.optLong("lastTriggerDay", 0L)
            totalViolationsCount = json.optInt("totalViolationsCount", 0)

            val array = json.optJSONArray("violations")
            violationTimestamps.clear()
            if (array != null) {
                for (i in 0 until array.length()) {
                    violationTimestamps.add(array.getLong(i))
                }
            }
            lastLoadedVersion = currentVersion
            lastLoadedModified = fileModified
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load cooling-off state: ${e.message}", e)
        }
    }

    private fun saveState() {
        try {
            storageFile.parentFile?.mkdirs()
            val json = JSONObject()
            json.put("lockoutUntil", lockoutUntil)
            json.put("lockoutUntilElapsed", lockoutUntilElapsed)
            json.put("lockoutStartElapsed", lockoutStartElapsed)
            json.put("lockoutReason", lockoutReason)
            json.put("triggerCountToday", triggerCountToday)
            json.put("lastTriggerDay", lastTriggerDay)
            json.put("totalViolationsCount", totalViolationsCount)

            val array = JSONArray()
            for (ts in violationTimestamps) {
                array.put(ts)
            }
            json.put("violations", array)

            val tempFile = File(storageFile.parentFile ?: File("."), "study_cooling_off.json.tmp")
            tempFile.writeText(json.toString(2))
            if (!tempFile.renameTo(storageFile)) {
                storageFile.writeText(json.toString(2))
                tempFile.delete()
            }

            val newVersion = pathVersions.computeIfAbsent(storageKey) { AtomicLong(0L) }.incrementAndGet()
            lastLoadedVersion = newVersion
            lastLoadedModified = storageFile.lastModified()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save cooling-off state: ${e.message}", e)
        }
    }
}

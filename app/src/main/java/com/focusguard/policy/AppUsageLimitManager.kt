package com.focusguard.policy

import android.content.Context
import android.content.SharedPreferences
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.study.filter.StudyCoolingOffManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppUsageLimitManager(private val context: Context) {

    private val prefs: SharedPreferences = run {
        val appCtx = context.applicationContext
        val dpCtx = appCtx.createDeviceProtectedStorageContext()
        ensurePrefsMigrated(appCtx, dpCtx)
        dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    companion object {
        private const val TAG = "FocusGuard_UsageLimit"
        private const val PREFS_NAME = "focus_guard_usage_limits"
        private const val KEY_LAST_RESET_DATE = "last_reset_date"
        private const val KEY_PREFIX_USAGE = "usage_millis_"

        private val stateLock = Any()

        @Volatile
        private var prefsMigrated = false

        private fun ensurePrefsMigrated(appCtx: Context, dpCtx: Context) {
            if (prefsMigrated) return
            synchronized(stateLock) {
                if (prefsMigrated) return
                val unlocked = try {
                    appCtx.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked ?: true
                } catch (_: Exception) {
                    false
                }
                if (!unlocked) return
                try {
                    dpCtx.moveSharedPreferencesFrom(appCtx, PREFS_NAME)
                    prefsMigrated = true
                } catch (e: Exception) {
                    Log.w(TAG, "Deferred SharedPreferences migration for $PREFS_NAME: ${e.message}")
                }
            }
        }

        @Volatile
        private var currentForegroundPackage: String? = null

        @Volatile
        private var foregroundStartTimeElapsed: Long = 0L

        val DAILY_LIMITS_MINUTES: Map<String, Int> = mapOf(
            "com.whatsapp" to 60,
            "com.whatsapp.w4b" to 60,
            "com.mahfil.app" to 60,
            "com.openai.chatgpt" to 60,
            DevicePolicyController.GEMINI_BARD_PACKAGE to 90,
            "com.anthropic.claude" to 90
        )

        fun getActiveLimits(context: Context? = null): Map<String, Int> {
            return try {
                if (context != null) {
                    PolicyConfigRepository.getInstance(context.applicationContext).getConfig().dailyLimitsMinutes
                } else {
                    PolicyConfigRepository.cachedConfig.dailyLimitsMinutes
                }
            } catch (_: Exception) {
                PolicyConfigRepository.cachedConfig.dailyLimitsMinutes
            }
        }

        fun isMonitoredPackage(packageName: String, context: Context? = null): Boolean {
            return getActiveLimits(context).containsKey(packageName)
        }

        fun getLimitMinutes(packageName: String, context: Context? = null): Int {
            return getActiveLimits(context)[packageName] ?: Int.MAX_VALUE
        }

        fun getLimitMillis(packageName: String, context: Context? = null): Long {
            val minutes = getActiveLimits(context)[packageName] ?: return Long.MAX_VALUE
            return minutes.toLong() * 60_000L
        }

        fun isLimitExceeded(packageName: String, currentUsageMillis: Long, context: Context? = null): Boolean {
            val limit = getLimitMillis(packageName, context)
            return currentUsageMillis >= limit
        }

        fun getDisplayName(packageName: String): String {
            return when (packageName) {
                "com.whatsapp" -> "WhatsApp"
                "com.whatsapp.w4b" -> "WhatsApp Business"
                "com.mahfil.app" -> "Mahfil"
                "com.openai.chatgpt" -> "ChatGPT"
                DevicePolicyController.GEMINI_BARD_PACKAGE -> "Gemini"
                "com.anthropic.claude" -> "Claude"
                else -> packageName
            }
        }

        fun getDisplayName(context: Context, packageName: String): String {
            val known = getDisplayName(packageName)
            if (known != packageName) return known
            return try {
                val pm = context.applicationContext.packageManager
                val info = pm.getApplicationInfo(packageName, 0)
                pm.getApplicationLabel(info).toString().ifBlank { packageName }
            } catch (_: Exception) {
                packageName
            }
        }
    }

    private fun isScreenInteractive(): Boolean {
        return try {
            val powerManager = context.applicationContext.getSystemService(PowerManager::class.java)
            powerManager == null || powerManager.isInteractive
        } catch (_: Exception) {
            true
        }
    }

    private fun isForwardDateChange(lastReset: String, today: String): Boolean {
        val lastInt = lastReset.toIntOrNull()
        val todayInt = today.toIntOrNull()
        return if (lastInt != null && todayInt != null) {
            todayInt > lastInt
        } else {
            today > lastReset
        }
    }

    private fun triggerDailyLimitUnsuspendAsync(packagesToRestore: Set<String>) {
        if (packagesToRestore.isEmpty()) return
        val appCtx = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val controller = DevicePolicyController(appCtx)
                if (!controller.isDeviceOwner()) return@launch
                DowntimeManager.ensureConfigLoaded(appCtx)
                if (DowntimeManager.isDowntimeActive(appCtx)) {
                    Log.i(TAG, "Skipping daily-limit unsuspend on new day because Downtime is active.")
                    return@launch
                }
                val isCoolingOff = try {
                    StudyCoolingOffManager.getInstance(appCtx).isCoolingOffActive()
                } catch (_: Exception) {
                    false
                }
                if (isCoolingOff) {
                    Log.i(TAG, "Skipping daily-limit unsuspend on new day because Cooling-Off is active.")
                    return@launch
                }
                val customAllowed = try {
                    AllowlistRepository(appCtx).customAllowedPackagesFlow.first()
                } catch (_: Exception) {
                    emptySet()
                }
                for (pkg in packagesToRestore) {
                    try {
                        controller.evaluatePackage(pkg, customAllowed)
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not re-evaluate $pkg on new day: ${e.message}")
                    }
                }
                Log.i(TAG, "Re-evaluated ${packagesToRestore.size} monitored packages after daily usage reset.")
            } catch (e: Exception) {
                Log.w(TAG, "Error unsuspending daily-limit packages on new day: ${e.message}")
            }
        }
    }

    fun checkAndResetDailyUsage(): Boolean {
        var packagesToRestore: Set<String>? = null
        val didReset = synchronized(stateLock) {
            val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
            val lastReset = prefs.getString(KEY_LAST_RESET_DATE, null)

            if (lastReset == null) {
                prefs.edit().putString(KEY_LAST_RESET_DATE, today).apply()
                return@synchronized false
            }

            if (lastReset == today) {
                return@synchronized false
            }

            if (!isForwardDateChange(lastReset, today)) {
                Log.w(TAG, "Ignoring backward date change ($today vs $lastReset) to prevent daily limit bypass.")
                return@synchronized false
            }

            Log.i(TAG, "New day detected ($today vs $lastReset). Resetting all app screen time limits.")
            val editor = prefs.edit()
            val keysToClear = LinkedHashSet<String>()
            val monitoredPackages = LinkedHashSet<String>()
            for (key in prefs.all.keys) {
                if (key != KEY_LAST_RESET_DATE && (key.startsWith(KEY_PREFIX_USAGE) || key.startsWith("usage_"))) {
                    keysToClear.add(key)
                    if (key.startsWith(KEY_PREFIX_USAGE)) {
                        val pkg = key.removePrefix(KEY_PREFIX_USAGE)
                        if (pkg.isNotBlank()) monitoredPackages.add(pkg)
                    }
                }
            }
            for (pkg in DAILY_LIMITS_MINUTES.keys) {
                keysToClear.add(KEY_PREFIX_USAGE + pkg)
                monitoredPackages.add(pkg)
            }
            for (pkg in getActiveLimits(context).keys) {
                keysToClear.add(KEY_PREFIX_USAGE + pkg)
                monitoredPackages.add(pkg)
            }
            for (key in keysToClear) {
                editor.remove(key)
            }
            editor.putString(KEY_LAST_RESET_DATE, today)
            editor.apply()
            if (currentForegroundPackage != null && foregroundStartTimeElapsed > 0L) {
                foregroundStartTimeElapsed = if (isScreenInteractive()) {
                    SystemClock.elapsedRealtime()
                } else {
                    0L
                }
            }
            packagesToRestore = monitoredPackages
            true
        }

        if (didReset) {
            packagesToRestore?.let { triggerDailyLimitUnsuspendAsync(it) }
        }
        return didReset
    }

    fun resetTodayUsage(packageName: String) {
        synchronized(stateLock) {
            prefs.edit().remove(KEY_PREFIX_USAGE + packageName).apply()
            if (currentForegroundPackage == packageName) {
                foregroundStartTimeElapsed = if (isScreenInteractive()) {
                    SystemClock.elapsedRealtime()
                } else {
                    0L
                }
            }
            Log.i(TAG, "Admin reset today's usage for $packageName")
        }
    }

    fun getTodayUsageMillis(packageName: String): Long {
        checkAndResetDailyUsage()
        return synchronized(stateLock) {
            var stored = prefs.getLong(KEY_PREFIX_USAGE + packageName, 0L)
            if (currentForegroundPackage == packageName &&
                foregroundStartTimeElapsed > 0L &&
                isScreenInteractive()
            ) {
                val ongoing = SystemClock.elapsedRealtime() - foregroundStartTimeElapsed
                if (ongoing > 0L) {
                    stored += ongoing
                }
            }
            stored
        }
    }

    fun isPackageLimitExceeded(packageName: String): Boolean {
        if (!isMonitoredPackage(packageName, context)) return false
        val usage = getTodayUsageMillis(packageName)
        return isLimitExceeded(packageName, usage, context)
    }

    fun ensureTrackingForeground(packageName: String) {
        checkAndResetDailyUsage()
        synchronized(stateLock) {
            if (!isScreenInteractive()) {
                foregroundStartTimeElapsed = 0L
                return
            }
            if (isMonitoredPackage(packageName, context)) {
                if (currentForegroundPackage != packageName) {
                    if (currentForegroundPackage != null) {
                        flushOngoingUsageLocked()
                    }
                    currentForegroundPackage = packageName
                    foregroundStartTimeElapsed = SystemClock.elapsedRealtime()
                } else if (foregroundStartTimeElapsed <= 0L) {
                    foregroundStartTimeElapsed = SystemClock.elapsedRealtime()
                }
            } else if (currentForegroundPackage != null) {
                flushOngoingUsageLocked()
                currentForegroundPackage = null
                foregroundStartTimeElapsed = 0L
            }
        }
    }

    fun onAppForegrounded(packageName: String) {
        checkAndResetDailyUsage()
        synchronized(stateLock) {
            if (!isScreenInteractive()) {
                foregroundStartTimeElapsed = 0L
                return
            }
            if (currentForegroundPackage == packageName) {
                if (!isMonitoredPackage(packageName, context)) {
                    flushOngoingUsageLocked()
                    currentForegroundPackage = null
                    foregroundStartTimeElapsed = 0L
                } else if (foregroundStartTimeElapsed > 0L) {
                    flushOngoingUsageLocked()
                } else {
                    foregroundStartTimeElapsed = SystemClock.elapsedRealtime()
                }
                return
            }

            if (currentForegroundPackage != null) {
                flushOngoingUsageLocked()
            }

            if (isMonitoredPackage(packageName, context)) {
                currentForegroundPackage = packageName
                foregroundStartTimeElapsed = SystemClock.elapsedRealtime()
            } else {
                currentForegroundPackage = null
                foregroundStartTimeElapsed = 0L
            }
        }
    }

    fun onAppBackgrounded() {
        checkAndResetDailyUsage()
        synchronized(stateLock) {
            flushOngoingUsageLocked()
            currentForegroundPackage = null
            foregroundStartTimeElapsed = 0L
        }
    }

    fun flushOngoingUsage() {
        if (checkAndResetDailyUsage()) return
        synchronized(stateLock) {
            flushOngoingUsageLocked()
        }
    }

    private fun flushOngoingUsageLocked() {
        val pkg = currentForegroundPackage ?: return
        if (foregroundStartTimeElapsed <= 0L) return

        if (!isScreenInteractive()) {
            foregroundStartTimeElapsed = 0L
            return
        }

        val now = SystemClock.elapsedRealtime()
        val duration = now - foregroundStartTimeElapsed
        if (duration > 0L) {
            val previous = prefs.getLong(KEY_PREFIX_USAGE + pkg, 0L)
            val updated = previous + duration
            prefs.edit().putLong(KEY_PREFIX_USAGE + pkg, updated).apply()
            Log.d(TAG, "Flushed usage for $pkg: +${duration / 1000L}s, total: ${updated / 60000L}m")
        }
        foregroundStartTimeElapsed = now
    }
}

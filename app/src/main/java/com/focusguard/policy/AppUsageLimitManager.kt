package com.focusguard.policy

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.focusguard.dpc.DevicePolicyController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppUsageLimitManager(private val context: Context) {

    private val prefs: SharedPreferences = run {
        val appCtx = context.applicationContext
        val dpCtx = appCtx.createDeviceProtectedStorageContext()
        try {
            dpCtx.moveSharedPreferencesFrom(appCtx, PREFS_NAME)
        } catch (_: Exception) {
        }
        dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    @Volatile
    private var currentForegroundPackage: String? = null

    @Volatile
    private var foregroundStartTime: Long = 0L

    companion object {
        private const val TAG = "FocusGuard_UsageLimit"
        private const val PREFS_NAME = "focus_guard_usage_limits"
        private const val KEY_LAST_RESET_DATE = "last_reset_date"
        private const val KEY_PREFIX_USAGE = "usage_millis_"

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

    @Synchronized
    fun checkAndResetDailyUsage(): Boolean {
        val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val lastReset = prefs.getString(KEY_LAST_RESET_DATE, null)

        if (lastReset != today) {
            Log.i(TAG, "New day detected ($today vs $lastReset). Resetting all app screen time limits.")
            val editor = prefs.edit()
            val keysToClear = LinkedHashSet<String>()
            for (key in prefs.all.keys) {
                if (key != KEY_LAST_RESET_DATE && (key.startsWith(KEY_PREFIX_USAGE) || key.startsWith("usage_"))) {
                    keysToClear.add(key)
                }
            }
            for (pkg in DAILY_LIMITS_MINUTES.keys) {
                keysToClear.add(KEY_PREFIX_USAGE + pkg)
            }
            for (pkg in getActiveLimits(context).keys) {
                keysToClear.add(KEY_PREFIX_USAGE + pkg)
            }
            for (key in keysToClear) {
                editor.remove(key)
            }
            editor.putString(KEY_LAST_RESET_DATE, today)
            editor.apply()
            if (currentForegroundPackage != null && foregroundStartTime > 0L) {
                foregroundStartTime = System.currentTimeMillis()
            }
            return true
        }
        return false
    }

    @Synchronized
    fun resetTodayUsage(packageName: String) {
        prefs.edit().remove(KEY_PREFIX_USAGE + packageName).apply()
        if (currentForegroundPackage == packageName) {
            foregroundStartTime = System.currentTimeMillis()
        }
        Log.i(TAG, "Admin reset today's usage for $packageName")
    }

    @Synchronized
    fun getTodayUsageMillis(packageName: String): Long {
        checkAndResetDailyUsage()
        var stored = prefs.getLong(KEY_PREFIX_USAGE + packageName, 0L)
        if (currentForegroundPackage == packageName && foregroundStartTime > 0L) {
            val ongoing = System.currentTimeMillis() - foregroundStartTime
            if (ongoing > 0L) {
                stored += ongoing
            }
        }
        return stored
    }

    fun isPackageLimitExceeded(packageName: String): Boolean {
        if (!isMonitoredPackage(packageName, context)) return false
        val usage = getTodayUsageMillis(packageName)
        return isLimitExceeded(packageName, usage, context)
    }

    @Synchronized
    fun ensureTrackingForeground(packageName: String) {
        checkAndResetDailyUsage()
        if (isMonitoredPackage(packageName, context)) {
            if (currentForegroundPackage != packageName) {
                if (currentForegroundPackage != null) {
                    flushOngoingUsage()
                }
                currentForegroundPackage = packageName
                foregroundStartTime = System.currentTimeMillis()
            } else if (foregroundStartTime <= 0L) {
                foregroundStartTime = System.currentTimeMillis()
            }
        } else if (currentForegroundPackage != null) {
            flushOngoingUsage()
            currentForegroundPackage = null
            foregroundStartTime = 0L
        }
    }

    @Synchronized
    fun onAppForegrounded(packageName: String) {
        checkAndResetDailyUsage()
        if (currentForegroundPackage == packageName) {
            if (!isMonitoredPackage(packageName, context)) {
                flushOngoingUsage()
                currentForegroundPackage = null
                foregroundStartTime = 0L
            } else if (foregroundStartTime > 0L) {
                flushOngoingUsage()
            } else {
                foregroundStartTime = System.currentTimeMillis()
            }
            return
        }

        if (currentForegroundPackage != null) {
            flushOngoingUsage()
        }

        if (isMonitoredPackage(packageName, context)) {
            currentForegroundPackage = packageName
            foregroundStartTime = System.currentTimeMillis()
        } else {
            currentForegroundPackage = null
            foregroundStartTime = 0L
        }
    }

    @Synchronized
    fun onAppBackgrounded() {
        flushOngoingUsage()
        currentForegroundPackage = null
        foregroundStartTime = 0L
    }

    @Synchronized
    fun flushOngoingUsage() {
        val pkg = currentForegroundPackage ?: return
        if (foregroundStartTime <= 0L) return

        val now = System.currentTimeMillis()
        val duration = now - foregroundStartTime
        if (duration > 0L) {
            val previous = prefs.getLong(KEY_PREFIX_USAGE + pkg, 0L)
            val updated = previous + duration
            prefs.edit().putLong(KEY_PREFIX_USAGE + pkg, updated).apply()
            Log.d(TAG, "Flushed usage for $pkg: +${duration / 1000L}s, total: ${updated / 60000L}m")
        }
        foregroundStartTime = now
    }
}

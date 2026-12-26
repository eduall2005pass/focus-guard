package com.focusguard.policy

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.focusguard.streakreport.data.StreakRepository
import com.focusguard.streakreport.logic.HighRiskAnalysis
import com.focusguard.streakreport.logic.StreakAnalysis
import java.time.LocalDate
import java.util.Calendar

/**
 * Automatically enforces Downtime-style app suspension during the user's
 * highest-risk hours derived from Streak Report high-risk logs.
 */
object HighRiskHourGuard {

    private const val TAG = "FocusGuard_HighRisk"
    private const val PREFS_NAME = "focus_guard_high_risk_guard"
    private const val KEY_HOURS_CSV = "high_risk_hours_csv"
    private const val KEY_ENABLED = "high_risk_lock_enabled"
    private const val MAX_LOCKED_HOURS = 3
    private const val REFRESH_INTERVAL_MS = 60_000L

    @Volatile
    private var cachedEnabled: Boolean = true

    @Volatile
    private var cachedHours: Set<Int> = emptySet()

    @Volatile
    private var loadedFromPrefs: Boolean = false

    @Volatile
    private var lastRefreshMs: Long = 0L

    private fun getPrefs(context: Context): SharedPreferences {
        val appCtx = context.applicationContext
        val dpCtx = appCtx.createDeviceProtectedStorageContext()
        try {
            dpCtx.moveSharedPreferencesFrom(appCtx, PREFS_NAME)
        } catch (_: Exception) {}
        return dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun ensureLoaded(context: Context) {
        if (loadedFromPrefs) return
        synchronized(this) {
            if (loadedFromPrefs) return
            try {
                val prefs = getPrefs(context)
                cachedEnabled = prefs.getBoolean(KEY_ENABLED, true)
                val csv = prefs.getString(KEY_HOURS_CSV, "") ?: ""
                cachedHours = csv.split(",")
                    .mapNotNull { it.trim().toIntOrNull() }
                    .filter { it in 0..23 }
                    .toSet()
                loadedFromPrefs = true
            } catch (_: Exception) {}
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        cachedEnabled = enabled
        loadedFromPrefs = true
        try {
            getPrefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        } catch (_: Exception) {}
    }

    fun isEnabled(): Boolean = cachedEnabled

    fun getLockedHours(): Set<Int> = cachedHours

    /**
     * Pure helper: picks up to [MAX_LOCKED_HOURS] highest-risk hours (0..23)
     * from a computed [HighRiskAnalysis]. Requires at least one logged event
     * with `riskScore > 0` or `happened > 0` so empty histories never lock the device.
     */
    fun computeLockedHours(analysis: HighRiskAnalysis): Set<Int> {
        val peak = analysis.peakHour ?: return emptySet()
        val peakStat = analysis.hours.firstOrNull { it.hour == peak } ?: return emptySet()
        if (peakStat.riskScore <= 0 && peakStat.happened <= 0 && peakStat.total <= 0) {
            return emptySet()
        }
        val threshold = (peakStat.riskScore * 0.75).toInt()
        return analysis.hours
            .filter {
                it.hour == peak ||
                    it.happened >= 2 ||
                    (threshold > 0 && it.riskScore >= threshold)
            }
            .sortedByDescending { it.riskScore }
            .take(MAX_LOCKED_HOURS)
            .map { it.hour }
            .filter { it in 0..23 }
            .toSet()
    }

    fun isHighRiskHourActiveCached(calendar: Calendar = Calendar.getInstance()): Boolean {
        if (!cachedEnabled || cachedHours.isEmpty()) return false
        val hour = calendar.get(Calendar.HOUR_OF_DAY)
        return hour in cachedHours
    }

    fun isHighRiskHourActive(context: Context, calendar: Calendar = Calendar.getInstance()): Boolean {
        ensureLoaded(context)
        return isHighRiskHourActiveCached(calendar)
    }

    fun refreshIfStale(context: Context) {
        ensureLoaded(context)
        val now = System.currentTimeMillis()
        if (now - lastRefreshMs < REFRESH_INTERVAL_MS) return
        refreshFromStreakData(context)
    }

    fun refreshFromStreakData(context: Context) {
        lastRefreshMs = System.currentTimeMillis()
        try {
            val appCtx = context.applicationContext
            val repo = StreakRepository(appCtx)
            val data = repo.load()
            val today = LocalDate.now().toString()
            val analysis = StreakAnalysis.analyzeHighRisk(data.highrisk, data.log, data.days, today)
            val newHours = computeLockedHours(analysis)
            if (newHours != cachedHours) {
                cachedHours = newHours
                loadedFromPrefs = true
                getPrefs(appCtx).edit()
                    .putString(KEY_HOURS_CSV, newHours.sorted().joinToString(","))
                    .apply()
                Log.i(TAG, "Updated High-Risk locked hours from Streak Report: $newHours")
            }
        } catch (e: Exception) {
            Log.d(TAG, "High-Risk hour refresh skipped: ${e.message}")
        }
    }
}

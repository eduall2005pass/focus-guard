package com.focusguard.policy

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Escalating tamper penalty manager for Focus Guard Accessibility protection:
 * - 1st attempt today  -> 15 min suspension of SPIN, Telegram & Nagram
 * - 2nd attempt today  -> 1 hour suspension
 * - 3rd+ attempt today -> suspended until midnight
 *
 * Uses a 10s debounce so a single off/auto-rebind cycle counts as one strike.
 */
class TamperPenaltyManager private constructor(context: Context) {

    private val prefs: SharedPreferences = run {
        val appCtx = context.applicationContext
        val dpCtx = appCtx.createDeviceProtectedStorageContext()
        try {
            dpCtx.moveSharedPreferencesFrom(appCtx, PREFS_NAME)
        } catch (_: Exception) {}
        dpCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    @Synchronized
    fun isPenaltyActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        val until = prefs.getLong(KEY_PENALTY_UNTIL_MS, 0L)
        return nowMs < until
    }

    @Synchronized
    fun getRemainingMillis(nowMs: Long = System.currentTimeMillis()): Long {
        val until = prefs.getLong(KEY_PENALTY_UNTIL_MS, 0L)
        return (until - nowMs).coerceAtLeast(0L)
    }

    @Synchronized
    fun getAttemptsToday(): Int {
        resetIfNewDay()
        return prefs.getInt(KEY_ATTEMPTS_TODAY, 0)
    }

    /**
     * Records a tamper attempt and returns the newly applied penalty duration in ms
     * (or 0L if ignored by the 10-second debounce window).
     */
    @Synchronized
    fun recordTamperAttempt(reason: String, nowMs: Long = System.currentTimeMillis()): Long {
        resetIfNewDay(nowMs)
        val lastRecorded = prefs.getLong(KEY_LAST_RECORDED_MS, 0L)
        if (nowMs - lastRecorded < RECORD_DEBOUNCE_MS) {
            return 0L
        }

        val attempts = prefs.getInt(KEY_ATTEMPTS_TODAY, 0) + 1
        val newUntil = when (attempts) {
            1 -> nowMs + FIRST_PENALTY_MS
            2 -> nowMs + SECOND_PENALTY_MS
            else -> endOfDayMillis(nowMs)
        }
        val existingUntil = prefs.getLong(KEY_PENALTY_UNTIL_MS, 0L)
        val effectiveUntil = maxOf(existingUntil, newUntil)

        prefs.edit()
            .putInt(KEY_ATTEMPTS_TODAY, attempts)
            .putLong(KEY_LAST_RECORDED_MS, nowMs)
            .putLong(KEY_PENALTY_UNTIL_MS, effectiveUntil)
            .apply()

        val durationMs = (effectiveUntil - nowMs).coerceAtLeast(0L)
        Log.w(TAG, "Tamper strike #$attempts ($reason) — locking dependent apps for ${durationMs / 60_000L}m.")
        return durationMs
    }

    private fun resetIfNewDay(nowMs: Long = System.currentTimeMillis()) {
        val today = todayKey(nowMs)
        val savedDate = prefs.getString(KEY_ATTEMPTS_DATE, null)
        if (savedDate != today) {
            prefs.edit()
                .putString(KEY_ATTEMPTS_DATE, today)
                .putInt(KEY_ATTEMPTS_TODAY, 0)
                .apply()
        }
    }

    private fun todayKey(nowMs: Long): String {
        return SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(nowMs))
    }

    private fun endOfDayMillis(nowMs: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    companion object {
        private const val TAG = "FocusGuard_Tamper"
        private const val PREFS_NAME = "focus_guard_tamper_penalty"
        private const val KEY_ATTEMPTS_TODAY = "attempts_today"
        private const val KEY_ATTEMPTS_DATE = "attempts_date"
        private const val KEY_LAST_RECORDED_MS = "last_recorded_ms"
        private const val KEY_PENALTY_UNTIL_MS = "penalty_until_ms"

        private const val RECORD_DEBOUNCE_MS = 10_000L
        private const val FIRST_PENALTY_MS = 15L * 60_000L
        private const val SECOND_PENALTY_MS = 60L * 60_000L

        @Volatile
        private var instance: TamperPenaltyManager? = null

        fun getInstance(context: Context): TamperPenaltyManager {
            return instance ?: synchronized(this) {
                instance ?: TamperPenaltyManager(context.applicationContext).also { instance = it }
            }
        }

        fun formatRemaining(remainingMs: Long): String {
            val totalMinutes = ((remainingMs + 59_999L) / 60_000L).coerceAtLeast(1L)
            val hours = totalMinutes / 60L
            val mins = totalMinutes % 60L
            return when {
                hours > 0 && mins > 0 -> "${hours}h ${mins}m"
                hours > 0 -> "${hours}h"
                else -> "${mins}m"
            }
        }
    }
}

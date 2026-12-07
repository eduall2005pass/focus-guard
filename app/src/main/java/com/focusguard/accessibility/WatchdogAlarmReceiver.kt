package com.focusguard.accessibility

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * AlarmManager backup receiver that periodically re-verifies the Accessibility Service
 * without triggering Android 12-15 ForegroundServiceStartNotAllowedException crashes.
 */
class WatchdogAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (!action.isNullOrEmpty() && action != ACTION_WATCHDOG_TICK) {
            Log.w("FocusGuard_WatchdogRcv", "Ignoring unexpected alarm action: $action")
            return
        }

        val appCtx = context.applicationContext
        try {
            AccessibilityServiceWatcher.startGlobal(appCtx)
            AccessibilityServiceWatcher.ensureEnabledNow(appCtx)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                AccessibilityWatchdogService.start(appCtx)
            }
        } catch (t: Throwable) {
            Log.w("FocusGuard_WatchdogRcv", "Watchdog alarm tick notice: ${t.message}")
        } finally {
            AccessibilityWatchdogService.scheduleAlarm(appCtx)
        }
    }

    companion object {
        const val ACTION_WATCHDOG_TICK = "com.focusguard.action.WATCHDOG_TICK"
    }
}

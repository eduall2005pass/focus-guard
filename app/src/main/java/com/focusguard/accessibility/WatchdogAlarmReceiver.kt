package com.focusguard.accessibility

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * AlarmManager backup receiver that periodically re-verifies the Accessibility Service
 * and restarts [AccessibilityWatchdogService] if needed.
 */
class WatchdogAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val appCtx = context.applicationContext
        AccessibilityServiceWatcher.startGlobal(appCtx)
        AccessibilityServiceWatcher.ensureEnabledNow(appCtx)
        AccessibilityWatchdogService.scheduleAlarm(appCtx)
        AccessibilityWatchdogService.start(appCtx)
    }

    companion object {
        const val ACTION_WATCHDOG_TICK = "com.focusguard.action.WATCHDOG_TICK"
    }
}

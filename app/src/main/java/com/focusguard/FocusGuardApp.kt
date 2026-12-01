package com.focusguard

import android.app.Application
import android.util.Log
import com.focusguard.accessibility.AccessibilityServiceWatcher
import com.focusguard.accessibility.AccessibilityWatchdogService
import com.focusguard.installer.FastInstallSuspender
import com.focusguard.policy.DowntimeScheduler
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.study.filter.CustomBlockedFilterRepository

class FocusGuardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            PolicyConfigRepository.getInstance(this)
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "PolicyConfig init notice: ${e.message}")
        }
        try {
            CustomBlockedFilterRepository(this)
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "CustomBlockedFilterRepository init notice: ${e.message}")
        }
        Log.i("FocusGuardApp", "Focus Guard initialized.")
        try {
            AccessibilityServiceWatcher.startGlobal(this)
            AccessibilityServiceWatcher.ensureEnabledNow(this)
            AccessibilityWatchdogService.scheduleAlarm(this)
            AccessibilityWatchdogService.start(this)
            DowntimeScheduler.scheduleNextTransitions(this)
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "Watchdog/Downtime startup notice: ${e.message}")
        }
        try {
            FastInstallSuspender.getInstance(this).startWatching()
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "FastInstallSuspender startup notice: ${e.message}")
        }
    }
}

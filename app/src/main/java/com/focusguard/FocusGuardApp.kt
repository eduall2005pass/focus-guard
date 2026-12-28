package com.focusguard

import android.app.Application
import android.util.Log
import com.focusguard.accessibility.AccessibilityServiceWatcher
import com.focusguard.accessibility.AccessibilityWatchdogService
import com.focusguard.essentials.data.backup.DailyBackupScheduler
import com.focusguard.installer.FastInstallSuspender
import com.focusguard.policy.DowntimeScheduler
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.study.filter.CustomBlockedFilterRepository
import com.focusguard.study.filter.BlocklistUpdateWorker
import com.focusguard.study.filter.DomainBlocklistRepository

class FocusGuardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        try {
            DailyBackupScheduler.ensureScheduled(this)
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "DailyBackupScheduler startup notice: ${e.message}")
        }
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
        try {
            DomainBlocklistRepository.getInstance(this).ensureBuiltInSeededAsync()
            BlocklistUpdateWorker.ensureScheduled(this)
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "DomainBlocklistRepository init notice: ${e.message}")
        }
        Log.i("FocusGuardApp", "Focus Guard initialized.")
        try {
            AccessibilityServiceWatcher.startGlobal(this)
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "AccessibilityServiceWatcher.startGlobal notice: ${e.message}")
        }
        try {
            AccessibilityServiceWatcher.ensureEnabledNow(this)
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "AccessibilityServiceWatcher.ensureEnabledNow notice: ${e.message}")
        }
        try {
            AccessibilityWatchdogService.scheduleAlarm(this)
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "AccessibilityWatchdogService.scheduleAlarm notice: ${e.message}")
        }
        try {
            DowntimeScheduler.scheduleNextTransitions(this)
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "DowntimeScheduler.scheduleNextTransitions notice: ${e.message}")
        }
        try {
            FastInstallSuspender.getInstance(this).startWatching()
        } catch (e: Exception) {
            Log.w("FocusGuardApp", "FastInstallSuspender startup notice: ${e.message}")
        }
    }
}

package com.focusguard.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import com.focusguard.accessibility.AccessibilityServiceWatcher
import com.focusguard.accessibility.AccessibilityWatchdogService
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.streakreport.dangerzone.DangerZoneVibrateService
import com.focusguard.essentials.data.backup.DailyBackupScheduler
import com.focusguard.policy.DowntimeManager
import com.focusguard.policy.DowntimeScheduler
import com.focusguard.policy.PolicyConfigRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class BootReceiver : BroadcastReceiver() {

    private fun isUserUnlocked(context: Context): Boolean {
        return try {
            val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
            userManager?.isUserUnlocked ?: false
        } catch (_: Exception) {
            false
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val appCtx = context.applicationContext
        try {
            DailyBackupScheduler.ensureScheduled(appCtx)
        } catch (e: Exception) {
            Log.w(TAG, "Daily backup scheduling notice: ${e.message}")
        }

        if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            Log.i(TAG, "Received LOCKED_BOOT_COMPLETED (Direct Boot). Offloading accessibility & policy enforcement.")
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val completed = withTimeoutOrNull(8000L) {
                        PolicyConfigRepository.getInstance(appCtx)
                        AccessibilityServiceWatcher.startGlobal(appCtx)
                        AccessibilityServiceWatcher.ensureEnabledNow(appCtx)
                        AccessibilityWatchdogService.scheduleAlarm(appCtx)
                        AccessibilityWatchdogService.start(appCtx)
                        DowntimeScheduler.scheduleNextTransitions(appCtx)
                        val controller = DevicePolicyController(appCtx)
                        if (controller.isDeviceOwner()) {
                            if (controller.checkAndRemediateSafeMode()) {
                                Log.w(TAG, "Safe Mode intercepted during Direct Boot! Device reboot triggered back to normal mode.")
                                return@withTimeoutOrNull
                            }
                            if (DowntimeManager.isDowntimeActive()) {
                                controller.enforceNightlyDowntimePolicy(emptySet())
                            } else {
                                controller.enforceAllPolicies(emptySet())
                            }
                        }
                    }
                    if (completed == null) {
                        Log.w(TAG, "Direct Boot enforcement exceeded time limit; released receiver.")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error during LOCKED_BOOT_COMPLETED enforcement", e)
                } finally {
                    try {
                        pendingResult.finish()
                    } catch (_: Exception) {
                    }
                }
            }
            return
        }

        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_USER_UNLOCKED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_USER_UNLOCKED) {
                val now = SystemClock.elapsedRealtime()
                val shouldSkip = synchronized(BootReceiver::class.java) {
                    val elapsed = now - lastBootEnforcementElapsedMs
                    if (lastBootEnforcementElapsedMs != 0L && elapsed in 0 until BOOT_DEDUP_WINDOW_MS) {
                        true
                    } else {
                        lastBootEnforcementElapsedMs = now
                        false
                    }
                }
                if (shouldSkip) {
                    Log.d(TAG, "Skipping duplicate $action within ${BOOT_DEDUP_WINDOW_MS}ms window.")
                    return
                }
            }

            Log.i(TAG, "Received boot/unlock/replacement broadcast: $action. Re-asserting policies.")
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val completed = withTimeoutOrNull(8000L) {
                        PolicyConfigRepository.getInstance(appCtx)
                        AccessibilityServiceWatcher.startGlobal(appCtx)
                        AccessibilityServiceWatcher.ensureEnabledNow(appCtx)
                        AccessibilityWatchdogService.scheduleAlarm(appCtx)
                        AccessibilityWatchdogService.start(appCtx)
                        DowntimeScheduler.scheduleNextTransitions(appCtx)

                        val controller = DevicePolicyController(appCtx)
                        if (!controller.isDeviceOwner()) {
                            Log.d(TAG, "Not device owner. Skipping boot enforcement.")
                            return@withTimeoutOrNull
                        }

                        if (controller.checkAndRemediateSafeMode()) {
                            Log.w(TAG, "Safe Mode intercepted! Device reboot triggered back to normal mode.")
                            return@withTimeoutOrNull
                        }

                        if (isUserUnlocked(appCtx)) {
                            try {
                                DangerZoneVibrateService.syncWithState(appCtx)
                            } catch (e: Exception) {
                                Log.w(TAG, "DangerZone sync skipped on boot: ${e.message}")
                            }
                        }

                        val customAllowed = if (isUserUnlocked(appCtx)) {
                            AllowlistRepository(appCtx).customAllowedPackagesFlow.first()
                        } else {
                            Log.d(TAG, "User not yet unlocked; deferring CE AllowlistRepository collection.")
                            emptySet()
                        }
                        controller.enforceAllPolicies(customAllowed)
                        Log.i(TAG, "Boot policy enforcement completed successfully.")
                    }
                    if (completed == null) {
                        Log.w(TAG, "Boot policy enforcement exceeded time limit; released receiver.")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error enforcing policies on boot", e)
                } finally {
                    try {
                        pendingResult.finish()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    companion object {
        private const val TAG = "FocusGuard_BootReceiver"
        private const val BOOT_DEDUP_WINDOW_MS = 5_000L

        @Volatile
        private var lastBootEnforcementElapsedMs: Long = 0L
    }
}

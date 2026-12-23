package com.focusguard.policy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.essentials.data.backup.DailyBackupScheduler
import com.focusguard.ui.SleepTimeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DowntimeAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val isTimeChange = action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED
        val isDowntimeAlarm = action == DowntimeScheduler.ACTION_DOWNTIME_START ||
            action == DowntimeScheduler.ACTION_DOWNTIME_END
        val isPlayStoreAlarm = action == DowntimeScheduler.ACTION_PLAYSTORE_START ||
            action == DowntimeScheduler.ACTION_PLAYSTORE_END
        if (!isTimeChange && !isDowntimeAlarm && !isPlayStoreAlarm) {
            return
        }

        val appCtx = context.applicationContext
        if (isTimeChange) {
            try {
                DailyBackupScheduler.rescheduleForTimeOrZoneChange(appCtx)
            } catch (e: Exception) {
                Log.w(TAG, "Daily backup rescheduling notice: ${e.message}")
            }
        }
        Log.i(TAG, "DowntimeAlarmReceiver triggered: $action")
        DowntimeManager.ensureConfigLoaded(appCtx)
        DowntimeScheduler.scheduleNextTransitions(appCtx)

        val controller = DevicePolicyController(appCtx)
        if (!controller.isDeviceOwner()) {
            Log.w(TAG, "Not Device Owner; skipping scheduled downtime suspension.")
            return
        }

        val powerManager = appCtx.getSystemService(PowerManager::class.java)
        val wakeLock = try {
            powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                WAKELOCK_TAG
            )?.apply {
                setReferenceCounted(false)
                acquire(WAKELOCK_TIMEOUT_MS)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not acquire downtime wake lock: ${e.message}")
            null
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val customAllowed = try {
                    AllowlistRepository(appCtx).customAllowedPackagesFlow.first()
                } catch (_: Exception) {
                    emptySet()
                }
                if (isDowntimeAlarm || isTimeChange) {
                    controller.enforceNightlyDowntimePolicy(customAllowed)
                }
                if (isPlayStoreAlarm || isTimeChange || isDowntimeAlarm) {
                    controller.enforcePlayStoreSchedulePolicy()
                }
                val isInteractive = powerManager != null && powerManager.isInteractive
                val shouldShowSleepScreen = action == DowntimeScheduler.ACTION_DOWNTIME_START || isTimeChange
                if (shouldShowSleepScreen &&
                    DowntimeManager.isDowntimeActive(appCtx) &&
                    isInteractive
                ) {
                    SleepTimeActivity.launch(appCtx, null)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error during scheduled downtime transition: ${e.message}", e)
            } finally {
                try {
                    if (wakeLock?.isHeld == true) {
                        wakeLock.release()
                    }
                } catch (_: Exception) {
                }
                try {
                    pendingResult.finish()
                } catch (_: Exception) {
                }
            }
        }
    }

    companion object {
        private const val TAG = "FocusGuard_DowntimeRcv"
        private const val WAKELOCK_TAG = "FocusGuard:DowntimeAlarm"
        private const val WAKELOCK_TIMEOUT_MS = 15_000L
    }
}

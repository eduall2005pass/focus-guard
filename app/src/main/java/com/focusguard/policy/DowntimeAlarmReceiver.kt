package com.focusguard.policy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.ui.SleepTimeActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DowntimeAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appCtx = context.applicationContext
        Log.i(TAG, "DowntimeAlarmReceiver triggered: $action")
        DowntimeScheduler.scheduleNextTransitions(appCtx)

        val controller = DevicePolicyController(appCtx)
        if (!controller.isDeviceOwner()) {
            Log.w(TAG, "Not Device Owner; skipping scheduled downtime suspension.")
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val customAllowed = try {
                    AllowlistRepository(appCtx).customAllowedPackagesFlow.first()
                } catch (_: Exception) {
                    emptySet()
                }
                controller.enforceNightlyDowntimePolicy(customAllowed)
                val powerManager = appCtx.getSystemService(PowerManager::class.java)
                val isInteractive = powerManager != null && powerManager.isInteractive
                if (action == DowntimeScheduler.ACTION_DOWNTIME_START &&
                    DowntimeManager.isDowntimeActive() &&
                    isInteractive
                ) {
                    SleepTimeActivity.launch(appCtx, null)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error during scheduled downtime transition: ${e.message}", e)
            } finally {
                try {
                    pendingResult.finish()
                } catch (_: Exception) {
                }
            }
        }
    }

    companion object {
        private const val TAG = "FocusGuard_DowntimeRcv"
    }
}

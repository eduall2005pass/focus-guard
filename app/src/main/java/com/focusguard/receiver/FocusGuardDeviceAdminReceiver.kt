package com.focusguard.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.focusguard.accessibility.AccessibilityServiceWatcher
import com.focusguard.accessibility.AccessibilityWatchdogService
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.policy.DowntimeScheduler
import com.focusguard.policy.PolicyConfigRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class FocusGuardDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        Log.i(TAG, "Device Owner provisioning complete. Triggering initial policy enforcement.")
        val appCtx = context.applicationContext
        Toast.makeText(appCtx, "Focus Guard: Device Owner Provisioned", Toast.LENGTH_LONG).show()

        val controller = DevicePolicyController(appCtx)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val result = withTimeoutOrNull(8000L) {
                    initializeServices(appCtx)
                    if (!controller.isDeviceOwner()) {
                        Log.d(TAG, "Not device owner in onProfileProvisioningComplete; skipping enforcement.")
                        return@withTimeoutOrNull
                    }
                    val customAllowed = if (controller.isUserUnlocked()) {
                        AllowlistRepository(appCtx).customAllowedPackagesFlow.first()
                    } else {
                        emptySet()
                    }
                    controller.enforceAllPolicies(customAllowed)
                }
                if (result == null) {
                    Log.w(TAG, "Initial provisioning enforcement exceeded time limit; releasing receiver.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed initial enforcement after provisioning", e)
            } finally {
                try {
                    pendingResult.finish()
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Focus Guard Device Admin enabled.")
        val appCtx = context.applicationContext
        initializeServices(appCtx)
        val controller = DevicePolicyController(appCtx)
        if (controller.isDeviceOwner()) {
            controller.checkAndRemediateSafeMode()
        }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.w(TAG, "Focus Guard Device Admin disabled.")
        try {
            val appCtx = context.applicationContext
            appCtx.stopService(Intent(appCtx, AccessibilityWatchdogService::class.java))
        } catch (e: Exception) {
            Log.w(TAG, "Failed to stop AccessibilityWatchdogService on disable: ${e.message}")
        }
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Disabling Focus Guard will compromise device distraction protections."
    }

    private fun initializeServices(appCtx: Context) {
        try {
            PolicyConfigRepository.getInstance(appCtx)
        } catch (e: Exception) {
            Log.w(TAG, "PolicyConfigRepository init notice: ${e.message}")
        }
        try {
            AccessibilityServiceWatcher.startGlobal(appCtx)
        } catch (e: Exception) {
            Log.w(TAG, "AccessibilityServiceWatcher.startGlobal notice: ${e.message}")
        }
        try {
            AccessibilityWatchdogService.scheduleAlarm(appCtx)
        } catch (e: Exception) {
            Log.w(TAG, "AccessibilityWatchdogService.scheduleAlarm notice: ${e.message}")
        }
        try {
            DowntimeScheduler.scheduleNextTransitions(appCtx)
        } catch (e: Exception) {
            Log.w(TAG, "DowntimeScheduler.scheduleNextTransitions notice: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "FocusGuard_DAReceiver"
    }
}

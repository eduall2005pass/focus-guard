package com.focusguard.receiver

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.dpc.DevicePolicyController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class FocusGuardDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        Log.i(TAG, "Device Owner provisioning complete. Triggering initial policy enforcement.")
        Toast.makeText(context, "Focus Guard: Device Owner Provisioned", Toast.LENGTH_LONG).show()

        val appCtx = context.applicationContext
        val controller = DevicePolicyController(appCtx)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val result = withTimeoutOrNull(8000L) {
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
        val controller = DevicePolicyController(context)
        controller.checkAndRemediateSafeMode()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.w(TAG, "Focus Guard Device Admin disabled.")
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        return "Disabling Focus Guard will compromise device distraction protections."
    }

    companion object {
        private const val TAG = "FocusGuard_DAReceiver"
    }
}

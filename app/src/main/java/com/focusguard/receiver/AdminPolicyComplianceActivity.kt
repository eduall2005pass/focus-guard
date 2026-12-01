package com.focusguard.receiver

import android.app.Activity
import android.os.Bundle
import android.util.Log
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.policy.DowntimeScheduler
import com.focusguard.policy.PolicyConfigRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class AdminPolicyComplianceActivity : Activity() {

    private val complianceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Log.i("FocusGuard_QRProv", "AdminPolicyComplianceActivity invoked — awaiting initial policy enforcement")
        complianceScope.launch {
            try {
                val completed = withTimeoutOrNull(POLICY_SETUP_TIMEOUT_MS) {
                    withContext(Dispatchers.IO) {
                        val appCtx = applicationContext
                        PolicyConfigRepository.getInstance(appCtx)
                        DowntimeScheduler.scheduleNextTransitions(appCtx)
                        val controller = DevicePolicyController(appCtx)
                        if (controller.isDeviceOwner()) {
                            controller.enforceAllPolicies(emptySet())
                        }
                    }
                    true
                }
                if (completed == null) {
                    Log.w("FocusGuard_QRProv", "Initial policy enforcement timed out after ${POLICY_SETUP_TIMEOUT_MS}ms; continuing setup.")
                }
            } catch (e: Exception) {
                Log.w("FocusGuard_QRProv", "Compliance init notice: ${e.message}")
            } finally {
                if (!isFinishing && !isDestroyed) {
                    setResult(RESULT_OK)
                    finish()
                }
            }
        }
    }

    override fun onDestroy() {
        complianceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val POLICY_SETUP_TIMEOUT_MS = 15000L
    }
}

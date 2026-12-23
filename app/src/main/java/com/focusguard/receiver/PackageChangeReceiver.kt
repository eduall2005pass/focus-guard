package com.focusguard.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.util.Log
import android.widget.Toast
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.dpc.DevicePolicyController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class PackageChangeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return

        when (action) {
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_REPLACED,
            Intent.ACTION_PACKAGE_CHANGED -> {
                val packageName = intent.data?.schemeSpecificPart ?: return
                // Do not skip EXTRA_REPLACING=true: preinstalled stub updates (e.g. from Play Store)
                // must still be suspended immediately without waiting for another broadcast.
                if (packageName == context.packageName) return

                Log.i(TAG, "Package change detected: $action for $packageName")
                val showToast = action == Intent.ACTION_PACKAGE_ADDED || action == Intent.ACTION_PACKAGE_REPLACED
                handlePackagesForEnforcement(context, listOf(packageName), showToastOnSuspend = showToast)
            }

            ACTION_PACKAGES_UNSUSPENDED,
            Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE -> {
                val packages = intent.getStringArrayExtra(Intent.EXTRA_CHANGED_PACKAGE_LIST)
                    ?.filter { it.isNotBlank() && it != context.packageName }
                    .orEmpty()
                if (packages.isEmpty()) return

                Log.i(TAG, "Batch package event detected: $action for ${packages.size} package(s)")
                handlePackagesForEnforcement(context, packages, showToastOnSuspend = false)
            }

            Intent.ACTION_PACKAGE_REMOVED,
            Intent.ACTION_PACKAGE_FULLY_REMOVED -> {
                val packageName = intent.data?.schemeSpecificPart ?: return
                val isReplacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
                if (!isReplacing) {
                    Log.i(TAG, "Package uninstall detected: $packageName. Preserving record in Approved Registry for future reinstall.")
                    val controller = DevicePolicyController(context)
                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.Default).launch {
                        try {
                            controller.onPackageUninstalled(packageName)
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to handle uninstall event for $packageName", e)
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }
            }
        }
    }

    private fun handlePackagesForEnforcement(
        context: Context,
        packages: List<String>,
        showToastOnSuspend: Boolean
    ) {
        val controller = DevicePolicyController(context)
        if (!controller.isDeviceOwner()) return

        // 1. FAST SYNCHRONOUS SUSPENSION (< 2ms per package)
        // Immediately suspend unauthorized packages before any background coroutine or DataStore read
        for (packageName in packages) {
            val suspended = controller.suspendImmediatelyIfUnauthorized(packageName)
            if (suspended && showToastOnSuspend) {
                Handler(Looper.getMainLooper()).post {
                    val appLabel = try {
                        val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
                        context.packageManager.getApplicationLabel(appInfo).toString()
                    } catch (_: Exception) {
                        packageName
                    }
                    try {
                        Toast.makeText(
                            context,
                            "Focus Guard: '$appLabel' is not allowed and has been suspended. You can uninstall it anytime.",
                            Toast.LENGTH_LONG
                        ).show()
                    } catch (_: Exception) {
                    }
                }
            }
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(Dispatchers.Default).launch {
            try {
                val customAllowed = if (isUserUnlocked(appContext)) {
                    try {
                        AllowlistRepository(appContext).customAllowedPackagesFlow.first()
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not read AllowlistRepository DataStore: ${e.message}")
                        emptySet()
                    }
                } else {
                    Log.d(TAG, "Direct Boot active (user locked); skipping CE AllowlistRepository read.")
                    emptySet()
                }

                for (packageName in packages) {
                    try {
                        controller.evaluatePackage(packageName, customAllowed)
                        if (!controller.isPackageAllowed(packageName)) {
                            for (retryDelayMs in longArrayOf(150L, 500L, 1200L)) {
                                delay(retryDelayMs)
                                if (controller.suspendImmediatelyIfUnauthorized(packageName)) break
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to evaluate package $packageName", e)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun isUserUnlocked(context: Context): Boolean {
        return try {
            val um = context.getSystemService(UserManager::class.java)
            um?.isUserUnlocked ?: true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val TAG = "FocusGuard_PkgReceiver"
        private const val ACTION_PACKAGES_UNSUSPENDED = "android.intent.action.PACKAGES_UNSUSPENDED"
    }
}

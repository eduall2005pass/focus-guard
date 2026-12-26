package com.focusguard.installer

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.policy.DowntimeManager
import com.focusguard.receiver.FocusGuardDeviceAdminReceiver
import com.focusguard.study.filter.StudyCoolingOffManager
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * FastInstallSuspender listens directly to Android's PackageInstaller framework callbacks.
 * The instant an APK installation session commits and finishes in the OS, this callback fires,
 * suspending unauthorized applications in 0ms before Play Store or external launchers
 * can present an active "Open" button to the user.
 */
class FastInstallSuspender private constructor(private val context: Context) {

    private val appContext: Context = context.applicationContext
    private val packageInstaller: PackageInstaller = appContext.packageManager.packageInstaller
    private val controller = DevicePolicyController(appContext)
    private val sessionPackageMap = ConcurrentHashMap<Int, String>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val backgroundExecutor = Executors.newSingleThreadExecutor()
    private var isRegistered = false

    private val sessionCallback = object : PackageInstaller.SessionCallback() {
        override fun onCreated(sessionId: Int) {
            recordSession(sessionId)
        }

        override fun onBadgingChanged(sessionId: Int) {}

        override fun onActiveChanged(sessionId: Int, active: Boolean) {
            if (active) recordSession(sessionId)
        }

        override fun onProgressChanged(sessionId: Int, progress: Float) {
            recordSession(sessionId)
        }

        override fun onFinished(sessionId: Int, success: Boolean) {
            val packageName = sessionPackageMap.remove(sessionId)
                ?: try {
                    packageInstaller.getSessionInfo(sessionId)?.appPackageName
                } catch (_: Exception) { null }

            Log.i(TAG, "PackageInstaller session finished: sessionId=$sessionId, pkg=$packageName, success=$success")
            if (!success) return

            if (!packageName.isNullOrBlank()) {
                val suspendedUnauthorized = controller.suspendImmediatelyIfUnauthorized(packageName)
                if (!suspendedUnauthorized) {
                    suspendIfRestrictedByActivePolicy(packageName)
                }

                mainHandler.postDelayed({
                    if (!controller.suspendImmediatelyIfUnauthorized(packageName)) {
                        suspendIfRestrictedByActivePolicy(packageName)
                    }
                }, 150L)
                mainHandler.postDelayed({
                    if (!controller.suspendImmediatelyIfUnauthorized(packageName)) {
                        suspendIfRestrictedByActivePolicy(packageName)
                    }
                }, 500L)

                if (suspendedUnauthorized) {
                    mainHandler.post {
                        val appLabel = try {
                            val appInfo = appContext.packageManager.getApplicationInfo(packageName, 0)
                            appContext.packageManager.getApplicationLabel(appInfo).toString()
                        } catch (_: Exception) { packageName }
                        try {
                            Toast.makeText(
                                appContext,
                                "Focus Guard: '$appLabel' is not allowed and has been suspended. You can uninstall it anytime.",
                                Toast.LENGTH_LONG
                            ).show()
                        } catch (_: Exception) {}
                    }
                }
            } else {
                // ADB, sideload, or split-APK sessions may finish without appPackageName set before commit.
                // Run a fast background fallback scan so newly installed unapproved apps or updated restricted apps aren't missed.
                Log.i(TAG, "Session $sessionId finished with null packageName; scheduling fallback scan.")
                backgroundExecutor.execute { runFallbackInstallScan() }
                mainHandler.postDelayed({
                    backgroundExecutor.execute { runFallbackInstallScan() }
                }, 350L)
            }
        }

        private fun recordSession(sessionId: Int) {
            if (sessionPackageMap.containsKey(sessionId)) return
            try {
                val info = packageInstaller.getSessionInfo(sessionId)
                val pkg = info?.appPackageName
                if (!pkg.isNullOrBlank()) {
                    sessionPackageMap[sessionId] = pkg
                    Log.d(TAG, "Tracked install session: $sessionId -> $pkg")
                }
            } catch (e: Exception) {
                Log.d(TAG, "Error inspecting session $sessionId: ${e.message}")
            }
        }
    }

    private fun suspendIfRestrictedByActivePolicy(packageName: String): Boolean {
        if (!controller.isDeviceOwner() || packageName.isBlank()) return false
        if (packageName == appContext.packageName ||
            DevicePolicyController.CRITICAL_SYSTEM_PACKAGES.contains(packageName) ||
            controller.isCriticalOrProtectedPackage(packageName)
        ) {
            return false
        }

        val downtimeBlocked = try {
            DowntimeManager.isDowntimeActive(appContext) && !DowntimeManager.isPackageAllowedDuringDowntime(appContext, packageName)
        } catch (_: Exception) {
            false
        }

        val coolingOffBlocked = try {
            StudyCoolingOffManager.getInstance(appContext).isCoolingOffActive() &&
                !DevicePolicyController.EMERGENCY_ALLOWED_PACKAGES.contains(packageName)
        } catch (_: Exception) {
            false
        }

        if (!downtimeBlocked && !coolingOffBlocked) return false

        return try {
            val dpm = appContext.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            val adminComponent = ComponentName(appContext, FocusGuardDeviceAdminReceiver::class.java)
            dpm.setPackagesSuspended(adminComponent, arrayOf(packageName), true)
            Log.i(
                TAG,
                "FAST SUSPEND (active policy): Suspended $packageName (downtime=$downtimeBlocked, coolingOff=$coolingOffBlocked)."
            )
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to suspend $packageName during downtime/cooling-off: ${e.message}")
            false
        }
    }

    private fun runFallbackInstallScan() {
        try {
            if (!controller.isDeviceOwner()) return
            val installed = appContext.packageManager.getInstalledPackages(0)
            var suspendedCount = 0
            for (pkgInfo in installed) {
                val pkgName = pkgInfo.packageName ?: continue
                if (controller.suspendImmediatelyIfUnauthorized(pkgName) ||
                    suspendIfRestrictedByActivePolicy(pkgName)
                ) {
                    suspendedCount++
                }
            }
            Log.i(TAG, "Fallback install scan completed: scanned=${installed.size}, enforced=$suspendedCount")
        } catch (e: Exception) {
            Log.e(TAG, "Fallback install scan failed", e)
        }
    }

    @Synchronized
    fun startWatching() {
        if (isRegistered) return
        try {
            // Track existing sessions currently in progress
            try {
                for (info in packageInstaller.allSessions) {
                    val pkg = info.appPackageName
                    if (!pkg.isNullOrBlank()) {
                        sessionPackageMap[info.sessionId] = pkg
                    }
                }
            } catch (_: Exception) {}

            packageInstaller.registerSessionCallback(sessionCallback, mainHandler)
            isRegistered = true
            Log.i(TAG, "FastInstallSuspender registered successfully.")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register PackageInstaller session callback", e)
        }
    }

    companion object {
        private const val TAG = "FocusGuard_FastInstall"

        @Volatile
        private var instance: FastInstallSuspender? = null

        fun getInstance(context: Context): FastInstallSuspender {
            return instance ?: synchronized(this) {
                instance ?: FastInstallSuspender(context.applicationContext).also { instance = it }
            }
        }
    }
}

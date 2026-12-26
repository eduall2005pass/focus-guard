package com.focusguard.accessibility

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.UserManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.focusguard.R
import com.focusguard.data.repository.AllowlistRepository
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.installer.FastInstallSuspender
import com.focusguard.policy.DowntimeManager
import com.focusguard.policy.HighRiskHourGuard
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.study.filter.StudyCoolingOffManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Foreground watchdog service that keeps Focus Guard's Accessibility Service alive,
 * listens dynamically for PACKAGE_ADDED/PACKAGE_REPLACED events for instant DPC suspension,
 * and periodically sweeps installed packages for unauthorized or restricted apps.
 */
class AccessibilityWatchdogService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isSweepRunning = AtomicBoolean(false)
    private val isDowntimeSyncRunning = AtomicBoolean(false)
    private val isEnsureEnabledRunning = AtomicBoolean(false)
    @Volatile
    private var lastDowntimeActive: Boolean? = null
    private var tickCount = 0
    private var dynamicPackageReceiver: BroadcastReceiver? = null

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            try {
                if (isEnsureEnabledRunning.compareAndSet(false, true)) {
                    serviceScope.launch {
                        try {
                            AccessibilityServiceWatcher.ensureEnabledNow(applicationContext)
                            PolicyConfigRepository.getInstance(applicationContext).getConfig()
                            val watchdogDpc = DevicePolicyController(applicationContext)
                            watchdogDpc.ensureSpinBrowserUninstallBlocked()
                            watchdogDpc.ensureAccessibilityServicePermitted()
                            val a11yActive = AccessibilityServiceWatcher.isAccessibilityServiceActive(applicationContext)
                            watchdogDpc.syncAccessibilityDependentApps(a11yActive)
                            HighRiskHourGuard.refreshIfStale(applicationContext)
                            val isDowntimeNow = DowntimeManager.isDowntimeActive(applicationContext)
                            if (lastDowntimeActive != isDowntimeNow && isDowntimeSyncRunning.compareAndSet(false, true)) {
                                val prev = lastDowntimeActive
                                try {
                                    val controller = DevicePolicyController(applicationContext)
                                    if (controller.isDeviceOwner()) {
                                        val customAllowed = if (isUserUnlocked()) {
                                            AllowlistRepository(applicationContext)
                                                .customAllowedPackagesFlow
                                                .first()
                                        } else {
                                            emptySet()
                                        }
                                        controller.enforceNightlyDowntimePolicy(customAllowed)
                                        lastDowntimeActive = isDowntimeNow
                                        Log.i(TAG, "Watchdog enforced downtime transition ($prev -> $isDowntimeNow).")
                                    } else {
                                        lastDowntimeActive = isDowntimeNow
                                    }
                                } catch (e: Exception) {
                                    Log.w(TAG, "Watchdog downtime sync error: ${e.message}")
                                } finally {
                                    isDowntimeSyncRunning.set(false)
                                }
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Watchdog background tick error: ${e.message}")
                        } finally {
                            isEnsureEnabledRunning.set(false)
                        }
                    }
                }
                tickCount++
                if (tickCount % 3 == 0 && isSweepRunning.compareAndSet(false, true)) {
                    serviceScope.launch {
                        try {
                            sweepUnauthorizedApps()
                        } finally {
                            isSweepRunning.set(false)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Watchdog heartbeat error: ${e.message}")
            }
            handler.postDelayed(this, HEARTBEAT_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        if (!startForegroundSafely()) return
        isRunning = true

        AccessibilityServiceWatcher.startGlobal(applicationContext)
        AccessibilityServiceWatcher.ensureEnabledNow(applicationContext)
        try {
            FastInstallSuspender.getInstance(applicationContext).startWatching()
        } catch (e: Exception) {
            Log.w(TAG, "FastInstallSuspender start notice: ${e.message}")
        }
        registerDynamicPackageReceiver()
        scheduleAlarm(applicationContext)
        handler.removeCallbacks(heartbeatRunnable)
        handler.postDelayed(heartbeatRunnable, HEARTBEAT_INTERVAL_MS)
        Log.i(TAG, "AccessibilityWatchdogService started with 0ms DPC install guard.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!startForegroundSafely()) {
            return START_NOT_STICKY
        }
        AccessibilityServiceWatcher.startGlobal(applicationContext)
        AccessibilityServiceWatcher.ensureEnabledNow(applicationContext)
        try {
            FastInstallSuspender.getInstance(applicationContext).startWatching()
        } catch (_: Exception) {}
        registerDynamicPackageReceiver()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        scheduleAlarm(applicationContext)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        serviceScope.cancel()
        try {
            dynamicPackageReceiver?.let { unregisterReceiver(it) }
        } catch (_: Exception) {}
        dynamicPackageReceiver = null

        AccessibilityServiceWatcher.ensureEnabledNow(applicationContext)
        scheduleAlarm(applicationContext)
        super.onDestroy()
        Log.w(TAG, "AccessibilityWatchdogService destroyed; alarm backup remains active.")
    }

    private fun registerDynamicPackageReceiver() {
        if (dynamicPackageReceiver != null) return
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent?) {
                    val pkg = intent?.data?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: return
                    if (pkg == applicationContext.packageName) return
                    val controller = DevicePolicyController(applicationContext)
                    if (!controller.isDeviceOwner()) return
                    // 0ms synchronous fast-suspend before launching retry coroutine (including stub updates)
                    val suspendedNow = controller.suspendImmediatelyIfUnauthorized(pkg)
                    if (!suspendedNow && !controller.isPackageAllowed(pkg)) {
                        serviceScope.launch {
                            try {
                                for (retryDelayMs in longArrayOf(150L, 450L, 1000L)) {
                                    delay(retryDelayMs)
                                    if (controller.suspendImmediatelyIfUnauthorized(pkg)) break
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Dynamic package suspension error for $pkg: ${e.message}")
                            }
                        }
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addDataScheme("package")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
            dynamicPackageReceiver = receiver
            Log.i(TAG, "Dynamic PACKAGE_ADDED DPC receiver registered inside Foreground Service.")
        } catch (e: Exception) {
            Log.w(TAG, "Could not register dynamic package receiver: ${e.message}")
        }
    }

    private fun isUserUnlocked(): Boolean {
        return try {
            val um = getSystemService(UserManager::class.java)
            um == null || um.isUserUnlocked
        } catch (_: Exception) {
            false
        }
    }

    private fun sweepUnauthorizedApps() {
        try {
            StudyCoolingOffManager.getInstance(applicationContext).isCoolingOffActive()
        } catch (_: Exception) {}

        try {
            val controller = DevicePolicyController(applicationContext)
            if (!controller.isDeviceOwner()) return

            val policyConfig = PolicyConfigRepository.getInstance(applicationContext).getConfig()
            val pm = applicationContext.packageManager
            val allowlistRepo = if (isUserUnlocked()) AllowlistRepository(applicationContext) else null
            val installedApps = pm.getInstalledApplications(0)

            for (appInfo in installedApps) {
                val pkgName = appInfo.packageName
                val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                val isBlockedOverride = policyConfig.blockedOverrides.contains(pkgName)
                val isAllowedOverride = policyConfig.allowedOverrides.contains(pkgName)
                val isExplicitlyRestrictedSystem = isSystem && (
                    isBlockedOverride || (
                        !isAllowedOverride && (
                            DevicePolicyController.RESTRICTED_SYSTEM_PACKAGES.contains(pkgName) ||
                                (allowlistRepo?.isExplicitlyBlocked(pkgName) == true)
                        )
                    )
                )

                if ((!isSystem && !controller.isPackageAllowed(pkgName)) || isExplicitlyRestrictedSystem) {
                    controller.suspendImmediatelyIfUnauthorized(pkgName)
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Unauthorized sweep notice: ${e.message}")
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafely(): Boolean {
        return try {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Focus Guard Protection",
                    NotificationManager.IMPORTANCE_MIN
                ).apply {
                    description = "Keeps Focus Guard accessibility protection active."
                    setShowBadge(false)
                    enableLights(false)
                    enableVibration(false)
                }
                nm.createNotificationChannel(channel)
            }

            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Focus Guard Active")
                .setContentText("Accessibility & device safety protection is running.")
                .setSmallIcon(R.mipmap.ic_launcher)
                .setOngoing(true)
                .setSilent(true)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not elevate watchdog to foreground: ${e.message}")
            scheduleAlarm(applicationContext)
            stopSelf()
            false
        }
    }

    companion object {
        private const val TAG = "FocusGuard_Watchdog"
        private const val CHANNEL_ID = "focus_guard_watchdog"
        private const val NOTIFICATION_ID = 4109
        private const val HEARTBEAT_INTERVAL_MS = 5000L
        @Volatile
        private var isRunning = false
        private const val ALARM_INTERVAL_MS = 60_000L
        private const val ALARM_REQUEST_CODE = 4110

        fun start(context: Context) {
            val appCtx = context.applicationContext
            AccessibilityServiceWatcher.startGlobal(appCtx)
            AccessibilityServiceWatcher.ensureEnabledNow(appCtx)
            if (isRunning) return
            try {
                val intent = Intent(appCtx, AccessibilityWatchdogService::class.java)
                appCtx.startForegroundService(intent)
            } catch (t: Throwable) {
                Log.w(TAG, "Foreground watchdog start deferred: ${t.message}")
            }
        }

        fun scheduleAlarm(context: Context) {
            try {
                val appCtx = context.applicationContext
                val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val intent = Intent(appCtx, WatchdogAlarmReceiver::class.java).apply {
                    action = WatchdogAlarmReceiver.ACTION_WATCHDOG_TICK
                }
                val pi = PendingIntent.getBroadcast(
                    appCtx,
                    ALARM_REQUEST_CODE,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val triggerAt = SystemClock.elapsedRealtime() + ALARM_INTERVAL_MS
                val canUseExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    alarmManager.canScheduleExactAlarms()
                if (canUseExact) {
                    try {
                        alarmManager.setExactAndAllowWhileIdle(
                            AlarmManager.ELAPSED_REALTIME_WAKEUP,
                            triggerAt,
                            pi
                        )
                    } catch (se: SecurityException) {
                        Log.w(TAG, "Exact alarm denied, falling back to inexact: ${se.message}")
                        alarmManager.setAndAllowWhileIdle(
                            AlarmManager.ELAPSED_REALTIME_WAKEUP,
                            triggerAt,
                            pi
                        )
                    }
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        triggerAt,
                        pi
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not schedule watchdog alarm: ${e.message}")
            }
        }
    }
}

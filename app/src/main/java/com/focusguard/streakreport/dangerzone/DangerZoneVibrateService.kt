package com.focusguard.streakreport.dangerzone

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.focusguard.R
import com.focusguard.streakreport.data.StreakRepository

/**
 * Danger Zone Guard (v4):
 * - Exact one-shot stop timer (no polling loop) when Stop Mode / 10-min urge reset expires.
 * - Stops GPS & resets zone confirmation immediately on ACTION_SCREEN_OFF (zero idle drain,
 *   no stale in-zone buzzing if user moved away while locked).
 * - Drops buzzing if no valid GPS fix arrives within STALE_FIX_STOP_MS.
 * - Re-issues vibration safely on evaluate if another notification interrupted it.
 * - Uses AudioManager.mode for call/VoIP detection (no READ_PHONE_STATE needed).
 */
class DangerZoneVibrateService : Service(), LocationListener {

    private var locationManager: LocationManager? = null
    private var vibrator: Vibrator? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isForeground = false
    private var isVibrating = false
    private var isListeningLocation = false
    private var confirmedInZone = false
    private var hasSeededLocation = false
    private var lastValidFixTimeMs = 0L
    private var consecutiveInCount = 0
    private var consecutiveOutCount = 0

    private val exactStopRunnable = Runnable {
        stopVibration()
        stopLocationUpdates()
        stopSelf()
    }

    private val staleFixRunnable = Runnable {
        if (System.currentTimeMillis() - lastValidFixTimeMs > STALE_FIX_STOP_MS) {
            stopVibration()
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    stopVibration()
                    stopLocationUpdates()
                    resetZoneState()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    if (!shouldRun(this@DangerZoneVibrateService)) {
                        exactStopRunnable.run()
                        return
                    }
                    if (isScreenOnAndUnlocked()) {
                        startLocationUpdates()
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager

        isForeground = enterForeground()
        if (!isForeground) {
            stopSelf()
            return
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, filter)
        scheduleExactStop()
        if (isScreenOnAndUnlocked()) {
            startLocationUpdates()
        }
    }

    /** A sticky restart after the permission was removed must stop quietly, not crash. */
    private fun enterForeground(): Boolean {
        if (!hasFineLocation(this)) return false
        return try {
            startForeground(NOTI_ID, buildNotification())
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not enter foreground: ${e.message}")
            false
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!isForeground || !shouldRun(this)) {
            exactStopRunnable.run()
            return START_NOT_STICKY
        }
        scheduleExactStop()
        if (isScreenOnAndUnlocked()) {
            startLocationUpdates()
        } else {
            stopVibration()
            stopLocationUpdates()
            resetZoneState()
        }
        return START_STICKY
    }

    private fun resetZoneState() {
        confirmedInZone = false
        hasSeededLocation = false
        consecutiveInCount = 0
        consecutiveOutCount = 0
        lastValidFixTimeMs = 0L
        mainHandler.removeCallbacks(staleFixRunnable)
    }

    private fun scheduleExactStop() {
        mainHandler.removeCallbacks(exactStopRunnable)
        val remainingMs = remainingActiveMillis(this)
        if (remainingMs <= 0L) {
            exactStopRunnable.run()
            return
        }
        mainHandler.postDelayed(exactStopRunnable, remainingMs)
    }

    private fun startLocationUpdates() {
        if (isListeningLocation) return
        if (!hasFineLocation(this)) return
        // Register separately: one missing provider must not leave the other one running untracked.
        val gps = requestUpdates(LocationManager.GPS_PROVIDER, 4_000L)
        val network = requestUpdates(LocationManager.NETWORK_PROVIDER, 6_000L)
        isListeningLocation = gps || network
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates(provider: String, intervalMs: Long): Boolean {
        val lm = locationManager ?: return false
        return try {
            lm.requestLocationUpdates(provider, intervalMs, 0f, this, Looper.getMainLooper())
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun stopLocationUpdates() {
        if (!isListeningLocation) return
        isListeningLocation = false
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {
        }
    }

    // Android 10 has no default implementations for these; leaving them out crashes there.
    override fun onProviderEnabled(provider: String) {}

    override fun onProviderDisabled(provider: String) {}

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onLocationChanged(location: Location) {
        if (!shouldRun(this)) {
            exactStopRunnable.run()
            return
        }
        val cfg = DangerZonePrefs.load(this)
        val result = DangerZonePrefs.evaluateZone(cfg, location.latitude, location.longitude, location.accuracy)
            ?: return

        lastValidFixTimeMs = System.currentTimeMillis()
        mainHandler.removeCallbacks(staleFixRunnable)
        mainHandler.postDelayed(staleFixRunnable, STALE_FIX_STOP_MS + 1_000L)

        if (!hasSeededLocation) {
            hasSeededLocation = true
            confirmedInZone = result
            consecutiveInCount = if (result) DEBOUNCE_SAMPLES else 0
            consecutiveOutCount = if (result) 0 else DEBOUNCE_SAMPLES
        } else if (result) {
            consecutiveInCount++
            consecutiveOutCount = 0
            if (consecutiveInCount >= DEBOUNCE_SAMPLES) confirmedInZone = true
        } else {
            consecutiveOutCount++
            consecutiveInCount = 0
            if (consecutiveOutCount >= DEBOUNCE_SAMPLES) confirmedInZone = false
        }
        evaluateAndUpdateVibration(reassertIfActive = true)
    }

    private fun evaluateAndUpdateVibration(reassertIfActive: Boolean = false) {
        if (!shouldRun(this)) {
            exactStopRunnable.run()
            return
        }
        val fixFresh = lastValidFixTimeMs > 0L && (System.currentTimeMillis() - lastValidFixTimeMs) <= STALE_FIX_STOP_MS
        val shouldBuzz = confirmedInZone && fixFresh && isScreenOnAndUnlocked() && !isInPhoneOrVoipCall()
        if (shouldBuzz) startVibration(forceRestart = reassertIfActive) else stopVibration()
    }

    private fun isScreenOnAndUnlocked(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
        return pm.isInteractive && !km.isKeyguardLocked
    }

    private fun isInPhoneOrVoipCall(): Boolean {
        return try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            am.mode == AudioManager.MODE_IN_CALL ||
                am.mode == AudioManager.MODE_RINGTONE ||
                am.mode == AudioManager.MODE_IN_COMMUNICATION
        } catch (_: Exception) {
            false
        }
    }

    private fun startVibration(forceRestart: Boolean = false) {
        if (isVibrating && !forceRestart) return
        isVibrating = true
        try {
            val pattern = longArrayOf(0L, 650L, 180L, 650L)
            vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } catch (_: Exception) {
            isVibrating = false
        }
    }

    private fun stopVibration() {
        if (!isVibrating) return
        isVibrating = false
        try {
            vibrator?.cancel()
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Danger Zone Guard", NotificationManager.IMPORTANCE_LOW)
            nm?.createNotificationChannel(ch)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Danger Zone Guard active")
            .setContentText("Monitors saved room zone only while Stop Mode is active and screen is unlocked.")
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(exactStopRunnable)
        mainHandler.removeCallbacks(staleFixRunnable)
        stopVibration()
        stopLocationUpdates()
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "DangerZone"
        private const val CHANNEL_ID = "fg_danger_zone_guard"
        private const val NOTI_ID = 7401
        private const val DEBOUNCE_SAMPLES = 2
        private const val STALE_FIX_STOP_MS = 30_000L

        private fun hasFineLocation(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

        private fun remainingActiveMillis(context: Context): Long {
            val now = System.currentTimeMillis()
            val stopUntil = try { StreakRepository(context).load().recovery.stopModeUntil } catch (_: Exception) { 0L }
            val resetUntil = try {
                context.getSharedPreferences("streakreport_ui_prefs", Context.MODE_PRIVATE)
                    .getLong("urge_reset_until", 0L)
            } catch (_: Exception) {
                0L
            }
            return (maxOf(stopUntil, resetUntil) - now).coerceAtLeast(0L)
        }

        fun isStopModeOrResetActiveSafe(context: Context): Boolean = remainingActiveMillis(context) > 0L

        fun shouldRun(context: Context): Boolean {
            val cfg = DangerZonePrefs.load(context)
            if (!cfg.enabled || !cfg.hasLocation) return false
            if (!hasFineLocation(context)) return false
            return remainingActiveMillis(context) > 0L
        }

        fun syncWithState(context: Context) {
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, DangerZoneVibrateService::class.java)
            if (shouldRun(appCtx)) {
                try { ContextCompat.startForegroundService(appCtx, intent) } catch (_: Exception) {}
            } else {
                try { appCtx.stopService(intent) } catch (_: Exception) {}
            }
        }
    }
}

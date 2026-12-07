package com.focusguard.accessibility

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.focusguard.receiver.FocusGuardDeviceAdminReceiver
import java.util.concurrent.atomic.AtomicLong

/**
 * Displays a Device Policy "Action not allowed" dialog when a user attempts to
 * tamper with or disable Focus Guard's Accessibility Service.
 * Prefers the native system admin support details dialog when available,
 * falling back to an AlertDialog hosted by this Activity.
 */
class AdminActionNotAllowedActivity : ComponentActivity() {

    private var activeDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    navigateHomeAndFinish()
                }
            }
        )

        showAdminDialog(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showAdminDialog(intent)
    }

    private fun showAdminDialog(targetIntent: Intent?) {
        val message = targetIntent?.getStringExtra(EXTRA_MESSAGE)
            ?: DEFAULT_MESSAGE

        val existing = activeDialog
        if (existing != null && existing.isShowing) {
            existing.setMessage(message)
            return
        }

        try {
            existing?.dismiss()
        } catch (_: Exception) {}

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Action not allowed")
            .setMessage(message)
            .setIcon(android.R.drawable.ic_lock_lock)
            .setCancelable(false)
            .setPositiveButton("OK") { d, _ ->
                d.dismiss()
                navigateHomeAndFinish()
            }
            .create()

        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                onBackPressedDispatcher.onBackPressed()
                true
            } else {
                false
            }
        }

        activeDialog = dialog
        if (!isFinishing && !isDestroyed) {
            activeDialog?.show()
        }
    }

    private fun navigateHomeAndFinish() {
        try {
            activeDialog?.dismiss()
        } catch (_: Exception) {}
        activeDialog = null

        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(homeIntent)
        } catch (e: Exception) {
            Log.w(TAG, "Could not navigate to Home screen: ${e.message}")
        }

        if (!isFinishing) {
            finish()
        }
    }

    override fun onDestroy() {
        try {
            activeDialog?.dismiss()
        } catch (_: Exception) {}
        activeDialog = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "FocusGuard_AdminDialog"
        private const val EXTRA_MESSAGE = "extra_message"
        private const val DEFAULT_MESSAGE =
            "This setting is managed by your device administrator (Focus Guard). You can't turn off or remove access for this service."
        private const val DEBOUNCE_MS = 800L

        private val lastShownAt = AtomicLong(0L)

        fun show(context: Context, customMessage: String? = null) {
            val now = SystemClock.elapsedRealtime()
            val prev = lastShownAt.get()
            if (prev != 0L && now - prev < DEBOUNCE_MS) return
            if (!lastShownAt.compareAndSet(prev, now)) return

            val appCtx = context.applicationContext
            try {
                val adminComponent = ComponentName(appCtx, FocusGuardDeviceAdminReceiver::class.java)
                val systemIntent = Intent("android.settings.SHOW_ADMIN_SUPPORT_DETAILS").apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra("android.app.extra.DEVICE_ADMIN", adminComponent)
                    putExtra("android.app.extra.RESTRICTION", "no_control_apps")
                }
                if (systemIntent.resolveActivity(appCtx.packageManager) != null) {
                    appCtx.startActivity(systemIntent)
                    return
                }
            } catch (e: Exception) {
                Log.d(TAG, "System admin support dialog unavailable, using Focus Guard dialog: ${e.message}")
            }

            try {
                val fallbackIntent = Intent(appCtx, AdminActionNotAllowedActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    if (!customMessage.isNullOrBlank()) {
                        putExtra(EXTRA_MESSAGE, customMessage)
                    }
                }
                appCtx.startActivity(fallbackIntent)
            } catch (e: Exception) {
                Log.w(TAG, "Could not display Action not allowed dialog: ${e.message}")
            }
        }
    }
}

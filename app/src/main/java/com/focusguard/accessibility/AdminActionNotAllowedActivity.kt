package com.focusguard.accessibility

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import com.focusguard.receiver.FocusGuardDeviceAdminReceiver

/**
 * Displays a Device Policy "Action not allowed" dialog when a user attempts to
 * tamper with or disable Focus Guard's Accessibility Service.
 * Prefers the native system admin support details dialog when available,
 * falling back to an AlertDialog hosted by this Activity.
 */
class AdminActionNotAllowedActivity : Activity() {

    private var activeDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val message = intent?.getStringExtra(EXTRA_MESSAGE)
            ?: "This setting is managed by your device administrator (Focus Guard). You can't turn off or remove access for this service."

        activeDialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Action not allowed")
            .setMessage(message)
            .setIcon(android.R.drawable.ic_lock_lock)
            .setCancelable(true)
            .setPositiveButton("OK") { dialog, _ ->
                dialog.dismiss()
                finish()
            }
            .setOnCancelListener {
                finish()
            }
            .create()

        activeDialog?.show()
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

        @Volatile
        private var lastShownAt: Long = 0L

        fun show(context: Context, customMessage: String? = null) {
            val now = System.currentTimeMillis()
            if (now - lastShownAt < 800L) return
            lastShownAt = now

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

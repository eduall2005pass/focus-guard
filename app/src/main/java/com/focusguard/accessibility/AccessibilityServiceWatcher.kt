package com.focusguard.accessibility

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.focusguard.policy.PolicyConfigRepository

/**
 * Continuous Secure Settings Observer:
 * Guarantees that Focus Guard's Accessibility Service stays enabled when locked by policy.
 * Observes both `enabled_accessibility_services` and `accessibility_enabled` and immediately
 * re-injects Focus Guard while preserving all other enabled accessibility services.
 */
class AccessibilityServiceWatcher(
    private val context: Context,
    private val handler: Handler
) : ContentObserver(handler) {

    private val serviceComponent = "${context.packageName}/com.focusguard.accessibility.WhatsAppCommunityAccessibilityService"
    private val shortComponent = "${context.packageName}/.accessibility.WhatsAppCommunityAccessibilityService"

    fun startWatching() {
        try {
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                false,
                this
            )
            context.contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED),
                false,
                this
            )
            ensureEnabled()
        } catch (e: Exception) {
            Log.w("FocusGuard_Watcher", "Could not register accessibility observer: ${e.message}")
        }
    }

    fun stopWatching() {
        try {
            context.contentResolver.unregisterContentObserver(this)
        } catch (_: Exception) {}
    }

    override fun onChange(selfChange: Boolean) {
        super.onChange(selfChange)
        val wasRestored = ensureEnabled()
        if (wasRestored) {
            handler.postDelayed({ ensureEnabled() }, 150L)
            handler.postDelayed({ ensureEnabled() }, 500L)
            handler.post {
                AdminActionNotAllowedActivity.show(
                    context,
                    "Action not allowed. Focus Guard accessibility protection is locked by your device administrator."
                )
            }
        }
    }

    fun ensureEnabled(): Boolean {
        val lockAccessibility = try {
            PolicyConfigRepository.getInstance(context).getConfig().lockAccessibilityService
        } catch (_: Exception) {
            PolicyConfigRepository.cachedConfig.lockAccessibilityService
        }
        if (!lockAccessibility) return false

        return try {
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: ""

            val servicesList = enabledServices.split(":").filter { it.isNotBlank() }
            val hasOurService = servicesList.any { it == serviceComponent || it == shortComponent }
            val masterEnabled = Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0
            ) == 1

            if (hasOurService && masterEnabled) {
                return false
            }

            val updated = if (hasOurService) {
                enabledServices
            } else {
                (servicesList + serviceComponent).joinToString(":")
            }
            Settings.Secure.putString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                updated
            )
            Settings.Secure.putInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                1
            )
            Log.i("FocusGuard_Watcher", "Auto-restored Focus Guard Accessibility Service.")
            true
        } catch (e: Exception) {
            Log.w("FocusGuard_Watcher", "Error ensuring accessibility: ${e.message}")
            false
        }
    }

    companion object {
        @Volatile
        private var globalWatcher: AccessibilityServiceWatcher? = null

        fun startGlobal(context: Context) {
            val appCtx = context.applicationContext
            if (globalWatcher != null) {
                globalWatcher?.ensureEnabled()
                return
            }
            synchronized(this) {
                if (globalWatcher == null) {
                    globalWatcher = AccessibilityServiceWatcher(
                        appCtx,
                        Handler(Looper.getMainLooper())
                    ).apply {
                        startWatching()
                    }
                }
            }
        }

        fun ensureEnabledNow(context: Context): Boolean {
            val lockAccessibility = try {
                PolicyConfigRepository.getInstance(context).getConfig().lockAccessibilityService
            } catch (_: Exception) {
                PolicyConfigRepository.cachedConfig.lockAccessibilityService
            }
            if (!lockAccessibility) return false

            val watcher = globalWatcher
            if (watcher != null) {
                return watcher.ensureEnabled()
            }
            return AccessibilityServiceWatcher(
                context.applicationContext,
                Handler(Looper.getMainLooper())
            ).ensureEnabled()
        }
    }
}

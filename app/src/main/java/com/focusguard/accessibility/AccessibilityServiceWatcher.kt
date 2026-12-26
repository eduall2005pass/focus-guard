package com.focusguard.accessibility

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.policy.TamperPenaltyManager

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

    @Volatile
    private var isWatching: Boolean = false

    private val retry150Runnable = Runnable { ensureEnabled() }
    private val retry500Runnable = Runnable { ensureEnabled() }
    private val showDialogRunnable = Runnable {
        AdminActionNotAllowedActivity.show(
            context,
            "Action not allowed. Focus Guard accessibility protection is locked by your device administrator."
        )
    }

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
            isWatching = true
            ensureEnabled()
        } catch (e: Exception) {
            isWatching = false
            try {
                context.contentResolver.unregisterContentObserver(this)
            } catch (_: Exception) {}
            Log.w("FocusGuard_Watcher", "Could not register accessibility observer: ${e.message}")
        }
    }

    fun stopWatching() {
        isWatching = false
        handler.removeCallbacks(retry150Runnable)
        handler.removeCallbacks(retry500Runnable)
        handler.removeCallbacks(showDialogRunnable)
        try {
            context.contentResolver.unregisterContentObserver(this)
        } catch (_: Exception) {}
    }

    private enum class RestoreOutcome {
        NONE,
        REBOUND_ONLY,
        RESTORED_FROM_DISABLED
    }

    override fun onChange(selfChange: Boolean) {
        super.onChange(selfChange)
        if (selfChange) return
        val outcome = ensureEnabledDetailed()
        when (outcome) {
            RestoreOutcome.RESTORED_FROM_DISABLED -> {
                // Only count as tamper when the service was actually turned off in Settings
                // (!hasOurService || !masterEnabled), not on transient OS rebinds.
                try {
                    TamperPenaltyManager.getInstance(context).recordTamperAttempt("Accessibility disabled in Settings")
                    DevicePolicyController(context).syncAccessibilityDependentApps(false)
                } catch (_: Exception) {}
                handler.removeCallbacks(retry150Runnable)
                handler.removeCallbacks(retry500Runnable)
                handler.removeCallbacks(showDialogRunnable)
                handler.postDelayed(retry150Runnable, 150L)
                handler.postDelayed(retry500Runnable, 500L)
                handler.post(showDialogRunnable)
            }
            RestoreOutcome.REBOUND_ONLY -> {
                // Momentary OS/update/boot rebind: restore binding without issuing a tamper strike
                handler.removeCallbacks(retry150Runnable)
                handler.removeCallbacks(retry500Runnable)
                handler.postDelayed(retry150Runnable, 150L)
                handler.postDelayed(retry500Runnable, 500L)
            }
            RestoreOutcome.NONE -> Unit
        }
    }

    fun ensureEnabled(): Boolean {
        return ensureEnabledDetailed() != RestoreOutcome.NONE
    }

    private fun ensureEnabledDetailed(): RestoreOutcome {
        synchronized(ensureLock) {
            val lockAccessibility = try {
                PolicyConfigRepository.getInstance(context).getConfig().lockAccessibilityService
            } catch (_: Exception) {
                PolicyConfigRepository.cachedConfig.lockAccessibilityService
            }
            if (!lockAccessibility) return RestoreOutcome.NONE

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

                if (hasOurService && masterEnabled && isServiceBound()) {
                    return RestoreOutcome.NONE
                }

                if (hasOurService && masterEnabled) {
                    // Service string is present in Settings, but AccessibilityManager reports it unbound/crashed.
                    // Toggle it out and back in while preserving all other enabled services to trigger rebind.
                    val withoutOurService = servicesList.filterNot { it == serviceComponent || it == shortComponent }
                    Settings.Secure.putString(
                        context.contentResolver,
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        withoutOurService.joinToString(":")
                    )
                    val readded = (withoutOurService + serviceComponent).joinToString(":")
                    Settings.Secure.putString(
                        context.contentResolver,
                        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                        readded
                    )
                    Settings.Secure.putInt(
                        context.contentResolver,
                        Settings.Secure.ACCESSIBILITY_ENABLED,
                        1
                    )
                    Log.i("FocusGuard_Watcher", "Re-bound Focus Guard Accessibility Service after detecting unbound state (no tamper strike).")
                    return RestoreOutcome.REBOUND_ONLY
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
                val isUserUnlocked = try {
                    context.getSystemService(android.os.UserManager::class.java)?.isUserUnlocked ?: true
                } catch (_: Exception) {
                    false
                }
                if (!isUserUnlocked) {
                    Log.i("FocusGuard_Watcher", "Auto-restored Focus Guard Accessibility Service during Direct Boot (no tamper strike).")
                    RestoreOutcome.REBOUND_ONLY
                } else {
                    Log.i("FocusGuard_Watcher", "Auto-restored Focus Guard Accessibility Service.")
                    RestoreOutcome.RESTORED_FROM_DISABLED
                }
            } catch (e: Exception) {
                Log.w("FocusGuard_Watcher", "Error ensuring accessibility: ${e.message}")
                RestoreOutcome.NONE
            }
        }
    }

    private fun isServiceBound(): Boolean {
        return try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                ?: return true
            val enabledList = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            enabledList.any { info ->
                val id = info.id
                id == serviceComponent ||
                    id == shortComponent ||
                    info.resolveInfo?.serviceInfo?.let { si ->
                        si.packageName == context.packageName &&
                            si.name == WhatsAppCommunityAccessibilityService::class.java.name
                    } == true
            }
        } catch (e: Exception) {
            Log.w("FocusGuard_Watcher", "Could not query AccessibilityManager: ${e.message}")
            true
        }
    }

    companion object {
        private val ensureLock = Any()

        @Volatile
        private var globalWatcher: AccessibilityServiceWatcher? = null

        fun startGlobal(context: Context) {
            val appCtx = context.applicationContext
            globalWatcher?.let { existing ->
                existing.ensureEnabled()
                return
            }
            synchronized(this) {
                val existing = globalWatcher
                if (existing != null) {
                    existing.ensureEnabled()
                    return
                }
                val candidate = AccessibilityServiceWatcher(
                    appCtx,
                    Handler(Looper.getMainLooper())
                )
                candidate.startWatching()
                if (candidate.isWatching) {
                    globalWatcher = candidate
                }
            }
        }

        fun isAccessibilityServiceActive(context: Context): Boolean {
            val appCtx = context.applicationContext
            val serviceComponent = "${appCtx.packageName}/com.focusguard.accessibility.WhatsAppCommunityAccessibilityService"
            val shortComponent = "${appCtx.packageName}/.accessibility.WhatsAppCommunityAccessibilityService"
            return try {
                val enabledServices = Settings.Secure.getString(
                    appCtx.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: ""
                val servicesList = enabledServices.split(":").filter { it.isNotBlank() }
                val hasOurService = servicesList.any { it == serviceComponent || it == shortComponent }
                val masterEnabled = Settings.Secure.getInt(
                    appCtx.contentResolver,
                    Settings.Secure.ACCESSIBILITY_ENABLED,
                    0
                ) == 1
                if (!hasOurService || !masterEnabled) return false
                val am = appCtx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                    ?: return true
                am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { info ->
                    val id = info.id
                    id == serviceComponent ||
                        id == shortComponent ||
                        info.resolveInfo?.serviceInfo?.let { si ->
                            si.packageName == appCtx.packageName &&
                                si.name == WhatsAppCommunityAccessibilityService::class.java.name
                        } == true
                }
            } catch (_: Exception) {
                false
            }
        }

        fun ensureEnabledNow(context: Context): Boolean {
            val lockAccessibility = try {
                PolicyConfigRepository.getInstance(context).getConfig().lockAccessibilityService
            } catch (_: Exception) {
                PolicyConfigRepository.cachedConfig.lockAccessibilityService
            }
            if (!lockAccessibility) return false

            if (globalWatcher == null) {
                startGlobal(context)
            }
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

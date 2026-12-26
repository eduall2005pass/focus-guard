package com.focusguard.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.focusguard.data.repository.ApprovedAppRegistry
import com.focusguard.dpc.DevicePolicyController
import com.focusguard.installer.FastInstallSuspender
import com.focusguard.policy.AppUsageLimitManager
import com.focusguard.policy.PolicyConfigRepository
import com.focusguard.policy.TamperPenaltyManager
import com.focusguard.ui.SleepTimeActivity
import com.focusguard.policy.DowntimeManager
import com.focusguard.study.filter.CoolingOffEvent
import com.focusguard.study.filter.CustomBlockedFilterRepository
import com.focusguard.study.filter.FocusInputFilter
import com.focusguard.study.filter.StudyCoolingOffManager
import com.focusguard.study.repository.StudyWebsiteRegistry
import com.focusguard.ui.MainActivity
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * System-wide Accessibility Service for Focus Guard:
 * 1. Global real-time explicit input filtering across all applications.
 * 2. Daily app screen time limits with OS-level suspension.
 * 3. Settings & accessibility tamper protection.
 * 4. WhatsApp Updates / Status & Channels protection while keeping Chats, Communities & Calls functional.
 * 5. Restricting Google Search Widget / Discover / Google Lens while preserving Gemini.
 */
class WhatsAppCommunityAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val limitCheckExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "FG-LimitCheck").apply { isDaemon = true }
    }
    private val limitCheckInFlight = AtomicBoolean(false)
    private var lastBlockTimestamp = 0L
    private var lastUpdatesBackTimestamp = 0L
    private var lastExplicitDetectionTime = 0L
    private var lastExplicitHitWord: String? = null
    private var isGeminiActive = false
    private var accessibilityWatcher: AccessibilityServiceWatcher? = null
    private var devicePolicyController: DevicePolicyController? = null
    private var lastActionNotAllowedToastTime = 0L
    private var appUsageLimitManager: AppUsageLimitManager? = null
    private var lastDowntimeToastTime = 0L
    private var lastDowntimeLaunchTime = 0L
    private var lastLimitToastTime = 0L
    private var lastSettingsTamperActionTime = 0L
    private var lastInAppBrowserBlockTime = 0L
    private var lastInAppBrowserBackTime = 0L
    private var lastInAppBrowserToastTime = 0L
    private var lastInAppBrowserScanTime = 0L
    private var lastInAppBrowserScanPkg: String? = null
    private var lastSpinScanTime = 0L
    private var lastSpinBlockTime = 0L
    private var lastSpinBackTime = 0L
    private var lastSpinToastTime = 0L
    private var cachedStudyHosts: Set<String> = emptySet()
    private var lastStudyHostsRefreshTime = 0L
    private var cachedImePackages: Set<String> = emptySet()
    private var lastImeCacheRefreshTime = 0L

    private val limitCheckRunnable = object : Runnable {
        override fun run() {
            if (limitCheckInFlight.compareAndSet(false, true)) {
                try {
                    limitCheckExecutor.execute {
                        try {
                            runLimitCheckTick()
                        } catch (e: Exception) {
                            Log.d(TAG, "Limit check ticker notice: ${e.message}")
                        } finally {
                            limitCheckInFlight.set(false)
                        }
                    }
                } catch (_: Exception) {
                    limitCheckInFlight.set(false)
                }
            }
            mainHandler.postDelayed(this, 10000L)
        }
    }

    private fun runLimitCheckTick() {
        val manager = appUsageLimitManager ?: return
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (powerManager != null && !powerManager.isInteractive) {
            manager.onAppBackgrounded()
            return
        }

        val activeWindowPkg = try {
            rootInActiveWindow?.packageName?.toString()
        } catch (_: Exception) {
            null
        }
        val nonTransientActivePkg = activeWindowPkg?.takeIf {
            it.isNotBlank() && !isTransientSystemOrImePackage(it)
        }
        val trackedPkg = nonTransientActivePkg?.let { resolveUsagePackage(it) }
        if (trackedPkg != null) {
            manager.ensureTrackingForeground(trackedPkg)
        }
        manager.flushOngoingUsage()

        val visiblePackages = collectVisibleNonTransientPackages(nonTransientActivePkg)
        val controller = devicePolicyController
            ?: DevicePolicyController(applicationContext).also { devicePolicyController = it }

        var enforced = false
        for (pkg in visiblePackages) {
            val resolvedPkg = resolveUsagePackage(pkg)
            if (manager.isPackageLimitExceeded(resolvedPkg)) {
                val appName = AppUsageLimitManager.getDisplayName(applicationContext, resolvedPkg)
                Log.w(TAG, "Limit reached during active session for $pkg -> $resolvedPkg ($appName). OS-suspending.")
                controller.suspendPackageForDailyLimit(resolvedPkg)
                mainHandler.post {
                    try {
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    } catch (_: Exception) {}
                }
                val now = System.currentTimeMillis()
                if (now - lastLimitToastTime > DEBOUNCE_MILLIS * 2) {
                    lastLimitToastTime = now
                    mainHandler.post {
                        Toast.makeText(
                            applicationContext,
                            "Focus Guard: Today's time limit for '$appName' has been reached.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                enforced = true
                break
            }
        }

        if (!enforced) {
            val isOwner = try {
                controller.isDeviceOwner()
            } catch (_: Exception) {
                false
            }
            if (isOwner) {
                for (pkg in visiblePackages) {
                    if (pkg != DevicePolicyController.GOOGLE_APP_PACKAGE &&
                        pkg != DevicePolicyController.GALAXY_STORE_PACKAGE &&
                        pkg != DevicePolicyController.GEMINI_BARD_PACKAGE &&
                        !controller.isPackageAllowed(pkg)
                    ) {
                        Log.w(TAG, "Unauthorized visible pane detected: $pkg. Closing with Home and suspending.")
                        mainHandler.post {
                            try {
                                performGlobalAction(GLOBAL_ACTION_HOME)
                            } catch (_: Exception) {}
                        }
                        controller.suspendImmediatelyIfUnauthorized(pkg)
                        showActionNotAllowedToast(pkg)
                        enforced = true
                        break
                    }
                }
            }
        }

        if (!enforced && DowntimeManager.isDowntimeActive()) {
            for (pkg in visiblePackages) {
                if (shouldBlockForDowntime(pkg)) {
                    enforceDowntimeBlock(pkg)
                    break
                }
            }
        }
    }

    private fun isGeminiUiClass(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val c = className.lowercase(Locale.ROOT)
        return c.contains("gemini") || c.contains("bard") || c.contains("robin")
    }

    private fun resolveUsagePackage(pkg: String, eventClassName: String? = null): String {
        return if (pkg == DevicePolicyController.GOOGLE_APP_PACKAGE &&
            (isGeminiActive || isGeminiUiClass(eventClassName))
        ) {
            DevicePolicyController.GEMINI_BARD_PACKAGE
        } else {
            pkg
        }
    }

    private fun collectVisibleNonTransientPackages(primaryPkg: String? = null): List<String> {
        val packages = LinkedHashSet<String>()
        if (!primaryPkg.isNullOrBlank() && !isTransientSystemOrImePackage(primaryPkg)) {
            packages.add(primaryPkg)
        } else {
            try {
                rootInActiveWindow?.packageName?.toString()?.let { pkg ->
                    if (pkg.isNotBlank() && !isTransientSystemOrImePackage(pkg)) {
                        packages.add(pkg)
                    }
                }
            } catch (_: Exception) {
            }
        }

        try {
            val activeWindows = windows
            if (activeWindows != null) {
                for (window in activeWindows) {
                    if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                    val pkg = try {
                        window.root?.packageName?.toString()
                    } catch (_: Exception) {
                        null
                    }
                    if (!pkg.isNullOrBlank() && !isTransientSystemOrImePackage(pkg)) {
                        packages.add(pkg)
                    }
                }
            }
        } catch (_: Exception) {
        }

        return packages.toList()
    }

    private fun enforceDowntimeBlock(pkg: String) {
        val now = System.currentTimeMillis()
        if (now - lastDowntimeLaunchTime >= DOWNTIME_LAUNCH_DEBOUNCE_MILLIS) {
            lastDowntimeLaunchTime = now
            Log.w(TAG, "Downtime active — launching SleepTimeActivity over $pkg")
            SleepTimeActivity.launch(this, pkg)
        }
        if (now - lastDowntimeToastTime > DEBOUNCE_MILLIS) {
            lastDowntimeToastTime = now
        }
    }

    private fun shouldBlockForDowntime(pkg: String): Boolean {
        if (pkg == applicationContext.packageName ||
            pkg == "com.android.systemui" ||
            pkg == "android"
        ) {
            return false
        }
        val controller = devicePolicyController
            ?: DevicePolicyController(applicationContext).also { devicePolicyController = it }
        if (controller.isCriticalOrProtectedPackage(pkg)) {
            return false
        }
        return !DowntimeManager.isPackageAllowedDuringDowntime(applicationContext, pkg)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.i(TAG, "Focus Guard Accessibility Service connected.")
        try {
            CustomBlockedFilterRepository(applicationContext)
        } catch (e: Exception) {
            Log.w(TAG, "CustomBlockedFilterRepository init notice: ${e.message}")
        }
        AccessibilityServiceWatcher.startGlobal(applicationContext)
        AccessibilityWatchdogService.scheduleAlarm(applicationContext)
        AccessibilityWatchdogService.start(applicationContext)

        if (appUsageLimitManager == null) {
            appUsageLimitManager = AppUsageLimitManager(applicationContext)
        }
        mainHandler.removeCallbacks(limitCheckRunnable)
        mainHandler.postDelayed(limitCheckRunnable, 5000L)
        FastInstallSuspender.getInstance(applicationContext).startWatching()
        Thread {
            try {
                DevicePolicyController(applicationContext).syncAccessibilityDependentApps(true)
            } catch (_: Exception) {}
        }.start()
    }

    companion object {
        private val activeFilterEntryDialogs = AtomicInteger(0)

        fun enterFilterEntryDialog() {
            activeFilterEntryDialogs.incrementAndGet()
        }

        fun exitFilterEntryDialog() {
            activeFilterEntryDialogs.updateAndGet { current ->
                if (current > 0) current - 1 else 0
            }
        }

        fun isFilterEntryDialogActive(): Boolean = activeFilterEntryDialogs.get() > 0

        private const val TAG = "FocusGuard_WAGuard"
        private const val DEBOUNCE_MILLIS = 1000L
        private const val DOWNTIME_LAUNCH_DEBOUNCE_MILLIS = 300L
        private const val SETTINGS_TAMPER_DEBOUNCE_MILLIS = 120L

        private val UPDATES_TAB_VIEW_IDS = listOf(
            "com.whatsapp:id/tab_updates",
            "com.whatsapp:id/updates_tab",
            "com.whatsapp:id/updates_navigation_item",
            "com.whatsapp:id/tab_status",
            "com.whatsapp:id/status_tab",
            "com.whatsapp:id/status_navigation_item",
            "com.whatsapp.w4b:id/tab_updates",
            "com.whatsapp.w4b:id/updates_tab",
            "com.whatsapp.w4b:id/updates_navigation_item",
            "com.whatsapp.w4b:id/tab_status",
            "com.whatsapp.w4b:id/status_tab",
            "com.whatsapp.w4b:id/status_navigation_item"
        )

        private val UPDATES_SCREEN_VIEW_IDS = listOf(
            "com.whatsapp:id/updates_container",
            "com.whatsapp:id/updates_home_container",
            "com.whatsapp:id/updates_header",
            "com.whatsapp:id/status_container",
            "com.whatsapp:id/status_list",
            "com.whatsapp:id/my_status_row",
            "com.whatsapp:id/status_playback_root",
            "com.whatsapp:id/newsletter_directory_list",
            "com.whatsapp:id/newsletter_info_container",
            "com.whatsapp.w4b:id/updates_container",
            "com.whatsapp.w4b:id/updates_home_container",
            "com.whatsapp.w4b:id/updates_header",
            "com.whatsapp.w4b:id/status_container",
            "com.whatsapp.w4b:id/status_list",
            "com.whatsapp.w4b:id/my_status_row",
            "com.whatsapp.w4b:id/status_playback_root",
            "com.whatsapp.w4b:id/newsletter_directory_list",
            "com.whatsapp.w4b:id/newsletter_info_container"
        )

        private val CHATS_TAB_VIEW_IDS = listOf(
            "com.whatsapp:id/tab_chats",
            "com.whatsapp:id/chats_tab",
            "com.whatsapp:id/conversations_tab",
            "com.whatsapp:id/chats_navigation_item",
            "com.whatsapp.w4b:id/tab_chats",
            "com.whatsapp.w4b:id/chats_tab",
            "com.whatsapp.w4b:id/conversations_tab",
            "com.whatsapp.w4b:id/chats_navigation_item"
        )

        private val CHAT_INPUT_VIEW_IDS = listOf(
            "com.whatsapp:id/entry",
            "com.whatsapp.w4b:id/entry"
        )

        private val UPDATES_ACTIVITY_CLASSES = listOf(
            "StatusPlaybackActivity",
            "NewsletterDirectoryActivity",
            "NewsletterInfoActivity",
            "NewsletterActivity",
            "StatusRecipientsActivity",
            "TextStatusComposerActivity",
            "UpdatesFragment",
            "StatusFragment"
        )

        private val UPDATES_SCREEN_PHRASES = listOf(
            "find channels",
            "explore more",
            "my status",
            "recent updates",
            "viewed updates",
            "muted updates",
            "add status",
            "tap to add status update",
            "স্ট্যাটাস আপডেট",
            "চ্যানেল খুঁজুন",
            "আমার স্ট্যাটাস",
            "সাম্প্রতিক আপডেট"
        )

        private val UPDATES_HEADER_LABELS = setOf(
            "updates",
            "status",
            "আপডেট",
            "স্ট্যাটাস"
        )

        private val TRANSIENT_SYSTEM_OR_IME_PACKAGES = setOf(
            "com.android.systemui",
            "android",
            "com.samsung.android.honeyboard",
            "com.google.android.inputmethod.latin",
            "com.touchtype.swiftkey",
            "ridmik.keyboard",
            "net.ridmik.keyboard",
            "org.dslul.openboard.inputmethod.latin",
            "com.samsung.android.app.cocktailbarservice",
            "com.samsung.android.app.smartcapture",
            "com.samsung.android.app.aodservice"
        )

        fun isLensOrVisualSearch(className: String): Boolean {
            return className.contains("Lens", ignoreCase = true) ||
                className.contains("Omnient", ignoreCase = true) ||
                className.contains("CircleToSearch", ignoreCase = true) ||
                className.contains("ContextualSearch", ignoreCase = true) ||
                className.contains("VisualSearch", ignoreCase = true) ||
                className.contains("SearchImage", ignoreCase = true)
        }

        fun isGoogleSearchOrDiscover(className: String): Boolean {
            val c = className.lowercase(Locale.ROOT)
            return c.contains("googleapp") ||
                c.contains("searchactivity") ||
                c.contains("searchplate") ||
                c.contains("searchgate") ||
                c.contains("queryentry") ||
                c.contains("searchwidget") ||
                c.contains("discover") ||
                c.contains("discoverfeed") ||
                c.contains("homefeed") ||
                c.contains("websearch")
        }

        fun isAllowedGoogleAppClass(className: String): Boolean {
            if (isLensOrVisualSearch(className) || isGoogleSearchOrDiscover(className)) return false
            return true
        }

        fun isLensTriggerText(text: String): Boolean {
            val t = text.lowercase(Locale.ROOT).trim()
            if (t.isEmpty()) return false
            return t == "lens" ||
                t == "লেন্স" ||
                t.contains("google lens") ||
                t.contains("গুগল লেন্স") ||
                t.contains("search image") ||
                t.contains("circle to search")
        }
    }

    private fun isTransientSystemOrImePackage(pkg: String): Boolean {
        if (pkg in TRANSIENT_SYSTEM_OR_IME_PACKAGES ||
            pkg.contains("inputmethod", ignoreCase = true) ||
            pkg.contains("keyboard", ignoreCase = true)
        ) {
            return true
        }

        val now = System.currentTimeMillis()
        if (now - lastImeCacheRefreshTime > 30_000L) {
            lastImeCacheRefreshTime = now
            cachedImePackages = try {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.enabledInputMethodList?.mapNotNull { it.packageName }?.toSet() ?: emptySet()
            } catch (_: Exception) {
                emptySet()
            }
        }
        return pkg in cachedImePackages
    }

    private fun isTransientSystemOrImeWindow(event: AccessibilityEvent, pkg: String): Boolean {
        val windowType = try {
            event.source?.window?.type
        } catch (_: Exception) {
            null
        }
        if (windowType == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            windowType == AccessibilityWindowInfo.TYPE_SYSTEM ||
            windowType == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY ||
            windowType == AccessibilityWindowInfo.TYPE_MAGNIFICATION_OVERLAY
        ) {
            return true
        }

        if (isTransientSystemOrImePackage(pkg)) {
            return true
        }

        val cls = event.className?.toString()?.lowercase(Locale.ROOT) ?: ""
        return cls.contains("inputmethod") ||
            cls.contains("softinputwindow") ||
            cls.contains("volumedialog") ||
            cls.contains("notificationshade") ||
            cls.contains("statusbar") ||
            cls.contains("toast")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        try {
            handleAccessibilityEventSafely(event)
        } catch (t: Throwable) {
            Log.w(TAG, "Accessibility event safely recovered: ${t.message}")
        }
    }

    private fun handleAccessibilityEventSafely(event: AccessibilityEvent) {

        // 0. Global Real-Time Explicit Input Filtering (Across all applications on device: Views + Compose)
        val isInputEvent = when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> true
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // Only inspect content-change events coming from an actual editable input field
                // so static reading text (Quran, PDFs, Study Sites, chats, AI responses) never
                // triggers false-positive GLOBAL_ACTION_BACK or Cooling-Off strikes.
                try { event.source?.isEditable == true } catch (_: Exception) { false }
            }
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                !event.isPassword && (try { event.source?.isEditable == true } catch (_: Exception) { false })
            }
            else -> false
        }

        if (isInputEvent) {
            inspectTextForExplicitContent(event)
        }

        val pkg = event.packageName?.toString() ?: return
        val eventClassName = event.className?.toString()

        // Track Gemini session state before usage attribution
        if (pkg == DevicePolicyController.GEMINI_BARD_PACKAGE) {
            isGeminiActive = true
        } else if (pkg == DevicePolicyController.GOOGLE_APP_PACKAGE) {
            val cls = eventClassName ?: ""
            if (isGeminiUiClass(cls)) {
                isGeminiActive = true
            } else if (isLensOrVisualSearch(cls) || isGoogleSearchOrDiscover(cls)) {
                isGeminiActive = false
            }
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            !isTransientSystemOrImeWindow(event, pkg)
        ) {
            isGeminiActive = false
        }

        // 0.3. Daily App Screen Time Limits Enforcement
        val usageManager = appUsageLimitManager
            ?: AppUsageLimitManager(applicationContext).also { appUsageLimitManager = it }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            !isTransientSystemOrImeWindow(event, pkg)
        ) {
            if (DowntimeManager.isDowntimeActive() && shouldBlockForDowntime(pkg)) {
                enforceDowntimeBlock(pkg)
                return
            }

            val trackedPkg = resolveUsagePackage(pkg, eventClassName)
            usageManager.onAppForegrounded(trackedPkg)

            if (usageManager.isPackageLimitExceeded(trackedPkg)) {
                val controller = devicePolicyController
                    ?: DevicePolicyController(applicationContext).also { devicePolicyController = it }
                controller.suspendPackageForDailyLimit(trackedPkg)

                val now = System.currentTimeMillis()
                if (now - lastLimitToastTime > DEBOUNCE_MILLIS * 2) {
                    lastLimitToastTime = now
                    val appName = AppUsageLimitManager.getDisplayName(applicationContext, trackedPkg)
                    Log.w(TAG, "Screen time limit reached for $pkg -> $trackedPkg ($appName). OS-suspended & booting to Home.")
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    mainHandler.post {
                        Toast.makeText(
                            applicationContext,
                            "Focus Guard: Today's time limit for '$appName' has been reached. Locked until midnight.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } else {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
                return
            }

            // Multi-window / Split-Screen / PiP secondary pane enforcement
            val visiblePanes = collectVisibleNonTransientPackages(pkg)
            if (visiblePanes.size > 1) {
                val controller = devicePolicyController
                    ?: DevicePolicyController(applicationContext).also { devicePolicyController = it }
                for (panePkg in visiblePanes) {
                    if (panePkg == pkg) continue
                    if (DowntimeManager.isDowntimeActive() && shouldBlockForDowntime(panePkg)) {
                        enforceDowntimeBlock(panePkg)
                        return
                    }
                    val paneTrackedPkg = resolveUsagePackage(panePkg)
                    if (usageManager.isPackageLimitExceeded(paneTrackedPkg)) {
                        controller.suspendPackageForDailyLimit(paneTrackedPkg)
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        val now = System.currentTimeMillis()
                        if (now - lastLimitToastTime > DEBOUNCE_MILLIS * 2) {
                            lastLimitToastTime = now
                            val appName = AppUsageLimitManager.getDisplayName(applicationContext, paneTrackedPkg)
                            mainHandler.post {
                                Toast.makeText(
                                    applicationContext,
                                    "Focus Guard: Today's time limit for '$appName' has been reached. Locked until midnight.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                        return
                    }
                    val lockoutOrDowntimeActive = StudyCoolingOffManager.getInstance(applicationContext).isCoolingOffActive() ||
                        DowntimeManager.isDowntimeActive(applicationContext)
                    val exemptGeminiInPane = !lockoutOrDowntimeActive && panePkg == DevicePolicyController.GEMINI_BARD_PACKAGE
                    if (panePkg != DevicePolicyController.GOOGLE_APP_PACKAGE &&
                        panePkg != DevicePolicyController.GALAXY_STORE_PACKAGE &&
                        !exemptGeminiInPane &&
                        controller.isDeviceOwner() &&
                        !controller.isPackageAllowed(panePkg)
                    ) {
                        Log.w(TAG, "Unauthorized split-screen/PiP pane detected: $panePkg. Closing with Home and suspending.")
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        controller.suspendImmediatelyIfUnauthorized(panePkg)
                        showActionNotAllowedToast(panePkg)
                        return
                    }
                }
            }
        }

        // 0.4. Intercept clicks on Google Lens / Visual Search entry points anywhere on device
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val clickText = buildString {
                event.text?.forEach { append(it).append(" ") }
                event.contentDescription?.let { append(it).append(" ") }
            }
            if (PolicyConfigRepository.cachedConfig.blockGoogleSearchLens && isLensTriggerText(clickText)) {
                Log.w(TAG, "Blocked Lens trigger click in $pkg: $clickText")
                performGlobalAction(GLOBAL_ACTION_HOME)
                mainHandler.post {
                    Toast.makeText(
                        applicationContext,
                        "Focus Guard: Google Lens and Web Search are blocked.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                return
            }
        }

        // 0.5. Settings & Permission Controller Tamper Protection (OEM & Supervision Hosts included)
        when (pkg) {
            "com.android.settings",
            "com.samsung.accessibility",
            "com.samsung.android.lool",
            "com.samsung.android.sm.devicesecurity",
            "com.samsung.knox.securefolder",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.miui.securitycenter",
            "com.miui.permcenter",
            "com.xiaomi.misettings",
            "com.coloros.safecenter",
            "com.oplus.safecenter",
            "com.oppo.safe",
            "com.oneplus.security",
            "com.iqoo.secure",
            "com.vivo.permissionmanager",
            "com.google.android.gms",
            "com.google.android.apps.wellbeing" -> {
                handleSettingsAccessibilityEvent(event)
                return
            }
        }

        // 0.6. Instant Unauthorized App Interception
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val lockoutOrDowntimeActive = StudyCoolingOffManager.getInstance(applicationContext).isCoolingOffActive() ||
                DowntimeManager.isDowntimeActive(applicationContext)
            val exemptGemini = !lockoutOrDowntimeActive && pkg == DevicePolicyController.GEMINI_BARD_PACKAGE
            if (pkg != DevicePolicyController.GOOGLE_APP_PACKAGE &&
                pkg != DevicePolicyController.GALAXY_STORE_PACKAGE &&
                !exemptGemini
            ) {
                val controller = devicePolicyController
                    ?: DevicePolicyController(applicationContext).also { devicePolicyController = it }
                if (controller.isDeviceOwner() && !controller.isPackageAllowed(pkg)) {
                    Log.w(TAG, "Unauthorized window state changed: $pkg. Closing with Home and suspending.")
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    controller.suspendImmediatelyIfUnauthorized(pkg)
                    showActionNotAllowedToast(pkg)
                    return
                }
            }
        }

        // 0.65. Telegram / Nagram: close the global search screen
        if (TelegramSearchGuard.isTelegramPackage(pkg)) {
            blockTelegramGlobalSearch(event)
        }

        // 0.68. SPIN Safe Browser Guard: allow approved Study Sites, block all other domains
        if (SpinBrowserGuard.isSpinBrowser(pkg)) {
            inspectAndBlockSpinBrowser(event)
            return
        }

        // 0.7. Smart In-App Browser & Embedded WebView Guard (Option A)
        if (inspectAndBlockInAppBrowser(event, pkg, eventClassName)) {
            return
        }

        // 1. Samsung Galaxy Store Guard
        if (pkg == DevicePolicyController.GALAXY_STORE_PACKAGE) {
            inspectStoreOrInstallerEvent(event)
            return
        }

        // 2. Google App & Lens / Search Guard (also lock Gemini inside Google App during Cooling-Off / Downtime)
        if (pkg == DevicePolicyController.GOOGLE_APP_PACKAGE) {
            val isCoolingOff = StudyCoolingOffManager.getInstance(applicationContext).isCoolingOffActive()
            val isDowntime = DowntimeManager.isDowntimeActive(applicationContext)
            if (isCoolingOff || isDowntime) {
                Log.w(TAG, "Lockout/Downtime active — blocking Google App / Gemini access.")
                performGlobalAction(GLOBAL_ACTION_HOME)
                mainHandler.post {
                    val geminiLockMsg = when {
                        DowntimeManager.isNightlyDowntimeActive() -> "Focus Guard: Gemini is locked during Nightly Downtime."
                        isDowntime -> "Focus Guard: Gemini is locked during High-Risk Hour Protection."
                        else -> "Focus Guard: Gemini is locked during Cooling-Off."
                    }
                    Toast.makeText(
                        applicationContext,
                        geminiLockMsg,
                        Toast.LENGTH_SHORT
                    ).show()
                }
                return
            }
            if (PolicyConfigRepository.cachedConfig.blockGoogleSearchLens) {
                handleGoogleAppEvent(event)
            }
            return
        }

        // 3. Package Installer Guard
        if (pkg.contains("packageinstaller", ignoreCase = true)) {
            inspectStoreOrInstallerEvent(event)
            return
        }

        // 4. Google Play Store Guard
        if (pkg == "com.android.vending") {
            inspectStoreOrInstallerEvent(event)
            return
        }

        // 5. WhatsApp Updates / Status & Channels Guard (Chats, Communities & Calls stay open)
        if (!PolicyConfigRepository.cachedConfig.blockWhatsAppChannels) {
            return
        }
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") {
            return
        }

        val eventClass = event.className?.toString() ?: ""
        val root = rootInActiveWindow
        if (isUpdatesOrStatusTabActive(root, eventClass)) {
            val now = System.currentTimeMillis()
            if (now - lastUpdatesBackTimestamp > DEBOUNCE_MILLIS) {
                lastUpdatesBackTimestamp = now
                handleUpdatesAccessDetected(root)
            }
        }
    }

    private fun isInsideNormalChatConversation(rootNode: AccessibilityNodeInfo): Boolean {
        for (inputId in CHAT_INPUT_VIEW_IDS) {
            val nodes = rootNode.findAccessibilityNodeInfosByViewId(inputId)
            if (!nodes.isNullOrEmpty() && nodes.any { it.isVisibleToUser }) {
                return true
            }
        }
        return false
    }

    private fun isUpdatesOrStatusTabActive(
        rootNode: AccessibilityNodeInfo?,
        eventClassName: String
    ): Boolean {
        // 1. Check dedicated Status / Newsletter activity class names
        if (eventClassName.isNotBlank() &&
            UPDATES_ACTIVITY_CLASSES.any { eventClassName.contains(it, ignoreCase = true) }
        ) {
            return true
        }

        if (rootNode == null) return false

        // 2. Check dedicated Updates / Status / Channels screen containers
        for (viewId in UPDATES_SCREEN_VIEW_IDS) {
            val matchingNodes = rootNode.findAccessibilityNodeInfosByViewId(viewId)
            if (!matchingNodes.isNullOrEmpty()) {
                for (node in matchingNodes) {
                    if (node.isVisibleToUser) {
                        return true
                    }
                }
            }
        }

        // 3. Check Updates / Status tab view IDs (must be visible and selected)
        for (viewId in UPDATES_TAB_VIEW_IDS) {
            val matchingNodes = rootNode.findAccessibilityNodeInfosByViewId(viewId)
            if (!matchingNodes.isNullOrEmpty()) {
                for (node in matchingNodes) {
                    val isSelected = node.isSelected || try {
                        node.parent?.isSelected == true
                    } catch (_: Exception) {
                        false
                    }
                    if (node.isVisibleToUser && isSelected) {
                        return true
                    }
                }
            }
        }

        // Avoid false positives from chat message text when inside an open chat conversation
        if (isInsideNormalChatConversation(rootNode)) {
            return false
        }

        // 4. Check explicit Updates / Status / Channels screen phrases
        for (phrase in UPDATES_SCREEN_PHRASES) {
            val textNodes = rootNode.findAccessibilityNodeInfosByText(phrase)
            if (!textNodes.isNullOrEmpty()) {
                for (node in textNodes) {
                    if (!node.isVisibleToUser) continue
                    val text = node.text?.toString()?.lowercase(Locale.ROOT) ?: ""
                    val desc = node.contentDescription?.toString()?.lowercase(Locale.ROOT) ?: ""
                    if (text.contains(phrase) || desc.contains(phrase)) {
                        return true
                    }
                }
            }
        }

        // 5. Check "Updates" / "Status" header or selected bottom tab while ignoring unselected bottom nav tab
        val screenHeight = try {
            resources.displayMetrics.heightPixels
        } catch (_: Exception) {
            0
        }
        val rect = Rect()
        for (label in UPDATES_HEADER_LABELS) {
            val labelNodes = rootNode.findAccessibilityNodeInfosByText(label)
            if (labelNodes.isNullOrEmpty()) continue
            for (node in labelNodes) {
                if (!node.isVisibleToUser) continue
                val text = node.text?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                if (text != label && desc != label) continue

                val isSelected = node.isSelected || try {
                    node.parent?.isSelected == true
                } catch (_: Exception) {
                    false
                }
                if (isSelected) return true

                val viewId = node.viewIdResourceName?.lowercase(Locale.ROOT) ?: ""
                val parentViewId = try {
                    node.parent?.viewIdResourceName?.lowercase(Locale.ROOT) ?: ""
                } catch (_: Exception) {
                    ""
                }

                val isBottomNavTab = viewId.contains("tab") ||
                    viewId.contains("navigation") ||
                    viewId.contains("bottom") ||
                    parentViewId.contains("tab") ||
                    parentViewId.contains("navigation") ||
                    parentViewId.contains("bottom")
                if (isBottomNavTab) continue

                val isExplicitHeader = node.isHeading ||
                    viewId.contains("header") ||
                    viewId.contains("toolbar") ||
                    viewId.contains("title")

                node.getBoundsInScreen(rect)
                val isInTopHeaderArea = screenHeight > 0 &&
                    rect.top >= 0 &&
                    rect.bottom > rect.top &&
                    rect.top <= screenHeight / 4

                if (isExplicitHeader || (text == label && isInTopHeaderArea)) {
                    return true
                }
            }
        }

        return false
    }

    private fun tryClickChatsTab(rootNode: AccessibilityNodeInfo?): Boolean {
        if (rootNode == null) return false
        for (viewId in CHATS_TAB_VIEW_IDS) {
            val nodes = rootNode.findAccessibilityNodeInfosByViewId(viewId)
            if (nodes.isNullOrEmpty()) continue
            for (node in nodes) {
                if (!node.isVisibleToUser) continue
                if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                val parent = try { node.parent } catch (_: Exception) { null }
                if (parent != null && parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
        }
        val screenHeight = try { resources.displayMetrics.heightPixels } catch (_: Exception) { 0 }
        val rect = Rect()
        for (chatLabel in listOf("chats", "চ্যাট")) {
            val nodes = rootNode.findAccessibilityNodeInfosByText(chatLabel)
            if (nodes.isNullOrEmpty()) continue
            for (node in nodes) {
                if (!node.isVisibleToUser) continue
                val text = node.text?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                if (text != chatLabel && desc != chatLabel) continue
                node.getBoundsInScreen(rect)
                val isInBottomNav = screenHeight > 0 && rect.top >= (screenHeight * 3) / 4
                if (!isInBottomNav) continue
                if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                val parent = try { node.parent } catch (_: Exception) { null }
                if (parent != null && parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
        }
        return false
    }

    private fun handleUpdatesAccessDetected(rootNode: AccessibilityNodeInfo?) {
        Log.w(TAG, "Access to WhatsApp Updates/Status detected. Redirecting back to Chats.")
        val switchedToChats = tryClickChatsTab(rootNode)
        if (!switchedToChats) {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
        mainHandler.post {
            Toast.makeText(
                applicationContext,
                "Focus Guard: WhatsApp Updates & Status is restricted",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun showActionNotAllowedToast(packageName: String) {
        val now = System.currentTimeMillis()
        if (now - lastActionNotAllowedToastTime < 2500L) return
        lastActionNotAllowedToastTime = now
        mainHandler.post {
            try {
                val appLabel = try {
                    val appInfo = packageManager.getApplicationInfo(packageName, 0)
                    packageManager.getApplicationLabel(appInfo).toString()
                } catch (_: Exception) {
                    packageName
                }
                Toast.makeText(
                    applicationContext,
                    "Focus Guard: '$appLabel' is not allowed and has been locked.",
                    Toast.LENGTH_SHORT
                ).show()
            } catch (_: Exception) {}
        }
    }

    private fun inspectAndBlockInAppBrowser(
        event: AccessibilityEvent,
        pkg: String,
        eventClassName: String?
    ): Boolean {
        val relevantEvent = when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> true
            else -> false
        }
        if (!relevantEvent) return false
        if (InAppBrowserGuard.isExemptPackage(pkg)) return false
        if (isTransientSystemOrImeWindow(event, pkg)) return false

        // Fast path: Activity / window class name alone indicates an in-app browser or Custom Tab
        val fastResult = InAppBrowserGuard.evaluate(
            packageName = pkg,
            activityOrWindowClassName = eventClassName,
            hasWebViewNode = false
        )
        val result = if (fastResult.shouldBlock) {
            fastResult
        } else {
            val nowMs = System.currentTimeMillis()
            val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            if (!isWindowChange && pkg == lastInAppBrowserScanPkg && nowMs - lastInAppBrowserScanTime < 600L) {
                return false
            }
            lastInAppBrowserScanTime = nowMs
            lastInAppBrowserScanPkg = pkg

            val root = rootInActiveWindow ?: return false
            val rootPkg = root.packageName?.toString()
            if (!rootPkg.isNullOrBlank() && rootPkg != pkg && InAppBrowserGuard.isExemptPackage(rootPkg)) {
                return false
            }

            val isStrictPkg = InAppBrowserGuard.STRICT_WEBVIEW_BLOCK_PACKAGES.contains(pkg)
            var hasWebView = false
            val viewIds = mutableListOf<String>()
            val texts = mutableListOf<String>()
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            val maxNodes = 80

            while (queue.isNotEmpty() && visited < maxNodes) {
                val node = queue.removeFirst()
                visited++

                val cls = node.className?.toString()
                if (!hasWebView && InAppBrowserGuard.isWebViewNodeClass(cls)) {
                    hasWebView = true
                    if (isStrictPkg) {
                        break
                    }
                }
                if (!isStrictPkg) {
                    node.viewIdResourceName?.let { id ->
                        if (id.isNotBlank()) viewIds.add(id)
                    }
                    node.text?.toString()?.let { t ->
                        if (t.isNotBlank() && t.length <= 80) texts.add(t)
                    }
                    node.contentDescription?.toString()?.let { d ->
                        if (d.isNotBlank() && d.length <= 80) texts.add(d)
                    }
                }

                if (queue.size + visited < maxNodes) {
                    val childCount = node.childCount
                    for (i in 0 until childCount) {
                        if (queue.size + visited >= maxNodes) break
                        node.getChild(i)?.let { child ->
                            queue.add(child)
                        }
                    }
                }
            }

            InAppBrowserGuard.evaluate(
                packageName = pkg,
                activityOrWindowClassName = eventClassName,
                hasWebViewNode = hasWebView,
                viewIds = viewIds,
                textsAndDescriptions = texts
            )
        }

        if (!result.shouldBlock) return false

        val now = System.currentTimeMillis()
        if (now - lastInAppBrowserBlockTime < 700L) {
            return true
        }
        lastInAppBrowserBlockTime = now

        Log.w(TAG, "Blocking in-app browser: ${result.reason}")
        if (now - lastInAppBrowserBackTime < 1600L) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        } else {
            lastInAppBrowserBackTime = now
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        if (now - lastInAppBrowserToastTime > 2000L) {
            lastInAppBrowserToastTime = now
            mainHandler.post {
                Toast.makeText(
                    applicationContext,
                    "Focus Guard: In-app browsers are blocked.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        return true
    }

    private fun getCachedAllowedStudyHosts(): Set<String> {
        val now = System.currentTimeMillis()
        if (cachedStudyHosts.isEmpty() || now - lastStudyHostsRefreshTime > 5_000L) {
            lastStudyHostsRefreshTime = now
            cachedStudyHosts = try {
                StudyWebsiteRegistry(applicationContext).getAllowedHosts()
            } catch (_: Exception) {
                cachedStudyHosts
            }
        }
        return cachedStudyHosts
    }

    private fun inspectAndBlockSpinBrowser(event: AccessibilityEvent) {
        val relevant = when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> true
            else -> false
        }
        if (!relevant) return

        val now = System.currentTimeMillis()
        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowChange && now - lastSpinScanTime < 500L) {
            return
        }
        lastSpinScanTime = now

        val root = rootInActiveWindow ?: return
        val urlTexts = mutableListOf<String>()

        // Fast targeted lookup for Fenix / SPIN URL bar view IDs
        for (viewId in SpinBrowserGuard.URL_BAR_VIEW_IDS) {
            val nodes = try {
                root.findAccessibilityNodeInfosByViewId(viewId)
            } catch (_: Exception) {
                null
            }
            if (!nodes.isNullOrEmpty()) {
                for (node in nodes) {
                    val text = try { node.text?.toString() } catch (_: Exception) { null }
                    if (!text.isNullOrBlank()) {
                        urlTexts.add(text)
                    }
                }
            }
        }

        // Bounded fallback scan of top nodes if view IDs differ on this SPIN version
        if (urlTexts.isEmpty()) {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            val maxNodes = 40
            while (queue.isNotEmpty() && visited < maxNodes) {
                val node = queue.removeFirst()
                visited++
                val viewId = try { node.viewIdResourceName?.lowercase(Locale.ROOT) ?: "" } catch (_: Exception) { "" }
                if (viewId.contains("url") || viewId.contains("toolbar") || viewId.contains("address")) {
                    val t = try { node.text?.toString() } catch (_: Exception) { null }
                    if (!t.isNullOrBlank() && t.length <= 200) {
                        urlTexts.add(t)
                    }
                }
                if (queue.size + visited < maxNodes) {
                    val count = node.childCount
                    for (i in 0 until count) {
                        if (queue.size + visited >= maxNodes) break
                        node.getChild(i)?.let { queue.add(it) }
                    }
                }
            }
        }

        if (urlTexts.isEmpty()) return

        val result = SpinBrowserGuard.shouldBlockScreen(urlTexts, getCachedAllowedStudyHosts())
        if (!result.shouldBlock) return

        if (now - lastSpinBlockTime < 700L) return
        lastSpinBlockTime = now

        Log.w(TAG, "SPIN Browser guard blocked: ${result.reason}")
        if (now - lastSpinBackTime < 1600L) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        } else {
            lastSpinBackTime = now
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        if (now - lastSpinToastTime > 2000L) {
            lastSpinToastTime = now
            val hostLabel = result.blockedHost ?: "this site"
            mainHandler.post {
                Toast.makeText(
                    applicationContext,
                    "Focus Guard: '$hostLabel' is blocked. Only allowed study sites are permitted in SPIN Browser.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private var lastTelegramScan = 0L
    private var lastTelegramBack = 0L
    private val telegramSearchCheck = Runnable { closeTelegramGlobalSearchIfOpen() }

    private fun blockTelegramGlobalSearch(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED
        ) return
        // Telegram emits many events; scan at most every 250 ms, plus once after they settle.
        mainHandler.removeCallbacks(telegramSearchCheck)
        mainHandler.postDelayed(telegramSearchCheck, 300L)
        val now = System.currentTimeMillis()
        if (now - lastTelegramScan >= 250L) {
            lastTelegramScan = now
            closeTelegramGlobalSearchIfOpen()
        }
    }

    private fun closeTelegramGlobalSearchIfOpen() {
        val root = rootInActiveWindow ?: return
        if (!TelegramSearchGuard.isTelegramPackage(root.packageName?.toString() ?: return)) return
        if (!TelegramSearchGuard.isGlobalSearchScreen(TelegramSearchGuard.visibleLabels(root))) return
        val now = System.currentTimeMillis()
        if (now - lastTelegramBack < 700L) return
        lastTelegramBack = now
        performGlobalAction(GLOBAL_ACTION_BACK)
        Toast.makeText(applicationContext, "Focus Guard: Telegram global search is blocked.", Toast.LENGTH_SHORT).show()
    }

    private fun handleGoogleAppEvent(event: AccessibilityEvent) {
        val className = event.className?.toString() ?: ""

        // 1. Google Lens / Circle to Search (Omnient) / Visual Search - STRICTLY BLOCKED
        if (isLensOrVisualSearch(className)) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            val now = System.currentTimeMillis()
            if (now - lastBlockTimestamp > DEBOUNCE_MILLIS) {
                lastBlockTimestamp = now
                mainHandler.post {
                    Toast.makeText(
                        applicationContext,
                        "Action not allowed: Google Lens is restricted",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            return
        }

        // 2. Standalone Google App / Search / Discover / Feed - STRICTLY BLOCKED
        if (isGoogleSearchOrDiscover(className)) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            val now = System.currentTimeMillis()
            if (now - lastBlockTimestamp > DEBOUNCE_MILLIS) {
                lastBlockTimestamp = now
                mainHandler.post {
                    Toast.makeText(
                        applicationContext,
                        "Action not allowed: Google Search is restricted",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    private val samsungSystemComponents = setOf(
        "samsung pass",
        "samsung wallet",
        "samsung pay",
        "samsung keyboard",
        "one ui",
        "device care",
        "always on display",
        "good lock",
        "knox",
        "samsung account",
        "smart switch",
        "voice recorder",
        "samsung capture",
        "samsung gallery",
        "samsung camera",
        "samsung clock",
        "samsung calendar",
        "bixby",
        "soundalive"
    )

    private fun inspectStoreOrInstallerEvent(event: AccessibilityEvent) {
        inspectStoreOrInstallerEventInternal(event)
    }

    private fun inspectStoreOrInstallerEventInternal(event: AccessibilityEvent) {
        val rootNode = rootInActiveWindow ?: return
        try {
            val isClick = event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
            val isWindowState = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED

            if (!isClick && !isWindowState) {
                return
            }

            val clickedNode = try { event.source } catch (_: Exception) { null }
            val parentNode = try { clickedNode?.parent } catch (_: Exception) { null }

            val clickedSelfText = buildString {
                event.text?.forEach { append(it).append(" ") }
                event.contentDescription?.let { append(it).append(" ") }
                clickedNode?.text?.let { append(it).append(" ") }
                clickedNode?.contentDescription?.let { append(it).append(" ") }
            }.trim().lowercase(Locale.ROOT)

            val eventText = buildString {
                append(clickedSelfText).append(" ")
                parentNode?.text?.let { append(it).append(" ") }
                parentNode?.contentDescription?.let { append(it).append(" ") }
            }.trim().lowercase(Locale.ROOT)

            var childHasInstall = false
            if (clickedNode != null && isClick) {
                for (i in 0 until clickedNode.childCount) {
                    val child = clickedNode.getChild(i) ?: continue
                    val cText = ((child.text?.toString() ?: "") + " " + (child.contentDescription?.toString() ?: "")).lowercase(Locale.ROOT)
                    if ((cText.contains("install") || cText.contains("ইনস্টল") || cText.contains("download") || cText.contains("ডাউনলোড") || cText == "get") &&
                        !cText.contains("uninstall") && !cText.contains("আনইনস্টল")
                    ) {
                        childHasInstall = true
                        break
                    }
                }
            }

            val isInstallAction = (eventText.contains("install") && !eventText.contains("uninstall")) ||
                (eventText.contains("ইনস্টল") && !eventText.contains("আনইনস্টল")) ||
                eventText.contains("download") ||
                eventText.contains("ডাউনলোড") ||
                eventText == "get" ||
                eventText.startsWith("get ") ||
                childHasInstall

            val clickedSelfHasInstall = (clickedSelfText.contains("install") && !clickedSelfText.contains("uninstall")) ||
                (clickedSelfText.contains("ইনস্টল") && !clickedSelfText.contains("আনইনস্টল")) ||
                clickedSelfText.contains("download") ||
                clickedSelfText.contains("ডাউনলোড") ||
                clickedSelfText == "get" ||
                clickedSelfText.startsWith("get ") ||
                childHasInstall

            val isCancelOnly = (eventText.contains("cancel") || eventText.contains("বাতিল")) &&
                (!isInstallAction || (isClick && (clickedSelfText.contains("cancel") || clickedSelfText.contains("বাতিল")) && !clickedSelfHasInstall))

            val isUpdateOrSafeAction = eventText.contains("update") ||
                eventText.contains("আপডেট") ||
                eventText.contains("open") ||
                eventText.contains("খুলুন") ||
                eventText.contains("retry") ||
                eventText.contains("চেষ্টা করুন") ||
                eventText.contains("continue") ||
                eventText.contains("চালিয়ে যান") ||
                isCancelOnly ||
                eventText.contains("uninstall") ||
                eventText.contains("আনইনস্টল")

            if (isUpdateOrSafeAction) {
                return
            }

            if (isClick && !isInstallAction) {
                return
            }

            if (isInstallAction) {
                val isAllowed = isAllowedStoreItem(rootNode, clickedNode)
                if (!isAllowed) {
                    val now = System.currentTimeMillis()
                    if (now - lastBlockTimestamp > DEBOUNCE_MILLIS) {
                        lastBlockTimestamp = now
                        Log.w(TAG, "Blocked unauthorized app installation in ${event.packageName}: $eventText")
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        mainHandler.post {
                            Toast.makeText(
                                applicationContext,
                                "Focus Guard: Installing new apps is restricted. Only approved apps and system updates are permitted.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error inspecting store or installer event", e)
        }
    }

    private fun isAllowedStoreItem(rootNode: AccessibilityNodeInfo, clickedNode: AccessibilityNodeInfo?): Boolean {
        val textNodes = mutableListOf<String>()
        collectTextNodes(rootNode, textNodes)
        val combinedText = textNodes.joinToString(" ").lowercase(Locale.ROOT)

        if (combinedText.contains("update all") ||
            combinedText.contains("সব আপডেট") ||
            combinedText.contains("do you want to update this app") ||
            combinedText.contains("এই অ্যাপটি আপডেট করতে চান")
        ) {
            return true
        }

        val candidateTitles = mutableListOf<String>()

        if (clickedNode != null) {
            val parent = clickedNode.parent
            if (parent != null) {
                for (i in 0 until parent.childCount) {
                    val sibling = parent.getChild(i) ?: continue
                    val sibText = sibling.text?.toString()?.trim() ?: continue
                    if (sibText.length >= 3 && !isStoreActionOrChrome(sibText)) {
                        candidateTitles.add(sibText)
                    }
                }
            }
        }

        val nonChrome = textNodes.filter { text ->
            val t = text.trim()
            t.length >= 3 && !isStoreActionOrChrome(t)
        }
        for (item in nonChrome.take(2)) {
            if (!candidateTitles.contains(item)) {
                candidateTitles.add(item)
            }
        }

        if (candidateTitles.isEmpty()) {
            return false
        }

        val approvedRegistry = ApprovedAppRegistry(applicationContext)
        val approvedEntries = approvedRegistry.loadRegistry().values

        for (candidate in candidateTitles) {
            val cLower = candidate.lowercase(Locale.ROOT).trim()

            val matchesApproved = approvedEntries.any { entry ->
                val appTitle = entry.displayName.trim().lowercase(Locale.ROOT)
                if (appTitle.length < 3) return@any false
                cLower == appTitle ||
                    cLower.startsWith("$appTitle ") ||
                    cLower.startsWith("$appTitle:") ||
                    appTitle.startsWith("$cLower ") ||
                    (appTitle.length >= 5 && cLower.contains(appTitle))
            }
            if (matchesApproved) return true

            val matchesSamsung = samsungSystemComponents.any { comp ->
                if (cLower.contains("samsung internet")) return@any false
                cLower == comp || cLower.startsWith("$comp ") || comp.startsWith("$cLower ")
            }
            if (matchesSamsung) return true
        }

        return false
    }

    private fun isStoreActionOrChrome(text: String): Boolean {
        val t = text.lowercase(Locale.ROOT).trim()
        return t.contains("google play") ||
            t.contains("search") ||
            t.contains("অনুসন্ধান") ||
            t.contains("install") ||
            t.contains("ইনস্টল") ||
            t.contains("update") ||
            t.contains("আপডেট") ||
            t.contains("open") ||
            t.contains("খুলুন") ||
            t.contains("uninstall") ||
            t.contains("আনইনস্টল") ||
            t.contains("contains ads") ||
            t.contains("in-app purchase") ||
            t.contains("বিজ্ঞাপন রয়েছে") ||
            t.contains("sponsored") ||
            t.contains("বিজ্ঞাপন") ||
            t.contains("editor's choice") ||
            t.contains("editors' choice") ||
            t.contains("ad •") ||
            t.startsWith("ad ") ||
            t == "ad" ||
            t.contains("rated for") ||
            t.contains("verified by") ||
            t.contains("reviews") ||
            t.contains("রিভিউ") ||
            t.contains("downloads") ||
            t.contains("ডাউনলোড") ||
            t.contains("similar apps") ||
            t.contains("suggested for you") ||
            t.contains("you might also like") ||
            t.contains("top charts") ||
            t.contains("manage apps") ||
            t.contains("works on your device") ||
            t.contains("galaxy a35") ||
            t.contains("android")
    }

    private fun collectTextNodes(node: AccessibilityNodeInfo, results: MutableList<String>, maxNodes: Int = 200) {
        if (results.size >= maxNodes) return
        val text = node.text?.toString()
        if (!text.isNullOrBlank()) {
            results.add(text)
        }
        val count = node.childCount
        for (i in 0 until count) {
            if (results.size >= maxNodes) break
            val child = node.getChild(i) ?: continue
            collectTextNodes(child, results, maxNodes)
        }
    }

    private fun collectEditableNodes(
        node: AccessibilityNodeInfo,
        results: MutableList<AccessibilityNodeInfo>,
        maxNodes: Int = 200,
        maxDepth: Int = 25,
        currentDepth: Int = 0,
        visitedCount: IntArray = intArrayOf(0)
    ) {
        if (currentDepth > maxDepth || visitedCount[0] >= maxNodes || results.size >= maxNodes) return
        visitedCount[0]++
        if (node.isEditable) {
            results.add(node)
        }
        val count = node.childCount
        for (i in 0 until count) {
            if (visitedCount[0] >= maxNodes || results.size >= maxNodes) break
            val child = node.getChild(i) ?: continue
            collectEditableNodes(child, results, maxNodes, maxDepth, currentDepth + 1, visitedCount)
        }
    }

    private var pendingHeldText: String? = null
    private val settledTextCheck = Runnable {
        pendingHeldText = null
        try {
            inspectTextForExplicitContent(null)
        } catch (e: Exception) {
            Log.w(TAG, "Settled text check failed: ${e.message}")
        }
    }

    /** Re-checks a held-back word once typing has paused. */
    private fun scheduleSettledCheck(text: String) {
        if (text == pendingHeldText) return
        pendingHeldText = text
        mainHandler.removeCallbacks(settledTextCheck)
        mainHandler.postDelayed(settledTextCheck, 2000L)
    }

    private fun cancelSettledCheck() {
        pendingHeldText = null
        mainHandler.removeCallbacks(settledTextCheck)
    }

    /**
     * Quran & Islamic study apps display legitimate Tafsir/translations whose static text
     * must never trigger explicit-input BACK presses or Cooling-Off strikes.
     * Actual typing inside editable search fields in these apps is still filtered.
     */
    private val quranAndIslamicReadPackages = setOf(
        "com.greentech.quran",
        "com.quran.labs.androidquran",
        "com.ihadis.ihadis",
        "com.hadithbd",
        "com.tos.namajtime",
        "com.muslimbangla"
    )

    /** [event] is null for the delayed check after typing has paused. */
    private fun inspectTextForExplicitContent(event: AccessibilityEvent?) {
        if (!PolicyConfigRepository.cachedConfig.inputFilterEnabled) return
        val sourcePackage = event?.packageName?.toString()
            ?: rootInActiveWindow?.packageName?.toString()
        if (sourcePackage == applicationContext.packageName && isFilterEntryDialogActive()) {
            return
        }

        // For Quran & Islamic study apps, ignore non-editable reading text so reading
        // Surah/Tafsir/Dictionary never triggers false-positive GLOBAL_ACTION_BACK.
        if (sourcePackage != null && sourcePackage in quranAndIslamicReadPackages) {
            val isTypingEvent = event != null && (
                event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
                    event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
                )
            val isEditableSource = try { event?.source?.isEditable == true } catch (_: Exception) { false }
            if (!isTypingEvent && !isEditableSource) {
                return
            }
        }

        val candidateTexts = mutableListOf<String>()

        // 1. Text from event itself (zero IPC overhead)
        event?.text?.forEach { charSeq ->
            val str = charSeq?.toString()
            if (!str.isNullOrBlank()) candidateTexts.add(str)
        }

        // 2. Text from event source (single IPC call)
        val sourceNode = try { event?.source } catch (_: Exception) { null }
        val sourceText = try { sourceNode?.text?.toString() } catch (_: Exception) { null }
        if (!sourceText.isNullOrBlank()) candidateTexts.add(sourceText)

        // Text that is being typed gets the lenient check; static screen text gets the full one.
        val typing = event != null && (
            event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED ||
                sourceNode?.isEditable == true
            )

        // Fast check: did event or source text contain an explicit hit?
        var detectedHit: String? = null
        for (candidate in candidateTexts) {
            val hit = FocusInputFilter.explicitHit(candidate, typing)
            if (hit != null) {
                detectedHit = hit
                break
            }
        }

        // 3. If no hit yet, check focused input node
        var rootNode: AccessibilityNodeInfo? = null
        var focusedInput: AccessibilityNodeInfo? = null
        if (detectedHit == null) {
            rootNode = rootInActiveWindow
            focusedInput = rootNode?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            val focusedText = try { focusedInput?.text?.toString() } catch (_: Exception) { null }
            if (!focusedText.isNullOrBlank() && !candidateTexts.contains(focusedText)) {
                candidateTexts.add(focusedText)
                detectedHit = FocusInputFilter.explicitHit(focusedText, event != null)
            }
        }

        if (detectedHit == null) {
            val held = candidateTexts.firstOrNull { FocusInputFilter.explicitHit(it) != null }
            if (held != null) scheduleSettledCheck(held) else cancelSettledCheck()
            return
        }
        cancelSettledCheck()
        val explicitHit: String = detectedHit

        val now = System.currentTimeMillis()
        val isDebouncedRepeat = now - lastExplicitDetectionTime < 1500L && explicitHit == lastExplicitHitWord
        if (!isDebouncedRepeat) {
            lastExplicitDetectionTime = now
            lastExplicitHitWord = explicitHit
        }

        Log.w(TAG, "EXPLICIT INPUT DETECTED on device in $sourcePackage: '$explicitHit'")

        // 1. Immediately wipe the explicit text ONLY from editable/focused nodes containing the violation
        val clearArgs = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
        }

        if (rootNode == null) {
            rootNode = rootInActiveWindow
        }
        if (focusedInput == null) {
            focusedInput = rootNode?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        }

        val targetsToClear = mutableListOf<AccessibilityNodeInfo>()
        focusedInput?.let {
            val fText = try { it.text?.toString() ?: "" } catch (_: Exception) { "" }
            if (FocusInputFilter.explicitHit(fText) != null) {
                targetsToClear.add(it)
            }
        }
        sourceNode?.let {
            if (it.isEditable) {
                val sText = try { it.text?.toString() ?: "" } catch (_: Exception) { "" }
                if (FocusInputFilter.explicitHit(sText) != null) {
                    targetsToClear.add(it)
                }
            }
        }

        val editableNodes = mutableListOf<AccessibilityNodeInfo>()
        if (rootNode != null) {
            collectEditableNodes(rootNode, editableNodes)
            for (node in editableNodes) {
                val nodeText = try { node.text?.toString() ?: "" } catch (_: Exception) { "" }
                if (FocusInputFilter.explicitHit(nodeText) != null) {
                    targetsToClear.add(node)
                }
            }
        }

        if (targetsToClear.isEmpty() && focusedInput != null) {
            val fText = try { focusedInput.text?.toString() ?: "" } catch (_: Exception) { "" }
            if (FocusInputFilter.explicitHit(fText) != null) {
                targetsToClear.add(focusedInput)
            }
        }

        var clearedAny = false
        for (target in targetsToClear.distinct()) {
            try {
                if (target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, clearArgs)) {
                    clearedAny = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Could not clear text field: ${e.message}")
            }
        }

        if (isDebouncedRepeat) return

        val hadEditableHit = targetsToClear.isNotEmpty() ||
            (try { focusedInput?.isEditable == true } catch (_: Exception) { false }) ||
            (try { sourceNode?.isEditable == true } catch (_: Exception) { false })
        if (!hadEditableHit) {
            // Never press BACK or record a strike for non-editable static screen content.
            return
        }
        if (!clearedAny) {
            if (sourcePackage != null && sourcePackage in quranAndIslamicReadPackages) {
                return
            }
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        // 2. Record violation in StudyCoolingOffManager
        val coolingOff = StudyCoolingOffManager.getInstance(applicationContext)
        when (val eventResult = coolingOff.recordViolation(explicitHit)) {
            is CoolingOffEvent.Warning -> {
                Log.w(TAG, "Explicit input '$explicitHit' wiped silently. Violation count: ${eventResult.currentAttempts}/10")
            }
            is CoolingOffEvent.Triggered -> {
                mainHandler.post {
                    Toast.makeText(
                        applicationContext,
                        "Focus Guard: 1-hour cooling-off mode activated due to repeated blocked inputs.",
                        Toast.LENGTH_LONG
                    ).show()
                }

                try {
                    val intent = Intent(applicationContext, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                        putExtra("COOLING_OFF_TRIGGERED", true)
                    }
                    startActivity(intent)
                } catch (e: Exception) {
                    Log.e(TAG, "Error launching cooling-off screen: ${e.message}")
                }
            }
        }
    }

    private fun tryClickCancelOnTamperDialog(rootNode: AccessibilityNodeInfo?) {
        if (rootNode == null) return
        for (label in listOf("Cancel", "বাতিল")) {
            val nodes = try {
                rootNode.findAccessibilityNodeInfosByText(label)
            } catch (_: Exception) {
                null
            }
            if (nodes.isNullOrEmpty()) continue
            for (node in nodes) {
                try {
                    if (!node.isVisibleToUser) continue
                    val t = node.text?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                    if (t != label.lowercase(Locale.ROOT)) continue
                    if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return
                    }
                    val parent = node.parent
                    if (parent != null && parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        return
                    }
                } catch (_: Exception) {}
            }
        }
    }

    private fun triggerSettingsTamperBlock(message: String, rootNode: AccessibilityNodeInfo? = null, recordPenalty: Boolean = false) {
        tryClickCancelOnTamperDialog(rootNode)
        val now = System.currentTimeMillis()
        if (now - lastSettingsTamperActionTime < SETTINGS_TAMPER_DEBOUNCE_MILLIS) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            return
        }
        lastSettingsTamperActionTime = now
        if (recordPenalty) {
            try {
                TamperPenaltyManager.getInstance(applicationContext).recordTamperAttempt("Turn off Accessibility dialog")
                DevicePolicyController(applicationContext).syncAccessibilityDependentApps(false)
            } catch (_: Exception) {}
        }
        AccessibilityServiceWatcher.ensureEnabledNow(applicationContext)
        performGlobalAction(GLOBAL_ACTION_HOME)
        mainHandler.post {
            AdminActionNotAllowedActivity.show(applicationContext, message)
        }
    }

    private fun handleSettingsAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: ""
        val eventClassName = event.className?.toString() ?: ""

        val root = try { rootInActiveWindow } catch (_: Exception) { null }
        val textList = mutableListOf<String>()
        if (root != null) {
            collectTextNodes(root, textList)
        } else {
            val sourceNode = try { event.source } catch (_: Exception) { null }
            if (sourceNode != null) {
                collectTextNodes(sourceNode, textList)
            }
        }
        event.text?.forEach { charSeq ->
            val str = charSeq?.toString()
            if (!str.isNullOrBlank()) textList.add(str)
        }
        event.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { textList.add(it) }

        if (root == null && textList.isEmpty() && eventClassName.isBlank()) {
            return
        }

        val combinedText = textList.joinToString(" ").lowercase(Locale.ROOT)

        val controller = devicePolicyController
            ?: DevicePolicyController(applicationContext).also { devicePolicyController = it }

        val isSettingsHomepage = combinedText.contains("device care") ||
            combinedText.contains("general management") ||
            combinedText.contains("ডিভাইস কেয়ার") ||
            combinedText.contains("ডিভাইস যত্ন") ||
            combinedText.contains("সাধারণ ব্যবস্থাপনা")

        // Samsung/Android Settings Search shows recent searches and suggestions (e.g., "Private DNS",
        // "Developer options", "Focus Guard") which otherwise trigger keyword-based tamper blocks.
        val isRestrictedActivityClass =
            eventClassName.contains("DeviceAdminAdd", ignoreCase = true) ||
                eventClassName.contains("DeviceAdminSettings", ignoreCase = true) ||
                eventClassName.contains("DevelopmentSettings", ignoreCase = true) ||
                eventClassName.contains("VpnSettings", ignoreCase = true) ||
                eventClassName.contains("PrivateDns", ignoreCase = true) ||
                eventClassName.contains("MasterClear", ignoreCase = true) ||
                eventClassName.contains("ResetDashboard", ignoreCase = true) ||
                eventClassName.contains("UserSettings", ignoreCase = true) ||
                eventClassName.contains("DateTimeSettings", ignoreCase = true) ||
                eventClassName.contains("SupervisionDashboardActivity", ignoreCase = true) ||
                eventClassName.contains("ParentalControl", ignoreCase = true)

        val isSettingsSearchScreen = !isRestrictedActivityClass && (
            pkg.contains("settings.intelligence", ignoreCase = true) ||
                eventClassName.contains("SearchActivity", ignoreCase = true) ||
                eventClassName.contains("SearchSettings", ignoreCase = true) ||
                eventClassName.contains("SettingsSearch", ignoreCase = true) ||
                combinedText.contains("recent searches") ||
                combinedText.contains("clear search history") ||
                combinedText.contains("search settings") ||
                combinedText.contains("সাম্প্রতিক অনুসন্ধান") ||
                combinedText.contains("অনুসন্ধানের ইতিহাস") ||
                combinedText.contains("সেটিংস খুঁজুন")
        )

        val skipKeywordScan = isSettingsHomepage || isSettingsSearchScreen

        // 1. Intercept attempts to access Parental Controls when blocked by policy (independent of lockAccessibilityService)
        val isParentalControlBlocked = try {
            controller.isParentalControlAccessBlocked()
        } catch (_: Exception) {
            false
        }

        if (isParentalControlBlocked) {
            val isSupervisionActivity =
                eventClassName.contains("SupervisionDashboardActivity", ignoreCase = true) ||
                    eventClassName.contains("ParentalControl", ignoreCase = true)

            val isParentalControlScreen = combinedText.contains("parental controls") ||
                combinedText.contains("parental control") ||
                combinedText.contains("অভিভাবকীয় নিয়ন্ত্রণ") ||
                combinedText.contains("অভিভাবকীয় নিয়ন্ত্রণ") ||
                isSupervisionActivity

            val isDashboardScreen = isSupervisionActivity ||
                (isParentalControlScreen && !skipKeywordScan)

            if (isDashboardScreen) {
                performGlobalAction(GLOBAL_ACTION_HOME)
                val now = System.currentTimeMillis()
                if (now - lastBlockTimestamp > DEBOUNCE_MILLIS) {
                    lastBlockTimestamp = now
                    mainHandler.post {
                        Toast.makeText(
                            applicationContext,
                            "Focus Guard: Parental Control access is restricted by device policy.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                return
            }
        }

        // Google Supervision hosts only need Parental Controls interception above unless Focus Guard is shown
        if (pkg == "com.google.android.gms" || pkg == "com.google.android.apps.wellbeing") {
            return
        }

        // Samsung Secure Folder bypass protection (governed by blockSecureFolder policy)
        if (pkg == DevicePolicyController.SECURE_FOLDER_PACKAGE) {
            if (PolicyConfigRepository.cachedConfig.blockSecureFolder) {
                triggerSettingsTamperBlock(
                    "Action not allowed. Secure Folder access is restricted by your device administrator."
                )
            }
            return
        }

        if (!PolicyConfigRepository.cachedConfig.lockAccessibilityService) {
            return
        }

        // 2. Focus Guard Accessibility / Permission / App Info Tamper Protection
        val hasFocusGuardOnScreen = combinedText.contains("focus guard") ||
            combinedText.contains("device input & safety guard") ||
            combinedText.contains(applicationContext.packageName.lowercase(Locale.ROOT))

        val isFocusGuardDetailOrToggleScreen = hasFocusGuardOnScreen && (
            combinedText.contains("device input & safety guard") ||
                combinedText.contains("use focus guard") ||
                combinedText.contains("focus guard shortcut") ||
                combinedText.contains("allow focus guard") ||
                combinedText.contains("provides system-wide real-time explicit")
        )

        val isToggleClickOnFocusGuard = if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && hasFocusGuardOnScreen) {
            val cls = eventClassName.lowercase(Locale.ROOT)
            val srcCls = try {
                event.source?.className?.toString()?.lowercase(Locale.ROOT) ?: ""
            } catch (_: Exception) {
                ""
            }
            val clickLabel = buildString {
                event.text?.forEach { append(it).append(" ") }
                event.contentDescription?.let { append(it).append(" ") }
            }.lowercase(Locale.ROOT)

            val isSwitchControl = cls.contains("switch") ||
                cls.contains("checkbox") ||
                cls.contains("compoundbutton") ||
                srcCls.contains("switch") ||
                srcCls.contains("checkbox") ||
                srcCls.contains("compoundbutton") ||
                try { event.source?.isCheckable == true } catch (_: Exception) { false }

            val isToggleRow = clickLabel.contains("on") ||
                clickLabel.contains("off") ||
                clickLabel.contains("চালু") ||
                clickLabel.contains("বন্ধ") ||
                clickLabel.contains("focus guard") ||
                clickLabel.contains("remove access") ||
                clickLabel.contains("অ্যাক্সেস সরান")

            isSwitchControl || isToggleRow
        } else {
            false
        }

        val isFocusGuardTamperScreen = hasFocusGuardOnScreen && (
            combinedText.contains("stop focus guard") ||
                combinedText.contains("turn off focus guard") ||
                combinedText.contains("focus guard বন্ধ") ||
                combinedText.contains("stop?") ||
                combinedText.contains("turn off?") ||
                combinedText.contains("remove access") ||
                combinedText.contains("revoke access") ||
                combinedText.contains("disable access") ||
                combinedText.contains("apps with accessibility") ||
                combinedText.contains("scanning apps") ||
                combinedText.contains("অ্যাক্সেস সরান") ||
                combinedText.contains("অ্যাক্সেস মুছুন") ||
                combinedText.contains("অনুমতি সরান")
        )

        val isFocusGuardAppInfoTamper = hasFocusGuardOnScreen && (
            combinedText.contains("force stop") ||
                combinedText.contains("জোর করে বন্ধ") ||
                combinedText.contains("clear data") ||
                combinedText.contains("ডেটা মুছুন") ||
                combinedText.contains("clear storage") ||
                combinedText.contains("স্টোরেজ মুছুন") ||
                combinedText.contains("uninstall") ||
                combinedText.contains("আনইনস্টল") ||
                combinedText.contains("disable") ||
                combinedText.contains("নিষ্ক্রিয়") ||
                combinedText.contains("নিষ্ক্রিয়")
        )

        if (isToggleClickOnFocusGuard || (!isSettingsSearchScreen && (isFocusGuardDetailOrToggleScreen || isFocusGuardTamperScreen || isFocusGuardAppInfoTamper))) {
            val penaltyMs = if (isFocusGuardTamperScreen) {
                TamperPenaltyManager.getInstance(applicationContext).getRemainingMillis()
            } else 0L
            val msg = if (penaltyMs > 0L) {
                "Action not allowed. SPIN, Telegram & Nagram locked for ${TamperPenaltyManager.formatRemaining(penaltyMs)}."
            } else {
                "Action not allowed. Focus Guard accessibility protection is locked by your device administrator."
            }
            triggerSettingsTamperBlock(
                message = msg,
                rootNode = root,
                recordPenalty = isFocusGuardTamperScreen
            )
            return
        }

        // 3. Critical System Tamper Screens inside Settings
        val isDeviceAdminScreen =
            eventClassName.contains("DeviceAdminAdd", ignoreCase = true) ||
                eventClassName.contains("DeviceAdminSettings", ignoreCase = true) ||
                (!skipKeywordScan && (
                    combinedText.contains("device admin app") ||
                        combinedText.contains("device administrators") ||
                        combinedText.contains("deactivate this device admin") ||
                        combinedText.contains("deactivate and uninstall") ||
                        combinedText.contains("ডিভাইস অ্যাডমিন")
                ))

        val isDeveloperOptionsScreen =
            eventClassName.contains("DevelopmentSettings", ignoreCase = true) ||
                (!skipKeywordScan && (
                    combinedText.contains("usb debugging") ||
                        combinedText.contains("oem unlocking") ||
                        combinedText.contains("wireless debugging") ||
                        combinedText.contains("ইউএসবি ডিবাগিং") ||
                        ((combinedText.contains("developer options") || combinedText.contains("ডেভেলপার অপশন")) &&
                            (combinedText.contains("debugging") ||
                                combinedText.contains("stay awake") ||
                                combinedText.contains("running services") ||
                                combinedText.contains("bug report") ||
                                combinedText.contains("mock location")))
                ))

        val isVpnOrPrivateDnsScreen =
            eventClassName.contains("VpnSettings", ignoreCase = true) ||
                eventClassName.contains("PrivateDns", ignoreCase = true) ||
                (!skipKeywordScan && (
                    combinedText.contains("private dns") ||
                        combinedText.contains("প্রাইভেট ডিএনএস") ||
                        combinedText.contains("add vpn") ||
                        combinedText.contains("vpn profile") ||
                        combinedText.contains("always-on vpn") ||
                        (combinedText.contains("vpn") && (
                            combinedText.contains("disconnect") ||
                                combinedText.contains("forget vpn") ||
                                combinedText.contains("edit vpn") ||
                                combinedText.contains("no vpn")
                        ))
                ))

        val isUsersOrResetScreen =
            eventClassName.contains("MasterClear", ignoreCase = true) ||
                eventClassName.contains("ResetDashboard", ignoreCase = true) ||
                eventClassName.contains("UserSettings", ignoreCase = true) ||
                (!skipKeywordScan && (
                    combinedText.contains("factory data reset") ||
                        combinedText.contains("factory reset") ||
                        combinedText.contains("erase all data") ||
                        combinedText.contains("reset all settings") ||
                        combinedText.contains("ফ্যাক্টরি ডেটা রিসেট") ||
                        combinedText.contains("সব ডেটা মুছুন") ||
                        combinedText.contains("add user") ||
                        combinedText.contains("add guest") ||
                        combinedText.contains("switch to guest") ||
                        combinedText.contains("multiple users") ||
                        combinedText.contains("একাধিক ব্যবহারকারী")
                ))

        val isDateTimeScreen =
            eventClassName.contains("DateTimeSettings", ignoreCase = true) ||
                (!skipKeywordScan && (
                    combinedText.contains("automatic date and time") ||
                        combinedText.contains("set time automatically") ||
                        combinedText.contains("set date") ||
                        combinedText.contains("set time") ||
                        combinedText.contains("select time zone") ||
                        combinedText.contains("স্বয়ংক্রিয় তারিখ ও সময়") ||
                        combinedText.contains("স্বয়ংক্রিয় তারিখ ও সময়")
                ))

        if (isDeviceAdminScreen || isDeveloperOptionsScreen || isVpnOrPrivateDnsScreen || isUsersOrResetScreen || isDateTimeScreen) {
            triggerSettingsTamperBlock(
                "Action not allowed. Modifying restricted system settings is locked by your device administrator."
            )
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "WhatsApp Community Accessibility Service interrupted.")
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(limitCheckRunnable)
        try {
            limitCheckExecutor.shutdown()
            if (!limitCheckExecutor.awaitTermination(200, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                limitCheckExecutor.shutdownNow()
            }
        } catch (_: Exception) {
            try { limitCheckExecutor.shutdownNow() } catch (_: Exception) {}
        }
        appUsageLimitManager?.onAppBackgrounded()
        AccessibilityServiceWatcher.startGlobal(applicationContext)
        try {
            DevicePolicyController(applicationContext).syncAccessibilityDependentApps(false)
        } catch (_: Exception) {}
        AccessibilityServiceWatcher.ensureEnabledNow(applicationContext)
        mainHandler.postDelayed({ AccessibilityServiceWatcher.ensureEnabledNow(applicationContext) }, 150L)
        mainHandler.postDelayed({ AccessibilityServiceWatcher.ensureEnabledNow(applicationContext) }, 500L)
        AccessibilityWatchdogService.scheduleAlarm(applicationContext)
        AccessibilityWatchdogService.start(applicationContext)
        super.onDestroy()
        Log.w(TAG, "WhatsApp Community Accessibility Service destroyed — instant multi-pass auto-restore triggered.")
    }
}

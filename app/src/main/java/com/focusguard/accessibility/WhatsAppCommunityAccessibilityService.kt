package com.focusguard.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import com.focusguard.ui.SleepTimeActivity
import com.focusguard.policy.DowntimeManager
import com.focusguard.study.filter.CoolingOffEvent
import com.focusguard.study.filter.CustomBlockedFilterRepository
import com.focusguard.study.filter.FocusInputFilter
import com.focusguard.study.filter.StudyCoolingOffManager
import com.focusguard.ui.MainActivity
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * System-wide Accessibility Service for Focus Guard:
 * 1. Global real-time explicit input filtering across all applications.
 * 2. Daily app screen time limits with OS-level suspension.
 * 3. Settings & accessibility tamper protection.
 * 4. WhatsApp Communities protection while keeping Chats & Calls functional.
 * 5. Restricting Google Search Widget / Discover / Google Lens while preserving Gemini.
 */
class WhatsAppCommunityAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastBlockTimestamp = 0L
    private var lastCommunityBackTimestamp = 0L
    private var lastExplicitDetectionTime = 0L
    private var lastExplicitHitWord: String? = null
    private var isGeminiActive = false
    private var accessibilityWatcher: AccessibilityServiceWatcher? = null
    private var devicePolicyController: DevicePolicyController? = null
    private var lastActionNotAllowedToastTime = 0L
    private var appUsageLimitManager: AppUsageLimitManager? = null
    private var lastDowntimeToastTime = 0L
    private var lastLimitToastTime = 0L

    private val limitCheckRunnable = object : Runnable {
        override fun run() {
            try {
                val manager = appUsageLimitManager
                if (manager != null) {
                    val activeWindowPkg = try {
                        rootInActiveWindow?.packageName?.toString()
                    } catch (_: Exception) {
                        null
                    }
                    val trackedPkg = activeWindowPkg?.let { resolveUsagePackage(it) }
                    if (trackedPkg != null) {
                        manager.ensureTrackingForeground(trackedPkg)
                    }
                    manager.flushOngoingUsage()
                    if (trackedPkg != null && manager.isPackageLimitExceeded(trackedPkg)) {
                        val appName = AppUsageLimitManager.getDisplayName(applicationContext, trackedPkg)
                        Log.w(TAG, "Limit reached during active session for $activeWindowPkg -> $trackedPkg ($appName). OS-suspending.")
                        val controller = devicePolicyController
                            ?: DevicePolicyController(applicationContext).also { devicePolicyController = it }
                        controller.suspendPackageForDailyLimit(trackedPkg)
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        mainHandler.post {
                            Toast.makeText(
                                applicationContext,
                                "Focus Guard: Today's time limit for '$appName' has been reached.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } else if (activeWindowPkg != null &&
                        DowntimeManager.isDowntimeActive() &&
                        shouldBlockForDowntime(activeWindowPkg)
                    ) {
                        SleepTimeActivity.launch(this@WhatsAppCommunityAccessibilityService, activeWindowPkg)
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Limit check ticker notice: ${e.message}")
            }
            mainHandler.postDelayed(this, 10000L)
        }
    }

    private fun resolveUsagePackage(pkg: String): String {
        return if (pkg == DevicePolicyController.GOOGLE_APP_PACKAGE) {
            DevicePolicyController.GEMINI_BARD_PACKAGE
        } else {
            pkg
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

        private val COMMUNITY_TAB_VIEW_IDS = listOf(
            "com.whatsapp:id/community_tab",
            "com.whatsapp:id/tab_community",
            "com.whatsapp:id/community_navigation_item"
        )

        private val COMMUNITY_SCREEN_VIEW_IDS = listOf(
            "com.whatsapp:id/community_home_container",
            "com.whatsapp:id/communities_header"
        )

        private val COMMUNITY_SCREEN_PHRASES = listOf(
            "new community",
            "start a community",
            "community home",
            "stay connected with a community"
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
                c.contains("feed") ||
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
                t.contains("google lens") ||
                t.contains("গুগল লেন্স") ||
                t.contains("লেন্স") ||
                t.contains("search image") ||
                t.contains("circle to search")
        }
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

        if (pkg in TRANSIENT_SYSTEM_OR_IME_PACKAGES ||
            pkg.contains("inputmethod", ignoreCase = true) ||
            pkg.contains("keyboard", ignoreCase = true)
        ) {
            return true
        }

        val isEnabledIme = try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.any { it.packageName == pkg } == true
        } catch (_: Exception) {
            false
        }
        if (isEnabledIme) return true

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
                (event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_TEXT) != 0 ||
                    (!event.text.isNullOrEmpty() && event.text.any { !it.isNullOrBlank() })
            }
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                !event.isPassword && (!event.text.isNullOrEmpty() || event.source?.isEditable == true)
            }
            else -> false
        }

        if (isInputEvent) {
            inspectTextForExplicitContent(event)
        }

        val pkg = event.packageName?.toString() ?: return

        // 0.3. Daily App Screen Time Limits Enforcement
        val usageManager = appUsageLimitManager
            ?: AppUsageLimitManager(applicationContext).also { appUsageLimitManager = it }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            !isTransientSystemOrImeWindow(event, pkg)
        ) {
            if (DowntimeManager.isDowntimeActive() && shouldBlockForDowntime(pkg)) {
                val now = System.currentTimeMillis()
                if (now - lastDowntimeToastTime > DEBOUNCE_MILLIS) {
                    lastDowntimeToastTime = now
                    Log.w(TAG, "Downtime active — launching SleepTimeActivity over $pkg")
                    SleepTimeActivity.launch(this, pkg)
                }
                return
            }

            val trackedPkg = resolveUsagePackage(pkg)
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

        // 0.5. Settings & Permission Controller Tamper Protection
        when (pkg) {
            "com.android.settings",
            "com.samsung.accessibility",
            "com.samsung.android.lool",
            "com.samsung.android.sm.devicesecurity",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller" -> {
                if (PolicyConfigRepository.cachedConfig.lockAccessibilityService) {
                    handleSettingsAccessibilityEvent(event)
                }
                return
            }
        }

        // 0.6. Instant Unauthorized App Interception
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (pkg != DevicePolicyController.GOOGLE_APP_PACKAGE &&
                pkg != DevicePolicyController.GALAXY_STORE_PACKAGE &&
                pkg != DevicePolicyController.GEMINI_BARD_PACKAGE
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

        // Track Gemini session state
        if (pkg == DevicePolicyController.GEMINI_BARD_PACKAGE) {
            isGeminiActive = true
        }

        // Reset Gemini session state when top-level window switches to another package
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            pkg != DevicePolicyController.GOOGLE_APP_PACKAGE &&
            pkg != DevicePolicyController.GEMINI_BARD_PACKAGE
        ) {
            isGeminiActive = false
        }

        // 1. Samsung Galaxy Store Guard
        if (pkg == DevicePolicyController.GALAXY_STORE_PACKAGE) {
            inspectStoreOrInstallerEvent(event)
            return
        }

        // 2. Google App & Lens / Search Guard
        if (pkg == DevicePolicyController.GOOGLE_APP_PACKAGE) {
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

        // 5. WhatsApp Communities Guard
        if (!PolicyConfigRepository.cachedConfig.blockWhatsAppChannels) {
            return
        }
        if (pkg != "com.whatsapp" && pkg != "com.whatsapp.w4b") {
            return
        }

        val root = rootInActiveWindow ?: return
        if (isCommunityScreenOrTabActive(root)) {
            val now = System.currentTimeMillis()
            if (now - lastCommunityBackTimestamp > DEBOUNCE_MILLIS) {
                lastCommunityBackTimestamp = now
                handleCommunityAccessDetected()
            }
        }
    }

    private fun isCommunityScreenOrTabActive(rootNode: AccessibilityNodeInfo): Boolean {
        // 1. Check dedicated community screen containers/headers
        for (viewId in COMMUNITY_SCREEN_VIEW_IDS) {
            val matchingNodes = rootNode.findAccessibilityNodeInfosByViewId(viewId)
            if (!matchingNodes.isNullOrEmpty()) {
                for (node in matchingNodes) {
                    if (node.isVisibleToUser) {
                        return true
                    }
                }
            }
        }

        // 2. Check community tab view IDs (must be visible and selected)
        for (viewId in COMMUNITY_TAB_VIEW_IDS) {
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

        // 3. Check explicit community screen phrases
        for (phrase in COMMUNITY_SCREEN_PHRASES) {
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

        // 4. Check "communities" header / selected tab while ignoring unselected bottom nav tab
        val screenHeight = try {
            resources.displayMetrics.heightPixels
        } catch (_: Exception) {
            0
        }
        val communityNodes = rootNode.findAccessibilityNodeInfosByText("communities")
        if (!communityNodes.isNullOrEmpty()) {
            val rect = Rect()
            for (node in communityNodes) {
                if (!node.isVisibleToUser) continue
                val text = node.text?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                if (text != "communities" && desc != "communities") continue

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

                if (isExplicitHeader || (text == "communities" && isInTopHeaderArea)) {
                    return true
                }
            }
        }

        return false
    }

    private fun handleCommunityAccessDetected() {
        Log.w(TAG, "Access to WhatsApp Communities detected. Triggering redirection.")
        performGlobalAction(GLOBAL_ACTION_BACK)
        mainHandler.post {
            Toast.makeText(
                applicationContext,
                "Focus Guard: WhatsApp Communities is restricted",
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
        // Temporarily paused to allow updating apps and installing allowed apps from Play Store freely.
        return
    }

    @Suppress("unused")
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

            val eventText = buildString {
                event.text?.forEach { append(it).append(" ") }
                event.contentDescription?.let { append(it).append(" ") }
                clickedNode?.text?.let { append(it).append(" ") }
                clickedNode?.contentDescription?.let { append(it).append(" ") }
                parentNode?.text?.let { append(it).append(" ") }
                parentNode?.contentDescription?.let { append(it).append(" ") }
            }.trim().lowercase(Locale.ROOT)

            val isUpdateOrSafeAction = eventText.contains("update") ||
                eventText.contains("আপডেট") ||
                eventText.contains("open") ||
                eventText.contains("খুলুন") ||
                eventText.contains("retry") ||
                eventText.contains("চেষ্টা করুন") ||
                eventText.contains("continue") ||
                eventText.contains("চালিয়ে যান") ||
                eventText.contains("cancel") ||
                eventText.contains("বাতিল") ||
                eventText.contains("uninstall") ||
                eventText.contains("আনইনস্টল")

            if (isUpdateOrSafeAction) {
                return
            }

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

    private fun collectEditableNodes(node: AccessibilityNodeInfo, results: MutableList<AccessibilityNodeInfo>) {
        if (node.isEditable) {
            results.add(node)
        }
        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            collectEditableNodes(child, results)
        }
    }

    private fun inspectTextForExplicitContent(event: AccessibilityEvent) {
        if (!PolicyConfigRepository.cachedConfig.inputFilterEnabled) return
        if (event.packageName?.toString() == applicationContext.packageName && isFilterEntryDialogActive()) {
            return
        }

        val candidateTexts = mutableListOf<String>()

        // 1. Text from event itself (zero IPC overhead)
        event.text?.forEach { charSeq ->
            val str = charSeq?.toString()
            if (!str.isNullOrBlank()) candidateTexts.add(str)
        }

        // 2. Text from event source (single IPC call)
        val sourceNode = try { event.source } catch (_: Exception) { null }
        val sourceText = try { sourceNode?.text?.toString() } catch (_: Exception) { null }
        if (!sourceText.isNullOrBlank()) candidateTexts.add(sourceText)

        // Fast check: did event or source text contain an explicit hit?
        var detectedHit: String? = null
        for (candidate in candidateTexts) {
            val hit = FocusInputFilter.explicitHit(candidate)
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
                detectedHit = FocusInputFilter.explicitHit(focusedText)
            }
        }

        val explicitHit = detectedHit ?: return

        val now = System.currentTimeMillis()
        val isDebouncedRepeat = now - lastExplicitDetectionTime < 1500L && explicitHit == lastExplicitHitWord
        if (!isDebouncedRepeat) {
            lastExplicitDetectionTime = now
            lastExplicitHitWord = explicitHit
        }

        Log.w(TAG, "EXPLICIT INPUT DETECTED on device in ${event.packageName}: '$explicitHit'")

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
        if (!clearedAny) {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }

        if (isDebouncedRepeat) return

        // 2. Record violation in StudyCoolingOffManager
        val coolingOff = StudyCoolingOffManager(applicationContext)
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

    private fun handleSettingsAccessibilityEvent(event: AccessibilityEvent) {
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return
        val textList = mutableListOf<String>()
        collectTextNodes(root, textList)
        val combinedText = textList.joinToString(" ").lowercase(Locale.ROOT)

        val controller = devicePolicyController
            ?: DevicePolicyController(applicationContext).also { devicePolicyController = it }

        // 1. Intercept attempts to access Parental Controls when blocked by policy
        val isParentalControlBlocked = try {
            controller.isParentalControlAccessBlocked()
        } catch (_: Exception) {
            false
        }

        if (isParentalControlBlocked) {
            val isParentalControlScreen = combinedText.contains("parental controls") ||
                combinedText.contains("parental control") ||
                combinedText.contains("অভিভাবকীয় নিয়ন্ত্রণ") ||
                (event.className?.toString()?.contains("SupervisionDashboardActivity", ignoreCase = true) == true)

            val isSettingsHomepage = combinedText.contains("device care") ||
                combinedText.contains("general management") ||
                combinedText.contains("ডিভাইস কেয়ার") ||
                combinedText.contains("ডিভাইস যত্ন") ||
                combinedText.contains("সাধারণ ব্যবস্থাপনা") ||
                combinedText.contains("digital wellbeing") ||
                combinedText.contains("ডিজিটাল ওয়েলবিয়িং")

            val isDashboardScreen =
                (event.className?.toString()?.contains("SupervisionDashboardActivity", ignoreCase = true) == true) ||
                    (isParentalControlScreen && !isSettingsHomepage)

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

        // 2. Focus Guard Accessibility / Permission Tamper Protection
        val hasFocusGuardOnScreen = combinedText.contains("focus guard") ||
            combinedText.contains("device input & safety guard")

        val isFocusGuardDetailOrToggleScreen = hasFocusGuardOnScreen && (
            combinedText.contains("device input & safety guard") ||
                combinedText.contains("use focus guard") ||
                combinedText.contains("focus guard shortcut") ||
                combinedText.contains("allow focus guard") ||
                combinedText.contains("provides system-wide real-time explicit")
        )

        val isToggleClickOnFocusGuard = if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && hasFocusGuardOnScreen) {
            val cls = event.className?.toString()?.lowercase(Locale.ROOT) ?: ""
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

        if (isFocusGuardDetailOrToggleScreen || isToggleClickOnFocusGuard || isFocusGuardTamperScreen) {
            AccessibilityServiceWatcher.ensureEnabledNow(applicationContext)
            performGlobalAction(GLOBAL_ACTION_HOME)
            mainHandler.post {
                AdminActionNotAllowedActivity.show(
                    applicationContext,
                    "Action not allowed. Focus Guard accessibility protection is locked by your device administrator."
                )
            }
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "WhatsApp Community Accessibility Service interrupted.")
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(limitCheckRunnable)
        appUsageLimitManager?.onAppBackgrounded()
        AccessibilityServiceWatcher.startGlobal(applicationContext)
        AccessibilityServiceWatcher.ensureEnabledNow(applicationContext)
        mainHandler.postDelayed({ AccessibilityServiceWatcher.ensureEnabledNow(applicationContext) }, 150L)
        mainHandler.postDelayed({ AccessibilityServiceWatcher.ensureEnabledNow(applicationContext) }, 500L)
        AccessibilityWatchdogService.scheduleAlarm(applicationContext)
        AccessibilityWatchdogService.start(applicationContext)
        super.onDestroy()
        Log.w(TAG, "WhatsApp Community Accessibility Service destroyed — instant multi-pass auto-restore triggered.")
    }
}

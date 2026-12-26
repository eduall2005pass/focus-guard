package com.focusguard.accessibility

import java.util.Locale

/**
 * Smart In-App Browser & embedded WebView detector (Option A: Smart / Safe Mode).
 *
 * Blocks:
 * 1. Any non-exempt app opening an Activity/window whose class name indicates an in-app browser,
 *    Custom Tab, or WebView browser screen.
 * 2. Any `android.webkit.WebView` (or Chromium/X5/UC WebView) inside strict-block apps such as
 *    WhatsApp, ChatGPT, Gemini, Claude, Google App, Mahfil, Telegram, or social apps.
 * 3. Any `WebView` inside other allowed apps when browser-chrome indicators (URL bar, Custom Tab
 *    toolbar, "Open in Chrome/Browser", etc.) are present — keeping normal offline/hybrid app UIs intact.
 */
object InAppBrowserGuard {

    data class DetectionResult(
        val shouldBlock: Boolean,
        val reason: String = ""
    )

    private val EXEMPT_PACKAGES = setOf(
        "com.focusguard",
        "com.android.systemui",
        "android",
        "com.android.settings",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.google.android.webview",
        "com.android.webview",
        "com.google.android.trichromelibrary",
        // Quran & Islamic study apps (use internal WebView for Tafsir/translations)
        "com.greentech.quran",
        "com.quran.labs.androidquran",
        "com.ihadis.ihadis",
        "com.hadithbd",
        "com.tos.namajtime",
        "com.muslimbangla",
        // SPIN Safe Browser (allowed for approved Study Sites via SpinBrowserGuard)
        "com.nationaledtech.spinbrowser"
    )

    /**
     * Apps where any embedded WebView is treated as an in-app browser bypass and blocked
     * immediately, even without visible URL bar chrome.
     */
    val STRICT_WEBVIEW_BLOCK_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.mahfil.app",
        "org.telegram.messenger",
        "org.telegram.plus",
        "org.thunderdog.challegram",
        "com.Slack",
        "com.discord",
        "com.linkedin.android",
        "com.reddit.frontpage",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.facebook.katana",
        "com.facebook.lite",
        "com.facebook.orca",
        "com.instagram.android",
        "com.twitter.android"
    )

    private val IN_APP_BROWSER_ACTIVITY_KEYWORDS = listOf(
        "inappbrowser",
        "in_app_browser",
        "inappweb",
        "customtab",
        "custom_tab",
        "cctactivity",
        "embeddedbrowser",
        "webviewactivity",
        "web_view_activity",
        "browseractivity",
        "webbrowseractivity",
        "browserfragment",
        "webviewdialog",
        "inappwebview"
    )

    private val WEBVIEW_CLASS_NAMES = setOf(
        "android.webkit.webview",
        "org.chromium.content.browser.contentview",
        "com.uc.webview.export.webview",
        "com.tencent.smtt.sdk.webview"
    )

    private val BROWSER_VIEW_ID_KEYWORDS = listOf(
        "url_bar",
        "urlbar",
        "location_bar",
        "address_bar",
        "omnibox",
        "custom_tab",
        "in_app_browser",
        "inapp_browser",
        "browser_toolbar",
        "toolbar_url",
        "open_in_browser",
        "open_in_chrome",
        "webview_url",
        "browser_url"
    )

    private val BROWSER_CHROME_TEXT_PHRASES = listOf(
        "open in chrome",
        "open in browser",
        "open in samsung internet",
        "powered by chrome",
        "running in chrome",
        "view in browser"
    )

    fun isExemptPackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        val pkg = packageName.trim()
        if (EXEMPT_PACKAGES.contains(pkg)) return true
        if (pkg.startsWith("com.google.android.webview.") || pkg.startsWith("com.google.android.trichromelibrary.")) {
            return true
        }
        return false
    }

    fun isInAppBrowserActivityClass(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val lower = className.trim().lowercase(Locale.US)
        return IN_APP_BROWSER_ACTIVITY_KEYWORDS.any { lower.contains(it) }
    }

    fun isWebViewNodeClass(className: String?): Boolean {
        if (className.isNullOrBlank()) return false
        val lower = className.trim().lowercase(Locale.US)
        return WEBVIEW_CLASS_NAMES.contains(lower) || lower.endsWith(".webview")
    }

    fun hasBrowserChromeIndicators(
        viewIds: Collection<String>,
        textsAndDescriptions: Collection<String>
    ): Boolean {
        for (rawId in viewIds) {
            val id = rawId.trim().lowercase(Locale.US)
            if (id.isNotEmpty() && BROWSER_VIEW_ID_KEYWORDS.any { id.contains(it) }) {
                return true
            }
        }
        for (rawText in textsAndDescriptions) {
            val text = rawText.trim().lowercase(Locale.US)
            if (text.isNotEmpty() && BROWSER_CHROME_TEXT_PHRASES.any { text.contains(it) }) {
                return true
            }
        }
        return false
    }

    fun evaluate(
        packageName: String?,
        activityOrWindowClassName: String?,
        hasWebViewNode: Boolean,
        viewIds: Collection<String> = emptyList(),
        textsAndDescriptions: Collection<String> = emptyList()
    ): DetectionResult {
        if (isExemptPackage(packageName)) {
            return DetectionResult(shouldBlock = false)
        }
        val pkg = packageName!!.trim()

        if (isInAppBrowserActivityClass(activityOrWindowClassName)) {
            return DetectionResult(
                shouldBlock = true,
                reason = "In-app browser activity detected ($activityOrWindowClassName) in $pkg"
            )
        }

        if (!hasWebViewNode) {
            return DetectionResult(shouldBlock = false)
        }

        if (STRICT_WEBVIEW_BLOCK_PACKAGES.contains(pkg)) {
            return DetectionResult(
                shouldBlock = true,
                reason = "Embedded WebView blocked in strict app $pkg"
            )
        }

        if (hasBrowserChromeIndicators(viewIds, textsAndDescriptions)) {
            return DetectionResult(
                shouldBlock = true,
                reason = "In-app browser WebView with browser chrome detected in $pkg"
            )
        }

        return DetectionResult(shouldBlock = false)
    }
}

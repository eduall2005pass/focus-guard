package com.focusguard.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InAppBrowserGuardTest {

    @Test
    fun testFocusGuardAndSystemPackagesAreExempt() {
        val focusGuardWebView = InAppBrowserGuard.evaluate(
            packageName = "com.focusguard",
            activityOrWindowClassName = "com.focusguard.study.ui.RestrictedAuthWebViewActivity",
            hasWebViewNode = true,
            viewIds = listOf("com.focusguard:id/url_bar"),
            textsAndDescriptions = listOf("Open in Chrome")
        )
        assertFalse(focusGuardWebView.shouldBlock)

        val systemUi = InAppBrowserGuard.evaluate(
            packageName = "com.android.systemui",
            activityOrWindowClassName = "android.widget.FrameLayout",
            hasWebViewNode = true
        )
        assertFalse(systemUi.shouldBlock)
    }

    @Test
    fun testInAppBrowserAndCustomTabActivitiesBlockedEverywhere() {
        val activities = listOf(
            "com.whatsapp.inappbrowser.InAppBrowserActivity",
            "androidx.browser.customtabs.CustomTabsActivity",
            "com.example.app.ui.WebViewActivity",
            "com.example.app.EmbeddedBrowserActivity",
            "com.google.android.apps.gsa.searchnow.BrowserActivity"
        )
        for (cls in activities) {
            val res = InAppBrowserGuard.evaluate(
                packageName = "com.example.allowedapp",
                activityOrWindowClassName = cls,
                hasWebViewNode = false
            )
            assertTrue("Activity $cls must be blocked", res.shouldBlock)
        }
    }

    @Test
    fun testStrictAppsBlockAnyEmbeddedWebView() {
        val strictApps = listOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "com.mahfil.app",
            "org.telegram.messenger"
        )
        for (pkg in strictApps) {
            // Normal native UI without WebView is allowed
            assertFalse(
                "Native UI in $pkg must be allowed",
                InAppBrowserGuard.evaluate(pkg, "android.widget.FrameLayout", hasWebViewNode = false).shouldBlock
            )
            // Any embedded WebView is blocked immediately
            assertTrue(
                "Embedded WebView in $pkg must be blocked",
                InAppBrowserGuard.evaluate(pkg, "android.widget.FrameLayout", hasWebViewNode = true).shouldBlock
            )
        }
    }

    @Test
    fun testSmartModeAllowsHybridAppUiWithoutBrowserChromeAndBlocksWithChrome() {
        // Gmail rendering a normal email body in WebView (no URL bar / browser chrome) -> Allowed
        val normalEmail = InAppBrowserGuard.evaluate(
            packageName = "com.google.android.gm",
            activityOrWindowClassName = "com.google.android.gm.ConversationActivity",
            hasWebViewNode = true,
            viewIds = listOf("com.google.android.gm:id/conversation_webview"),
            textsAndDescriptions = listOf("Reply", "Forward", "Lecture notes attached")
        )
        assertFalse(normalEmail.shouldBlock)

        // Gmail opening an external link in its in-app browser (with URL bar / Open in Chrome) -> Blocked
        val gmailInAppBrowserById = InAppBrowserGuard.evaluate(
            packageName = "com.google.android.gm",
            activityOrWindowClassName = "android.widget.FrameLayout",
            hasWebViewNode = true,
            viewIds = listOf("com.google.android.gm:id/url_bar"),
            textsAndDescriptions = listOf("example.com")
        )
        assertTrue(gmailInAppBrowserById.shouldBlock)

        val gmailInAppBrowserByText = InAppBrowserGuard.evaluate(
            packageName = "com.medscape.android",
            activityOrWindowClassName = "android.widget.FrameLayout",
            hasWebViewNode = true,
            viewIds = listOf("com.medscape.android:id/toolbar"),
            textsAndDescriptions = listOf("Open in Chrome", "Share")
        )
        assertTrue(gmailInAppBrowserByText.shouldBlock)

        // AI apps (ChatGPT, Claude, Gemini) allow internal WebView without browser chrome (e.g. Artifacts/Canvas)
        val claudeArtifact = InAppBrowserGuard.evaluate(
            packageName = "com.anthropic.claude",
            activityOrWindowClassName = "android.widget.FrameLayout",
            hasWebViewNode = true,
            viewIds = listOf("com.anthropic.claude:id/artifact_webview"),
            textsAndDescriptions = listOf("Preview", "Code")
        )
        assertFalse(claudeArtifact.shouldBlock)

        // AI apps opening external link with browser chrome -> Blocked
        val chatGptInAppBrowser = InAppBrowserGuard.evaluate(
            packageName = "com.openai.chatgpt",
            activityOrWindowClassName = "android.widget.FrameLayout",
            hasWebViewNode = true,
            viewIds = listOf("com.openai.chatgpt:id/url_bar"),
            textsAndDescriptions = listOf("Open in Chrome")
        )
        assertTrue(chatGptInAppBrowser.shouldBlock)
    }
}

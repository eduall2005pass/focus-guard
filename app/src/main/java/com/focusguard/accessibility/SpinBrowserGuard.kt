package com.focusguard.accessibility

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.focusguard.policy.DowntimeManager
import com.focusguard.study.filter.StudyNavigationGuard
import java.util.Locale

/**
 * Allows SPIN Safe Browser (`com.nationaledtech.spinbrowser`) as the default browser
 * for approved Study Sites from [com.focusguard.study.repository.StudyWebsiteRegistry],
 * while blocking navigation to any non-study domain inside SPIN.
 */
object SpinBrowserGuard {

    private const val TAG = "FocusGuard_SpinGuard"
    const val SPIN_BROWSER_PACKAGE = "com.nationaledtech.spinbrowser"

    // Common Firefox / Fenix / Mozilla Android Components toolbar & URL bar view IDs used by SPIN
    val URL_BAR_VIEW_IDS = listOf(
        "$SPIN_BROWSER_PACKAGE:id/mozac_browser_toolbar_url_view",
        "$SPIN_BROWSER_PACKAGE:id/toolbar_url_view",
        "$SPIN_BROWSER_PACKAGE:id/url_bar_title",
        "$SPIN_BROWSER_PACKAGE:id/mozac_browser_toolbar_edit_url_view",
        "$SPIN_BROWSER_PACKAGE:id/url_bar"
    )

    data class DetectionResult(
        val shouldBlock: Boolean,
        val blockedHost: String? = null,
        val reason: String = ""
    )

    fun isSpinBrowser(packageName: String?): Boolean {
        return packageName?.trim() == SPIN_BROWSER_PACKAGE
    }

    /**
     * Opens [url] directly in SPIN Safe Browser when installed.
     * Returns `true` if launched successfully, `false` if SPIN is unavailable.
     */
    fun openInSpinBrowser(context: Context, url: String): Boolean {
        if (DowntimeManager.isDowntimeActive(context)) return false
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
                setPackage(SPIN_BROWSER_PACKAGE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not open URL in SPIN Safe Browser: ${e.message}")
            false
        }
    }

    /**
     * Extracts a normalized lowercase hostname from text read from SPIN's URL bar.
     * Returns `null` when the text represents an empty prompt, internal page, or non-URL UI label.
     */
    fun extractHostFromUrlText(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim().lowercase(Locale.US)
        if (trimmed.length < 4 || trimmed.contains(' ')) return null
        if (trimmed.startsWith("about:") ||
            trimmed.startsWith("moz-extension:") ||
            trimmed.startsWith("chrome:") ||
            trimmed.startsWith("javascript:") ||
            trimmed.startsWith("data:") ||
            trimmed.startsWith("file:") ||
            trimmed.startsWith("content:")
        ) {
            return null
        }

        val withoutScheme = trimmed
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
        val hostPart = withoutScheme
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore(':')
            .trimEnd('.')

        if (hostPart.isEmpty() || !hostPart.contains('.')) return null
        if (hostPart.startsWith('.') || hostPart.endsWith('.')) return null
        val tld = hostPart.substringAfterLast('.')
        if (tld.length < 2 || !tld.all { it in 'a'..'z' || it in '0'..'9' }) return null
        if (!hostPart.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' }) return null
        return hostPart
    }

    /**
     * Checks whether [host] is allowed by the approved study host patterns
     * (exact match or `*.domain` wildcard) and not categorically blocked.
     */
    fun isHostAllowedForStudy(host: String, allowedHosts: Set<String>): Boolean {
        val cleanHost = host.trim().lowercase(Locale.US).trimEnd('.').removePrefix("www.")
        if (cleanHost.isEmpty()) return false
        if (StudyNavigationGuard.isHostBlocked(cleanHost) ||
            StudyNavigationGuard.isCategoricallyForbidden(cleanHost)
        ) {
            return false
        }

        for (pattern in allowedHosts) {
            val cleanPattern = pattern.trim().lowercase(Locale.US).trimEnd('.')
            if (cleanPattern.isEmpty()) continue
            if (cleanPattern.startsWith("*.")) {
                val baseDomain = cleanPattern.removePrefix("*.").removePrefix("www.")
                if (cleanHost == baseDomain || cleanHost.endsWith(".$baseDomain")) {
                    return true
                }
            } else {
                val baseDomain = cleanPattern.removePrefix("www.")
                if (cleanHost == baseDomain || cleanHost.endsWith(".$baseDomain")) {
                    return true
                }
            }
        }
        return false
    }

    /**
     * Evaluates visible URL bar texts inside SPIN Safe Browser.
     * - Empty / new tab / internal pages return `shouldBlock = false` (user can open SPIN directly).
     * - Any host in [allowedHosts] returns `shouldBlock = false`.
     * - Any other domain returns `shouldBlock = true`.
     */
    fun shouldBlockScreen(
        urlBarTexts: Collection<String>,
        allowedHosts: Set<String>
    ): DetectionResult {
        for (raw in urlBarTexts) {
            val host = extractHostFromUrlText(raw) ?: continue
            if (!isHostAllowedForStudy(host, allowedHosts)) {
                return DetectionResult(
                    shouldBlock = true,
                    blockedHost = host,
                    reason = "Non-study site '$host' is blocked in SPIN Safe Browser"
                )
            }
        }
        return DetectionResult(shouldBlock = false)
    }
}

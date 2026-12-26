package com.focusguard.accessibility

import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/**
 * Detects the global search screen of the official Telegram app and of Nagram.
 * Search inside a single chat, group or channel is not matched.
 */
object TelegramSearchGuard {

    private val PACKAGES = setOf(
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.telegram.messenger.beta",
        "xyz.nextalone.nagram",
        "nu.gpu.nagram"
    )

    private const val MAX_NODES = 400
    private const val MAX_DEPTH = 20

    fun isTelegramPackage(pkg: String): Boolean = pkg in PACKAGES

    /** [labels] are the texts visible on screen. */
    fun isGlobalSearchScreen(labels: Collection<String>): Boolean {
        // Tab labels may carry a suffix such as ", tab" or an unread count.
        val words = labels.map { it.substringBefore(',').substringBefore('\n').trim().lowercase(Locale.ROOT) }.toSet()
        if ("global search" in words) return true
        // The tab strip of the main search page.
        return "chats" in words && "channels" in words &&
            ("apps" in words || "downloads" in words || "posts" in words)
    }

    fun visibleLabels(root: AccessibilityNodeInfo): List<String> {
        val labels = mutableListOf<String>()
        var visited = 0
        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (visited >= MAX_NODES || depth > MAX_DEPTH) return
            visited++
            if (node.isVisibleToUser) {
                // Message text typed by the user or others must not count as a tab label.
                if (!node.isEditable) {
                    node.text?.let { if (it.length <= 40) labels.add(it.toString()) }
                    node.contentDescription?.let { if (it.length <= 40) labels.add(it.toString()) }
                }
            }
            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                walk(child, depth + 1)
            }
        }
        walk(root, 0)
        return labels
    }
}

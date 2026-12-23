package com.focusguard.study.telegram

import java.net.URI
import java.util.Locale

data class TelegramDestinationInfo(
    val rawUrl: String,
    val targetIdentifier: String, // e.g. "pdf258upload", "-123456789", or invite code
    val webkPeerId: String?,      // Normalized Web K peer ID (-xxxx for channel/group, positive for user)
    val username: String?,        // Clean username without @
    val postId: Int? = null,
    val inviteHash: String? = null,
    val peerType: String? = null,
    val suggestedTitle: String,
    val webkRouteHash: String     // Hash to load in Web K, e.g. "#@username" or "#-123456789"
)

object TelegramLinkParser {

    private val TELEGRAM_HOSTS = setOf(
        "t.me", "telegram.me", "telegram.dog", "web.telegram.org"
    )

    fun isTelegramUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val clean = rawUrl.trim()
        if (clean.startsWith("tg://", ignoreCase = true)) return true

        return try {
            val uri = URI(if (clean.contains("://")) clean else "https://$clean")
            val host = (uri.host ?: "").lowercase(Locale.US)
            TELEGRAM_HOSTS.contains(host) || host.endsWith(".telegram.org")
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Parses a Telegram link into a TelegramDestinationInfo object.
     */
    fun parseDestination(rawUrl: String): TelegramDestinationInfo? {
        if (!isTelegramUrl(rawUrl)) return null
        val clean = rawUrl.trim()

        try {
            // Case 1: tg:// scheme
            if (clean.startsWith("tg://", ignoreCase = true)) {
                return parseTgScheme(clean)
            }

            val uri = URI(if (clean.contains("://")) clean else "https://$clean")
            val host = (uri.host ?: "").lowercase(Locale.US)
            val path = (uri.path ?: "").trim('/')
            val fragment = (uri.fragment ?: "").trim('#')

            // Case 2: web.telegram.org
            if (host == "web.telegram.org" || host.endsWith(".web.telegram.org")) {
                if (fragment.isNotEmpty()) {
                    val cleanFrag = fragment.removePrefix("/im?p=").removePrefix("/im")
                    if (cleanFrag.startsWith("@")) {
                        val user = cleanFrag.removePrefix("@")
                        return TelegramDestinationInfo(
                            rawUrl = clean,
                            targetIdentifier = user,
                            webkPeerId = null,
                            username = user,
                            suggestedTitle = "Telegram: @$user",
                            webkRouteHash = "#@$user"
                        )
                    } else if (cleanFrag.matches(Regex("-?\\d+"))) {
                        val isNegative = cleanFrag.startsWith("-")
                        val webkId = if (isNegative) {
                            val peerNum = if (cleanFrag.startsWith("-100") && cleanFrag.length > 4) {
                                cleanFrag.substring(4)
                            } else {
                                cleanFrag.removePrefix("-")
                            }
                            "-$peerNum"
                        } else {
                            cleanFrag
                        }
                        return TelegramDestinationInfo(
                            rawUrl = clean,
                            targetIdentifier = webkId,
                            webkPeerId = webkId,
                            username = null,
                            peerType = if (isNegative) "channel" else "user",
                            suggestedTitle = if (isNegative) "Telegram Channel ($webkId)" else "Telegram User ($webkId)",
                            webkRouteHash = "#$webkId"
                        )
                    }
                }
            }

            // Case 3: t.me/c/123456789/456 (private channel post)
            if (path.startsWith("c/", ignoreCase = true)) {
                val parts = path.substring(2).split('/')
                val rawChannelId = parts.getOrNull(0) ?: ""
                if (!rawChannelId.matches(Regex("\\d+"))) return null
                val topicId = if (parts.size >= 3) parts.getOrNull(1)?.toIntOrNull() else null
                val postId = if (parts.size >= 3) parts.getOrNull(2)?.toIntOrNull() else parts.getOrNull(1)?.toIntOrNull()
                val webkId = "-$rawChannelId"
                val routeHash = when {
                    topicId != null && postId != null -> "#/im?p=$webkId&thread=$topicId&post=$postId"
                    topicId != null -> "#${webkId}_${topicId}"
                    postId != null -> "#/im?p=$webkId&post=$postId"
                    else -> "#$webkId"
                }
                return TelegramDestinationInfo(
                    rawUrl = clean,
                    targetIdentifier = webkId,
                    webkPeerId = webkId,
                    username = null,
                    postId = postId,
                    peerType = "channel",
                    suggestedTitle = "Study Channel ($webkId)",
                    webkRouteHash = routeHash
                )
            }

            // Case 4: t.me/+hash or t.me/joinchat/hash (invite links)
            if (path.startsWith("+") || path.startsWith("joinchat/", ignoreCase = true)) {
                val invite = if (path.startsWith("+")) path.substring(1) else path.substring(9)
                if (invite.isEmpty()) return null
                return TelegramDestinationInfo(
                    rawUrl = clean,
                    targetIdentifier = invite,
                    webkPeerId = null,
                    username = null,
                    inviteHash = invite,
                    suggestedTitle = "Telegram Group (Invite: $invite)",
                    webkRouteHash = "#?tgaddr=" + java.net.URLEncoder.encode("tg://join?invite=$invite", "UTF-8")
                )
            }

            // Case 4b: t.me/addlist/<hash> (folder invite links)
            if (path.startsWith("addlist/", ignoreCase = true)) {
                val slug = path.substring(8).substringBefore('/').trim()
                if (slug.isEmpty()) return null
                return TelegramDestinationInfo(
                    rawUrl = clean,
                    targetIdentifier = "addlist/$slug",
                    webkPeerId = null,
                    username = null,
                    inviteHash = slug,
                    suggestedTitle = "Telegram Folder ($slug)",
                    webkRouteHash = "#?tgaddr=" + java.net.URLEncoder.encode("tg://addlist?slug=$slug", "UTF-8")
                )
            }

            // Case 4c: t.me/s/<user> or t.me/s/<user>/<postId> (web preview channel links)
            if (path.startsWith("s/", ignoreCase = true)) {
                val parts = path.substring(2).split('/').filter { it.isNotEmpty() }
                val user = parts.getOrNull(0)?.removePrefix("@") ?: ""
                if (user.isEmpty()) return null
                val postId = parts.getOrNull(1)?.toIntOrNull()
                val routeHash = if (postId != null) "#/im?p=@$user&post=$postId" else "#@$user"
                return TelegramDestinationInfo(
                    rawUrl = clean,
                    targetIdentifier = user,
                    webkPeerId = null,
                    username = user,
                    postId = postId,
                    suggestedTitle = "Study Resource (@$user)",
                    webkRouteHash = routeHash
                )
            }

            // Case 5: t.me/username or t.me/username/123
            if (path.isNotEmpty()) {
                val parts = path.split('/')
                val user = parts[0].removePrefix("@")
                if (user.isEmpty()) return null
                val postId = parts.getOrNull(1)?.toIntOrNull()
                val routeHash = if (postId != null) "#/im?p=@$user&post=$postId" else "#@$user"
                return TelegramDestinationInfo(
                    rawUrl = clean,
                    targetIdentifier = user,
                    webkPeerId = null,
                    username = user,
                    postId = postId,
                    suggestedTitle = "Study Resource (@$user)",
                    webkRouteHash = routeHash
                )
            }
        } catch (_: Exception) {
            // Fallback: extraction failed
        }
        return null
    }

    private fun parseTgScheme(tgUrl: String): TelegramDestinationInfo? {
        val clean = tgUrl.trim()
        val withoutScheme = when {
            clean.startsWith("tg://", ignoreCase = true) -> clean.substring(5)
            clean.startsWith("tg:", ignoreCase = true) -> clean.substring(3)
            else -> clean
        }
        val hostPart = withoutScheme.substringBefore("?").substringBefore("/").lowercase(Locale.US)
        val query = withoutScheme.substringAfter("?", "")

        fun queryParam(name: String): String? {
            for (param in query.split("&")) {
                val eq = param.indexOf('=')
                if (eq > 0) {
                    val key = param.substring(0, eq).lowercase(Locale.US)
                    if (key == name) {
                        val value = param.substring(eq + 1)
                        if (value.isNotEmpty()) return value
                    }
                }
            }
            return null
        }

        if (hostPart == "resolve") {
            val domain = queryParam("domain")?.removePrefix("@")
            val post = queryParam("post")?.toIntOrNull()
            if (!domain.isNullOrEmpty()) {
                val route = if (post != null) "#/im?p=@$domain&post=$post" else "#@$domain"
                return TelegramDestinationInfo(
                    rawUrl = tgUrl,
                    targetIdentifier = domain,
                    webkPeerId = null,
                    username = domain,
                    postId = post,
                    suggestedTitle = "Study Resource (@$domain)",
                    webkRouteHash = route
                )
            }
        } else if (hostPart == "join") {
            val invite = queryParam("invite")
            if (!invite.isNullOrEmpty()) {
                return TelegramDestinationInfo(
                    rawUrl = tgUrl,
                    targetIdentifier = invite,
                    webkPeerId = null,
                    username = null,
                    inviteHash = invite,
                    suggestedTitle = "Telegram Group (Invite: $invite)",
                    webkRouteHash = "#?tgaddr=" + java.net.URLEncoder.encode(tgUrl, "UTF-8")
                )
            }
        } else if (hostPart == "addlist") {
            val slug = queryParam("slug")
            if (!slug.isNullOrEmpty()) {
                return TelegramDestinationInfo(
                    rawUrl = tgUrl,
                    targetIdentifier = "addlist/$slug",
                    webkPeerId = null,
                    username = null,
                    inviteHash = slug,
                    suggestedTitle = "Telegram Folder ($slug)",
                    webkRouteHash = "#?tgaddr=" + java.net.URLEncoder.encode(tgUrl, "UTF-8")
                )
            }
        }
        return null
    }
}

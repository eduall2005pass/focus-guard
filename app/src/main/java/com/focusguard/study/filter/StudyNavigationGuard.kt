package com.focusguard.study.filter

import java.net.IDN
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.regex.Pattern

/**
 * Ported directly from Focus-Control's `_is_nav_permitted`, `_host_blocked`,
 * `_STUDY_BLOCKED_HOSTS`, and `_STUDY_BLOCKED_WILDCARDS`.
 *
 * Enforces:
 * - General educational study sites allowed (GTC, BoiMate, DU Portal, etc.)
 * - Subresources, CDNs, fonts, and authentication APIs needed by study sites allowed
 * - Search engines, social media platforms, adult content, and general unapproved browsing blocked
 * - Dangerous download extensions and file:// / HTML data URIs blocked
 * - Pinned Telegram navigation allowed
 */
object StudyNavigationGuard {

    val STUDY_BLOCKED_HOSTS: Set<String> = setOf(
        "google.com", "www.google.com", "docs.google.com", "drive.google.com",
        "sheets.google.com", "slides.google.com",
        "translate.google.com", "translate.googleapis.com",
        "lens.google.com", "www.lens.google.com", "lens.google", "www.lens.google",
        "images.google.com", "www.images.google.com",
        "accounts.youtube.com", "youtube.com", "www.youtube.com", "m.youtube.com",
        "music.youtube.com", "youtu.be", "youtubei.googleapis.com", "i.ytimg.com",
        "youtube-nocookie.com", "www.youtube-nocookie.com",
        // Search engines and regional / lightweight front doors
        "bing.com", "www.bing.com", "cn.bing.com", "duckduckgo.com",
        "www.duckduckgo.com", "html.duckduckgo.com", "search.yahoo.com",
        "yahoo.com", "www.yahoo.com", "yandex.com", "www.yandex.com",
        "yandex.ru", "search.brave.com", "ecosia.org", "www.ecosia.org",
        "qwant.com", "www.qwant.com", "startpage.com", "www.startpage.com",
        "search.naver.com", "search.daum.net", "baidu.com", "www.baidu.com",
        "ask.com", "www.ask.com", "aol.com", "search.aol.com",
        // Additional international and AI search providers
        "sogou.com", "www.sogou.com", "sogou.net", "seznam.cz", "www.seznam.cz",
        "search.seznam.cz", "kagi.com", "www.kagi.com", "mojeek.com", "www.mojeek.com",
        "swisscows.com", "www.swisscows.com", "metager.de", "www.metager.de",
        "yep.com", "www.yep.com", "you.com", "www.you.com", "phind.com",
        "www.phind.com", "perplexity.ai", "www.perplexity.ai", "komo.ai",
        "www.komo.ai", "andisearch.com", "www.andisearch.com", "360.cn",
        "www.360.cn", "so.com", "www.so.com", "search.nifty.com",
        // Social networks, messaging feeds, short-video platforms
        "facebook.com", "www.facebook.com", "m.facebook.com", "fb.com",
        "instagram.com", "www.instagram.com", "threads.net", "www.threads.net",
        "twitter.com", "www.twitter.com", "x.com", "www.x.com", "t.co",
        "tiktok.com", "www.tiktok.com", "vm.tiktok.com", "reddit.com",
        "www.reddit.com", "old.reddit.com", "redd.it", "snapchat.com",
        "www.snapchat.com", "pinterest.com", "www.pinterest.com", "pin.it",
        "linkedin.com", "www.linkedin.com", "discord.com", "www.discord.com",
        "discord.gg", "web.whatsapp.com", "whatsapp.com", "www.whatsapp.com",
        "whatsapp.net", "twitch.tv", "www.twitch.tv", "tumblr.com", "www.tumblr.com",
        "mastodon.social", "bsky.app", "www.bsky.app", "vk.com", "www.vk.com", "ok.ru",
        "wechat.com", "weibo.com", "www.weibo.com", "quora.com", "www.quora.com",
        "medium.com", "www.medium.com", "threads.com", "kooapp.com",
        // Adult-content domains
        "pornhub.com", "www.pornhub.com", "xvideos.com", "www.xvideos.com",
        "xnxx.com", "www.xnxx.com", "xhamster.com", "www.xhamster.com",
        "redtube.com", "www.redtube.com", "youporn.com", "www.youporn.com",
        "youjizz.com", "www.youjizz.com", "eporner.com", "www.eporner.com",
        "spankbang.com", "www.spankbang.com", "tube8.com", "www.tube8.com",
        "chaturbate.com", "www.chaturbate.com", "onlyfans.com", "www.onlyfans.com",
        "xvideos2.com", "xhamsterlive.com", "brazzers.com", "www.brazzers.com",
        "rule34.xxx", "nhentai.net", "www.nhentai.net",
        "tipsnetbd.com", "www.tipsnetbd.com", "viralbd.com", "www.viralbd.com",
        "sabitabhabi.com", "www.sabitabhabi.com"
    )

    val STUDY_BLOCKED_WILDCARDS: List<String> = listOf(
        "*.youtube.com", "*.youtu.be", "*.googlevideo.com", "*.youtube-nocookie.com",
        "*.bing.com", "*.duckduckgo.com", "*.yahoo.com", "*.yandex.com",
        "*.yandex.ru", "*.ecosia.org", "*.qwant.com", "*.startpage.com",
        "*.naver.com", "*.daum.net", "*.baidu.com", "*.brave.com",
        "*.ask.com", "*.aol.com",
        "*.sogou.com", "*.sogou.net", "*.seznam.cz", "*.kagi.com",
        "*.mojeek.com", "*.swisscows.com", "*.metager.de", "*.yep.com",
        "*.you.com", "*.phind.com", "*.perplexity.ai", "*.komo.ai",
        "*.andisearch.com", "*.360.cn", "*.so.com", "*.nifty.com",
        "*.facebook.com", "*.fb.com", "*.instagram.com", "*.threads.net", "*.threads.com", "*.twitter.com",
        "*.x.com", "*.tiktok.com", "*.reddit.com", "*.snapchat.com",
        "*.pinterest.com", "*.linkedin.com", "*.discord.com", "*.whatsapp.com",
        "*.whatsapp.net", "*.twitch.tv", "*.tumblr.com", "*.mastodon.social",
        "*.bsky.app", "*.vk.com", "*.ok.ru", "*.wechat.com", "*.weibo.com",
        "*.quora.com", "*.medium.com", "*.kooapp.com", "*.pornhub.com",
        "*.xvideos.com", "*.xvideos2.com", "*.xnxx.com", "*.xhamster.com", "*.xhamsterlive.com", "*.redtube.com",
        "*.youporn.com", "*.youjizz.com", "*.eporner.com", "*.spankbang.com",
        "*.tube8.com", "*.chaturbate.com", "*.onlyfans.com", "*.brazzers.com",
        "*.nhentai.net", "*.tipsnetbd.com", "*.viralbd.com", "*.sabitabhabi.com"
    )

    // Allowed supporting domains for Web CDN, font assets, and cloud workers
    val BUILTIN_SUPPORTING_DOMAINS: Set<String> = setOf(
        // Google Fonts & Web Typography
        "fonts.googleapis.com", "*.fonts.googleapis.com",
        "fonts.gstatic.com", "*.fonts.gstatic.com",
        "gstatic.com", "*.gstatic.com", "ssl.gstatic.com",

        // Cloudflare CDN, Workers & Turnstile Verification
        "cdnjs.cloudflare.com", "*.cloudflare.com", "cloudflare.com",
        "cloudflareinsights.com", "*.cloudflareinsights.com",
        "challenges.cloudflare.com", "*.challenges.cloudflare.com",
        "boimatebd.workers.dev", "medical-contents.abdursakib.workers.dev",

        // jsDelivr CDN & Bootstrap Assets
        "cdn.jsdelivr.net", "*.jsdelivr.net", "jsdelivr.net",
        "*.bootstrapcdn.com", "stackpath.bootstrapcdn.com",
        "cdn.plyr.io", "*.plyr.io",

        // Amazon CloudFront & AWS S3
        "*.cloudfront.net", "cloudfront.net",
        "*.amazonaws.com", "*.s3.amazonaws.com",

        // Supabase Backend & Database
        "*.supabase.co", "supabase.co",
        "*.supabase.in", "supabase.in",

        // Firebase Auth & Cloud Firestore
        "*.firebaseapp.com", "firebaseapp.com",
        "*.web.app", "web.app",
        "*.firebaseio.com", "firebaseio.com",

        // Standard Auth SSO Providers (Google, Apple, Microsoft, GitHub)
        "appleid.apple.com", "*.appleid.apple.com",
        "login.microsoftonline.com", "*.login.microsoftonline.com",
        "login.live.com", "*.login.live.com",
        "github.com", "*.github.com",

        // Supporting Web CDN, Image Hosts & Asset Libraries
        "unpkg.com", "*.unpkg.com",
        "*.b-cdn.net", "*.digitaloceanspaces.com",
        "i.imgur.com", "*.imgur.com",

        // Google APIs & Direct Drive Downloads (PDF, Videos, Documents)
        "googleusercontent.com", "*.googleusercontent.com",
        "usercontent.google.com", "*.usercontent.google.com",
        "apis.google.com", "accounts.google.com", "clients6.google.com",
        "notebooklm-pa.googleapis.com", "content-push.googleapis.com", "csp.withgoogle.com",
        "alkali-coba-pa.googleapis.com", "alkali-pa.googleapis.com", "alkalicoba-pa.googleapis.com",
        "generativelanguage.googleapis.com", "*.generativelanguage.googleapis.com",
        "proactivebackend-pa.googleapis.com", "*.proactivebackend-pa.googleapis.com",
        "bard.google.com", "*.bard.google.com",
        "myaccount.google.com", "*.myaccount.google.com",
        "ogs.google.com", "*.ogs.google.com",
        "ogads-pa.googleapis.com", "*.ogads-pa.googleapis.com",
        "googleapis.com", "*.googleapis.com",
        "drive.usercontent.google.com", "*.drive.usercontent.google.com",
        "docs.googleusercontent.com", "*.docs.googleusercontent.com"
    )

    // Downloadable educational file extensions
    val DOWNLOAD_EXTENSIONS: Set<String> = setOf(
        // Documents & eBooks
        "pdf", "epub", "mobi", "djvu", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "txt", "rtf", "odt", "csv",
        // Compressed archives
        "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso",
        // Audio & Video lectures
        "mp4", "mkv", "avi", "mov", "webm", "mp3", "m4a", "wav", "aac", "flac", "opus", "ogg",
        // Medical imaging & scientific data
        "dcm", "nii", "tsv", "json", "xml"
    )

    val BLOCKED_DOWNLOAD_EXTENSIONS: Set<String> = setOf(
        "apk", "xapk", "apks", "aab", "html", "htm", "svg", "js", "mjs", "dex", "jar", "sh"
    )

    private val BLOCKED_PACKAGE_EXTENSIONS: Set<String> = setOf(
        "apk", "xapk", "apks", "aab", "dex", "jar", "sh"
    )

    private val DOCUMENT_FETCH_DESTS: Set<String> = setOf(
        "document", "iframe", "frame", "fencedframe", "embed", "object"
    )

    // Categorically forbidden domains: search engines, social media feeds, adult content
    val CATEGORICAL_BLOCKED_HOSTS: Set<String> = setOf(
        "bing.com", "duckduckgo.com", "yahoo.com", "yandex.com", "yandex.ru", "ecosia.org",
        "qwant.com", "startpage.com", "naver.com", "daum.net", "baidu.com", "brave.com",
        "ask.com", "aol.com",
        "sogou.com", "sogou.net", "seznam.cz", "kagi.com", "mojeek.com", "swisscows.com",
        "metager.de", "yep.com", "you.com", "phind.com", "perplexity.ai", "komo.ai",
        "andisearch.com", "360.cn", "so.com", "nifty.com",
        "facebook.com", "fb.com", "instagram.com", "threads.net", "threads.com", "twitter.com", "x.com", "t.co",
        "tiktok.com", "reddit.com", "redd.it", "snapchat.com", "pinterest.com", "pin.it",
        "linkedin.com", "discord.com", "discord.gg", "whatsapp.com", "whatsapp.net",
        "twitch.tv", "tumblr.com", "mastodon.social", "bsky.app", "vk.com", "ok.ru",
        "wechat.com", "weibo.com", "quora.com", "medium.com", "kooapp.com",
        "pornhub.com", "xvideos.com", "xvideos2.com", "xnxx.com", "xhamster.com", "xhamsterlive.com", "redtube.com",
        "youporn.com", "youjizz.com", "eporner.com", "spankbang.com", "tube8.com",
        "chaturbate.com", "onlyfans.com", "brazzers.com", "rule34.xxx", "nhentai.net",
        "tipsnetbd.com", "viralbd.com", "sabitabhabi.com"
    )


    // Video-sharing & streaming platforms permanently blocked (Vimeo-type & peers)
    val VIDEO_SHARING_HOSTS: Set<String> = setOf(
        "vimeo.com", "vimeocdn.com", "vimeo.akamaized.net",
        "dailymotion.com", "dai.ly", "dmcdn.net",
        "rumble.com", "odysee.com", "lbry.tv", "bitchute.com",
        "bilibili.com", "b23.tv", "bilivideo.com",
        "streamable.com", "kick.com", "dlive.tv", "trovo.live",
        "veoh.com", "metacafe.com", "rutube.ru",
        "youku.com", "tudou.com", "iqiyi.com", "iq.com",
        "coub.com", "viddler.com", "dtube.video", "d.tube",
        "peer.tube", "peertube.tv", "joinpeertube.org",
        "v.qq.com", "niconico.jp", "nicovideo.jp", "vkvideo.ru",
        "brightcove.com", "brightcove.net", "wistia.com", "wistia.net",
        "vidyard.com", "sproutvideo.com", "loom.com",
        "twitch.tv", "ttvnw.net", "jtvnw.net",
        "tiktok.com", "tiktokcdn.com", "tiktokv.com", "byteoversea.com"
    )

    fun isVideoSharingHost(hostRaw: String?): Boolean {
        if (hostRaw.isNullOrBlank()) return false
        val host = hostRaw.trim().lowercase(Locale.US).split(":")[0].trimEnd('.')
        if (host.isEmpty()) return false
        for (blocked in VIDEO_SHARING_HOSTS) {
            if (host == blocked || host.endsWith(".$blocked")) return true
        }
        if (host.startsWith("peertube.") || host.contains(".peertube.")) return true
        return false
    }

    // Pattern for Google service check
    private val GOOGLE_SEARCH_PATTERN = Pattern.compile("(?:^|\\.)google\\.[a-z]{2,}(?:\\.[a-z]{2,})?$")
    private val ADULT_LABEL_PATTERN = Pattern.compile("(?:^|[.-])(adult|porn|porno|xxx|sex|hentai|nsfw|nude)(?:[.-]|$)")

    private val GOOGLE_SERVICE_EXCEPTIONS = setOf(
        "notebooklm.google.com", "notebook.google.com", "notebook.google",
        "gemini.google.com", "bard.google.com",
        "accounts.google.com", "myaccount.google.com", "ogs.google.com",
        "clients6.google.com", "apis.google.com",
        "drive.google.com", "docs.google.com", "drive.usercontent.google.com",
        "docs.googleusercontent.com"
    )

    private val customBlockedHosts = mutableSetOf<String>()

    @Synchronized
    internal fun setCustomBlockedHosts(hosts: Set<String>) {
        customBlockedHosts.clear()
        customBlockedHosts.addAll(
            hosts.map { it.trim().lowercase(Locale.US).trimEnd('.') }.filter { it.isNotEmpty() }
        )
    }

    @Synchronized
    internal fun addCustomDomain(domain: String) {
        val clean = domain.trim().lowercase(Locale.US).trimEnd('.')
        if (clean.isNotEmpty()) {
            customBlockedHosts.add(clean)
        }
    }

    @Synchronized
    internal fun clearCustomDomains() {
        customBlockedHosts.clear()
    }

    private fun normalizeHost(rawHost: String?): String? {
        val cleaned = rawHost?.trim()?.lowercase(Locale.US)?.trimEnd('.')
        if (cleaned.isNullOrEmpty()) return null
        val unicodeHost = try {
            IDN.toUnicode(cleaned)
        } catch (_: Exception) {
            cleaned
        }
        return unicodeHost.trim().lowercase(Locale.US).trimEnd('.').ifEmpty { null }
    }

    private fun hasExplicitUrlHit(rawUrl: String): Boolean {
        val uLower = rawUrl.lowercase(Locale.US)
        if (FocusInputFilter.explicitHit(uLower) != null) return true
        val decoded = try {
            URLDecoder.decode(rawUrl, "UTF-8").lowercase(Locale.US)
        } catch (_: Exception) {
            return false
        }
        return decoded != uLower && FocusInputFilter.explicitHit(decoded) != null
    }

    private fun isBlockedDataOrBlobUri(uLower: String): Boolean {
        if (uLower.startsWith("data:")) {
            val mediaType = uLower.removePrefix("data:")
                .trimStart()
                .substringBefore(';')
                .substringBefore(',')
                .replace(Regex("\\s+"), "")
            return mediaType == "text/html" ||
                mediaType == "image/svg+xml" ||
                mediaType == "application/xhtml+xml" ||
                mediaType == "text/xml" ||
                mediaType == "application/xml"
        }
        return false
    }

    fun isHostBlocked(hostRaw: String?): Boolean {
        if (hostRaw.isNullOrBlank()) return false
        val host = hostRaw.trim().lowercase(Locale.US).split(":")[0].trimEnd('.')
        if (host.isEmpty()) return false

        if (STUDY_BLOCKED_HOSTS.contains(host) || isVideoSharingHost(host)) {
            return true
        }

        synchronized(this) {
            if (customBlockedHosts.contains(host)) {
                return true
            }
            for (custom in customBlockedHosts) {
                if (custom.startsWith("*.")) {
                    val base = custom.substring(1)
                    if (host.endsWith(base)) return true
                } else if (host == custom || host.endsWith(".$custom")) {
                    return true
                }
            }
        }

        if (DomainBlocklistRepository.getInstanceOrNull()?.isDomainBlocked(host) == true) {
            return true
        }

        // Check Google country search domains while preserving NotebookLM, sign-in, and Drive download endpoints
        if (!GOOGLE_SERVICE_EXCEPTIONS.contains(host) &&
            !host.endsWith(".googleusercontent.com") &&
            !host.endsWith(".usercontent.google.com") &&
            GOOGLE_SEARCH_PATTERN.matcher(host).find()
        ) {
            return true
        }

        // Block any search domain
        val parts = host.split(".")
        if (parts.contains("search") || parts.contains("websearch")) {
            return true
        }

        // Catch obvious adult labels in domain
        if (ADULT_LABEL_PATTERN.matcher(host).find()) {
            return true
        }

        // Check wildcards
        for (pattern in STUDY_BLOCKED_WILDCARDS) {
            val base = pattern.substring(1) // e.g. ".youtube.com"
            if (host.endsWith(base) && host != pattern.substring(2)) {
                return true
            }
        }

        return false
    }

    fun isYoutubeHost(hostRaw: String?): Boolean {
        if (hostRaw.isNullOrBlank()) return false
        val host = hostRaw.trim().lowercase(Locale.US).split(":")[0].trimEnd('.')
        return host == "youtu.be" || host.endsWith(".youtu.be") ||
            host == "youtube.com" || host.endsWith(".youtube.com") ||
            host == "youtube-nocookie.com" || host.endsWith(".youtube-nocookie.com") ||
            host == "ytimg.com" || host.endsWith(".ytimg.com") ||
            host == "googlevideo.com" || host.endsWith(".googlevideo.com")
    }

    fun parseUriHostAndPath(rawUrl: String): Pair<String?, String?> {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return Pair(null, null)

        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.US)
            if (scheme != "http" && scheme != "https") {
                return Pair(null, null)
            }
            val rawAuthority = uri.rawAuthority
            if (uri.rawUserInfo != null || rawAuthority == null || rawAuthority.contains('@') || rawAuthority.contains('\\')) {
                return Pair(null, null)
            }
            val host = normalizeHost(uri.host)
            if (host.isNullOrEmpty()) Pair(null, null) else Pair(host, uri.path)
        } catch (_: Exception) {
            // Regex fallback if URI constructor rejects special characters in path/query
            val match = Regex("^[hH][tT][tT][pP][sS]?://([^/?#\\\\]+)([^?#]*)").find(trimmed)
            if (match != null) {
                val authority = match.groupValues[1]
                if (authority.contains('@')) return Pair(null, null)
                val rawHost = if (authority.startsWith("[")) {
                    val endBracket = authority.indexOf(']')
                    if (endBracket == -1) return Pair(null, null)
                    authority.substring(0, endBracket + 1)
                } else {
                    authority.substringBefore(":")
                }
                val host = normalizeHost(rawHost)
                if (host.isNullOrEmpty()) Pair(null, null) else Pair(host, match.groupValues[2])
            } else {
                Pair(null, null)
            }
        }
    }

    fun matchesHostPattern(host: String, pattern: String): Boolean {
        val p = pattern.trim().lowercase(Locale.US).trimEnd('.')
        val h = host.trim().lowercase(Locale.US).trimEnd('.')
        if (p.isEmpty() || h.isEmpty()) return false
        if (p == h) return true
        if (p.startsWith("*.")) {
            val suffix = p.substring(1) // .domain.com
            return h.endsWith(suffix)
        }
        return h.endsWith(".$p")
    }

    fun isCategoricallyForbidden(host: String): Boolean {
        val h = host.trim().lowercase(Locale.US).split(":")[0].trimEnd('.')
        if (h.isEmpty()) return false

        // Check adult domain regex
        if (ADULT_LABEL_PATTERN.matcher(h).find()) return true

        // Check search engine keywords in domain
        val parts = h.split(".")
        if (parts.contains("search") || parts.contains("websearch")) return true
        if (GOOGLE_SEARCH_PATTERN.matcher(h).find() &&
            !GOOGLE_SERVICE_EXCEPTIONS.contains(h) &&
            !h.endsWith(".googleusercontent.com") &&
            !h.endsWith(".usercontent.google.com")
        ) {
            return true
        }

        // Check against known search engines, social networks, and adult platforms
        if (isVideoSharingHost(h)) return true

        for (blocked in CATEGORICAL_BLOCKED_HOSTS) {
            if (h == blocked || h.endsWith(".$blocked")) return true
        }

        return false
    }

    private fun isGoogleDriveDirectDownload(host: String, path: String?, uLower: String): Boolean {
        val isDriveOrDocs = host == "drive.google.com" || host.endsWith(".drive.google.com") ||
            host == "docs.google.com" || host.endsWith(".docs.google.com") ||
            host == "drive.usercontent.google.com" || host.endsWith(".drive.usercontent.google.com") ||
            host.endsWith(".googleusercontent.com") || host.endsWith(".usercontent.google.com")

        if (!isDriveOrDocs) return false

        val p = (path ?: "").lowercase(Locale.US)
        if (p.contains("/view") || p.contains("/preview") || p.contains("/file/d/")) {
            return false
        }
        val query = uLower.substringAfter("?", "")
        val hasExportDownload = query.split("&").any { it == "export=download" }
        val isUsercontentDownload = host == "drive.usercontent.google.com" && p == "/download" && query.split("&").any { it.startsWith("id=") }
        return hasExportDownload || isUsercontentDownload || uLower.contains("uc?export=download")
    }

    private fun extractPathExtension(path: String?): String {
        val cleanPath = (path ?: "").split("?")[0].split("#")[0].trim().lowercase(Locale.US)
        val lastSegment = cleanPath.substringAfterLast('/', cleanPath)
        val dotIndex = lastSegment.lastIndexOf('.')
        if (dotIndex == -1 || dotIndex >= lastSegment.length - 1) return ""
        return lastSegment.substring(dotIndex + 1)
    }

    private fun extractQueryFilenameExtension(uLower: String): String {
        val nameMatch = Regex("[?&](?:name|filename|file)=([^&#]+)").find(uLower) ?: return ""
        val fileName = try {
            URLDecoder.decode(nameMatch.groupValues[1], "UTF-8")
        } catch (_: Exception) {
            nameMatch.groupValues[1]
        }
        val cleanName = fileName.trim().lowercase(Locale.US)
        val dotIndex = cleanName.lastIndexOf('.')
        if (dotIndex == -1 || dotIndex >= cleanName.length - 1) return ""
        return cleanName.substring(dotIndex + 1)
    }

    fun isDangerousDownloadExtension(ext: String?): Boolean {
        if (ext.isNullOrBlank()) return false
        return BLOCKED_DOWNLOAD_EXTENSIONS.contains(ext.trim().lowercase(Locale.US).trimStart('.'))
    }

    fun hasDangerousDownloadExtension(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val u = rawUrl.trim()
        val uLower = u.lowercase(Locale.US)
        val (_, path) = parseUriHostAndPath(u)
        val pathExt = extractPathExtension(path)
        if (pathExt.isNotEmpty() && BLOCKED_DOWNLOAD_EXTENSIONS.contains(pathExt)) {
            return true
        }
        val queryExt = extractQueryFilenameExtension(uLower)
        return queryExt.isNotEmpty() && BLOCKED_DOWNLOAD_EXTENSIONS.contains(queryExt)
    }

    private fun hasDownloadQueryIndicators(uLower: String): Boolean {
        if (uLower.contains("export=download") ||
            uLower.contains("response-content-disposition=attachment") ||
            uLower.contains("/server/gotodl") ||
            uLower.contains("/server/download")
        ) {
            return true
        }
        val ext = extractQueryFilenameExtension(uLower)
        return ext.isNotEmpty() && !BLOCKED_DOWNLOAD_EXTENSIONS.contains(ext) && DOWNLOAD_EXTENSIONS.contains(ext)
    }

    /**
     * Determines whether a URL is a downloadable educational resource (PDF, video, audio, archive, doc).
     * Prevents search engines, social media, adult sites, and dangerous file types from being treated as downloads.
     */
    fun isDownloadableUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val u = rawUrl.trim()
        val uLower = u.lowercase(Locale.US)

        // 1. Explicit content in URL is forbidden
        if (hasExplicitUrlHit(u)) {
            return false
        }

        val (host, path) = parseUriHostAndPath(u)
        if (host.isNullOrEmpty()) return false

        // 2. Absolutely forbidden hosts (Adult, search engines, social media feeds)
        if (isCategoricallyForbidden(host)) {
            return false
        }

        val pathExt = extractPathExtension(path)
        val queryExt = extractQueryFilenameExtension(uLower)
        if (BLOCKED_DOWNLOAD_EXTENSIONS.contains(pathExt) || BLOCKED_DOWNLOAD_EXTENSIONS.contains(queryExt)) {
            return false
        }

        // 3. Google Drive / Docs direct binary download endpoints or query indicators
        if (isGoogleDriveDirectDownload(host, path, uLower) || hasDownloadQueryIndicators(uLower)) {
            return true
        }

        // 4. File extension in URL path
        return pathExt.isNotEmpty() && DOWNLOAD_EXTENSIONS.contains(pathExt)
    }

    fun isDocumentOrFrameNavigation(requestHeaders: Map<String, String>?): Boolean {
        if (requestHeaders.isNullOrEmpty()) return false
        var secFetchDest: String? = null
        var secFetchMode: String? = null
        var accept: String? = null
        for ((k, v) in requestHeaders) {
            when (k.lowercase(Locale.US)) {
                "sec-fetch-dest" -> secFetchDest = v.trim().lowercase(Locale.US)
                "sec-fetch-mode" -> secFetchMode = v.trim().lowercase(Locale.US)
                "accept" -> accept = v.lowercase(Locale.US)
            }
        }
        if (secFetchDest != null) {
            return DOCUMENT_FETCH_DESTS.contains(secFetchDest)
        }
        if (secFetchMode == "navigate") {
            return true
        }
        return accept != null && accept.contains("text/html")
    }

    fun isSubframeRequestPermitted(
        uriString: String?,
        approvedHosts: Set<String>,
        requestHeaders: Map<String, String>? = null,
        telegramMode: Boolean = false
    ): Boolean {
        if (uriString.isNullOrBlank()) return false
        val u = uriString.trim()
        val uLower = u.lowercase(Locale.US)

        if (uLower == "about:blank" || uLower == "about:srcdoc") return true
        if (uLower.startsWith("file://")) return false
        if (uLower.startsWith("data:") || uLower.startsWith("blob:")) {
            return !isBlockedDataOrBlobUri(uLower)
        }

        if (hasExplicitUrlHit(u)) return false

        val (host, path) = parseUriHostAndPath(u)
        if (host.isNullOrEmpty()) return false

        if (host == "appassets.androidplatform.net") {
            val assetPath = path ?: ""
            return telegramMode && (
                assetPath.startsWith("/assets/telegram-web-k/") ||
                    assetPath.startsWith("/assets/audio/") ||
                    assetPath.startsWith("/assets/fonts/") ||
                    assetPath.startsWith("/assets/img/") ||
                    assetPath.startsWith("/assets/tgs/")
                )
        }

        if (isCategoricallyForbidden(host) || isYoutubeHost(host)) return false

        val directDriveDownload = isGoogleDriveDirectDownload(host, path, uLower)
        if (isHostBlocked(host) && !directDriveDownload) return false

        if (isDocumentOrFrameNavigation(requestHeaders)) {
            return isNavPermitted(u, approvedHosts, telegramMode, mainFrame = false)
        }

        return true
    }

    /**
     * Determines whether a URI is permitted to be navigated to or loaded as a resource.
     * Evaluates input filter, blocked categories, allowlist, and Telegram destinations.
     */
    fun isNavPermitted(
        uriString: String?,
        approvedHosts: Set<String>,
        telegramMode: Boolean = false,
        mainFrame: Boolean = true
    ): Boolean {
        if (uriString.isNullOrBlank()) return false
        val u = uriString.trim()
        val uLower = u.lowercase(Locale.US)

        // Safe browser internal schemes (block about:blank / about:srcdoc on mainFrame)
        if (uLower == "about:blank" || uLower == "about:srcdoc") return !mainFrame
        if (uLower.startsWith("file://")) return false
        if (uLower.startsWith("data:") || uLower.startsWith("blob:")) {
            return !mainFrame && !isBlockedDataOrBlobUri(uLower)
        }

        // Check if explicit content keyword is contained in the URL or query parameters
        if (hasExplicitUrlHit(u)) {
            return false
        }

        val (host, path) = parseUriHostAndPath(u)
        if (host.isNullOrEmpty()) return false

        val pathExt = extractPathExtension(path)
        val queryExt = extractQueryFilenameExtension(uLower)
        if (BLOCKED_PACKAGE_EXTENSIONS.contains(pathExt) || BLOCKED_PACKAGE_EXTENSIONS.contains(queryExt)) {
            return false
        }

        if (host == "appassets.androidplatform.net") {
            val assetPath = path ?: ""
            return telegramMode && (
                assetPath.startsWith("/assets/telegram-web-k/") ||
                    assetPath.startsWith("/assets/audio/") ||
                    assetPath.startsWith("/assets/fonts/") ||
                    assetPath.startsWith("/assets/img/") ||
                    assetPath.startsWith("/assets/tgs/")
                )
        }

        // Strictly block categorical domains (Search engines, social media, adult sites)
        if (isCategoricallyForbidden(host)) {
            return false
        }

        // Categorically block YouTube unconditionally (zero exceptions)
        if (isYoutubeHost(host)) {
            return false
        }

        val directDriveDownload = isGoogleDriveDirectDownload(host, path, uLower)
        if (isHostBlocked(host) && !directDriveDownload) {
            return false
        }

        val subresourceOnlyHosts = setOf(
            "imgur.com", "*.imgur.com", "i.imgur.com",
            "github.com", "*.github.com",
            "*.firebaseapp.com", "firebaseapp.com",
            "*.firebaseio.com", "firebaseio.com",
            "*.web.app", "web.app",
            "*.supabase.co", "supabase.co",
            "*.supabase.in", "supabase.in",
            "*.unpkg.com", "unpkg.com",
            "*.jsdelivr.net", "jsdelivr.net",
            "*.googleusercontent.com", "googleusercontent.com",
            "*.cloudflare.com", "cloudflare.com",
            "*.amazonaws.com", "*.s3.amazonaws.com",
            "*.cloudfront.net", "cloudfront.net",
            "*.b-cdn.net", "*.digitaloceanspaces.com"
        )
        if (mainFrame && !directDriveDownload) {
            if (subresourceOnlyHosts.any { pattern -> matchesHostPattern(host, pattern) }) {
                if (!approvedHosts.any { pattern -> matchesHostPattern(host, pattern) }) {
                    return false
                }
            }
        }

        val allApproved = approvedHosts + BUILTIN_SUPPORTING_DOMAINS
        val approvedHost = allApproved.any { pattern -> matchesHostPattern(host, pattern) }

        // Direct Google Drive document endpoints are allowed only when they are
        // download routes. The general Drive UI remains outside the whitelist.
        if (directDriveDownload) return true

        // Never let a file extension or download query bypass the host allowlist.
        if (isDownloadableUrl(u)) return approvedHost

        // Telegram links are routed by the native parser. Only the official K
        // frontend may be a top-level page; other Telegram endpoints are
        // subresources and are available only while that mode is active.
        if (host == "web.telegram.org" || host.endsWith(".telegram.org") ||
            host == "t.me" || host.endsWith(".t.me") || host == "telegram.me"
        ) {
            if (!telegramMode) return false
            if (mainFrame) {
                val cleanPath = (path ?: "").trimEnd('/')
                return host == "web.telegram.org" &&
                    (cleanPath == "/k" || cleanPath.startsWith("/k/"))
            }
            return true
        }

        return approvedHost
    }
}

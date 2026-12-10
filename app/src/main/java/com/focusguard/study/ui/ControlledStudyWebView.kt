package com.focusguard.study.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import com.focusguard.study.filter.FocusInputFilter
import com.focusguard.study.filter.StudyDownloadInterceptor
import com.focusguard.study.filter.StudyNavigationGuard
import com.focusguard.study.telegram.TelegramDestinationInfo
import com.focusguard.study.telegram.TelegramLinkParser
import com.focusguard.study.repository.ApprovedTelegramRegistry
import com.focusguard.study.telegram.TelegramWebKGuard
import com.focusguard.ui.components.EnterSecurityPinDialog
import org.json.JSONArray
import com.focusguard.ui.theme.DarkBackground
import com.focusguard.ui.theme.DarkSurface
import com.focusguard.ui.theme.GuardGreenText
import com.focusguard.ui.theme.TextMuted
import com.focusguard.ui.theme.TextPrimary
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.Locale

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ControlledStudyWebView(
    initialUrl: String,
    approvedHosts: Set<String>,
    isTelegramMode: Boolean = false,
    isTelegramLoginFlow: Boolean = false,
    approvedTelegramPeerKeys: Set<String> = emptySet(),
    targetTelegramRoute: String = "",
    telegramSourceUrl: String = "",
    policyRevision: Int = 0,
    onTelegramLinkIntercepted: (TelegramDestinationInfo) -> Unit = {},
    onTelegramLoginCompleted: () -> Unit = {},
    onUnapprovedTelegramPeer: (String, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
    onExplicitAttempt: (String) -> Unit = {},
    onTitleChanged: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var loadProgress by remember { mutableFloatStateOf(0f) }
    var isLoading by remember { mutableStateOf(true) }
    var customVideoView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var lastPolicyRevision by remember { mutableIntStateOf(policyRevision) }
    val latestApprovedTelegramPeerKeys by rememberUpdatedState(approvedTelegramPeerKeys)
    val latestOnExplicitAttempt by rememberUpdatedState(onExplicitAttempt)
    var lastInjectedApprovedKeys by remember { mutableStateOf(approvedTelegramPeerKeys) }
    var fileChooserCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val activePopupWebViews = remember { mutableListOf<WebView>() }
    var popupOverlayWebView by remember { mutableStateOf<WebView?>(null) }
    var popupOverlayHost by remember { mutableStateOf("Sign In") }
    var pendingApprovalToken by remember { mutableStateOf<String?>(null) }
    var pendingApprovalTitle by remember { mutableStateOf("") }
    var pendingApprovalUrl by remember { mutableStateOf("") }

    fun destroyPopupWebView(popup: WebView) {
        if (popupOverlayWebView === popup) {
            popupOverlayWebView = null
        }
        activePopupWebViews.remove(popup)
        try {
            CookieManager.getInstance().flush()
        } catch (_: Exception) {}
        popup.post {
            try {
                popup.stopLoading()
                popup.webChromeClient = null
                popup.webViewClient = WebViewClient()
                popup.loadUrl("about:blank")
                (popup.parent as? ViewGroup)?.removeView(popup)
                popup.removeAllViews()
                popup.destroy()
            } catch (_: Exception) {}
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = fileChooserCallback
        fileChooserCallback = null
        if (result.resultCode == Activity.RESULT_OK) {
            val intent = result.data
            val uris: Array<Uri>? = when {
                intent?.clipData != null -> {
                    val clipData = intent.clipData ?: return@rememberLauncherForActivityResult
                    Array(clipData.itemCount) { i -> clipData.getItemAt(i).uri }
                }
                intent?.data != null -> {
                    arrayOf(intent.data!!)
                }
                else -> null
            }
            cb?.onReceiveValue(uris)
        } else {
            cb?.onReceiveValue(null)
        }
    }

    BackHandler(enabled = popupOverlayWebView != null) {
        val activePopup = popupOverlayWebView
        if (activePopup != null) {
            if (activePopup.canGoBack()) {
                activePopup.goBack()
            } else {
                destroyPopupWebView(activePopup)
            }
        }
    }

    val activeApprovalToken = pendingApprovalToken
    if (activeApprovalToken != null) {
        EnterSecurityPinDialog(
            onPinVerified = {
                val ctx = webViewInstance?.context ?: return@EnterSecurityPinDialog
                val cleanToken = activeApprovalToken.trim()
                val isNumeric = cleanToken.matches(Regex("-?\\d+"))
                val cleanUsername = if (!isNumeric) cleanToken.removePrefix("@").lowercase(Locale.US) else null
                val registry = ApprovedTelegramRegistry(ctx)
                registry.approveDestination(
                    rawPeerId = cleanToken.removePrefix("@"),
                    peerType = "channel",
                    displayTitle = pendingApprovalTitle.ifBlank { cleanToken },
                    username = cleanUsername,
                    sourceUrl = pendingApprovalUrl.ifBlank { null }
                )
                val updatedKeys = buildSet {
                    addAll(latestApprovedTelegramPeerKeys)
                    registry.loadApprovedDestinations().forEach { dest ->
                        add(dest.webkPeerId)
                        add(dest.peerId)
                        dest.username?.let { u -> add("@$u") }
                    }
                }
                val tokensJson = JSONArray(TelegramWebKGuard.normalizeApprovedTokens(updatedKeys)).toString()
                val jsUpdate = "(function(){var arr=" + tokensJson + ";window.__fgTelegramApproved=window.__fgTelegramApproved||{};for(var i=0;i<arr.length;i++){window.__fgTelegramApproved[String(arr[i]).toLowerCase()]=true;}if(typeof window.__fgTelegramGuardEnforce==='function'){window.__fgTelegramGuardEnforce();}})();"
                webViewInstance?.evaluateJavascript(jsUpdate, null)
                Toast.makeText(
                    ctx,
                    "Approved: ${pendingApprovalTitle.ifBlank { cleanToken }}. You can now join/open it.",
                    Toast.LENGTH_SHORT
                ).show()
                pendingApprovalToken = null
                pendingApprovalTitle = ""
                pendingApprovalUrl = ""
            },
            onCancel = {
                webViewInstance?.context?.let { ctx ->
                    Toast.makeText(
                        ctx,
                        "Focus Guard: Admin approval required to join new channels/groups.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                pendingApprovalToken = null
                pendingApprovalTitle = ""
                pendingApprovalUrl = ""
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            fileChooserCallback?.onReceiveValue(null)
            fileChooserCallback = null
            customViewCallback?.onCustomViewHidden()
            customViewCallback = null
            customVideoView = null
            val popups = activePopupWebViews.toList()
            activePopupWebViews.clear()
            popups.forEach { popup ->
                try {
                    popup.stopLoading()
                    popup.webChromeClient = null
                    popup.webViewClient = WebViewClient()
                    popup.loadUrl("about:blank")
                    (popup.parent as? ViewGroup)?.removeView(popup)
                    popup.removeAllViews()
                    popup.destroy()
                } catch (_: Exception) {}
            }
        }
    }

    Box(modifier = modifier.fillMaxSize().background(DarkBackground)) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (isLoading && loadProgress < 1f) {
                LinearProgressIndicator(
                    progress = { loadProgress },
                    color = GuardGreenText,
                    modifier = Modifier.fillMaxWidth().height(3.dp)
                )
            }

            AndroidView(
                factory = { ctx ->
                    val appCtx = ctx.applicationContext
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )

                        val downloadMgr = StudyDownloadManager(appCtx)
                        val twebAssetsHandler = WebViewAssetLoader.AssetsPathHandler(appCtx)
                        val webAssetLoader = WebViewAssetLoader.Builder()
                            .addPathHandler("/assets/telegram-web-k/", object : WebViewAssetLoader.PathHandler {
                                override fun handle(path: String): WebResourceResponse? {
                                    return if (path.startsWith("assets/")) {
                                        twebAssetsHandler.handle("focus-web-public/${path.removePrefix("assets/")}")
                                    } else {
                                        twebAssetsHandler.handle("telegram-web-k/$path")
                                    }
                                }
                            })
                            .addPathHandler("/assets/", object : WebViewAssetLoader.PathHandler {
                                override fun handle(path: String): WebResourceResponse? {
                                    return twebAssetsHandler.handle("focus-web-public/$path")
                                }
                            })
                            .build()
                        val controlledWebView = this

                        fun currentPageAllowed(): Boolean = StudyNavigationGuard.isNavPermitted(
                            controlledWebView.url,
                            approvedHosts,
                            isTelegramMode
                        )

                        fun telegramFrontendActive(): Boolean = isTelegramMode &&
                            Uri.parse(controlledWebView.url ?: "").host.equals("appassets.androidplatform.net", ignoreCase = true)

                        settings.apply {
                            javaScriptEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = false
                            domStorageEnabled = true
                            databaseEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            cacheMode = WebSettings.LOAD_DEFAULT
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            setSupportMultipleWindows(true)
                            javaScriptCanOpenWindowsAutomatically = true

                            // Custom User-Agent to ensure modern Web K compatibility and HTML5 video streaming
                            userAgentString = "Mozilla/5.0 (Linux; Android 15; SM-A356E) AppleWebKit/537.36 " +
                                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        }

                        // Enable persistent cookies
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        val swAssetLoader = if (isTelegramMode) webAssetLoader else null
                        val swApprovedHosts = approvedHosts.toSet()
                        ServiceWorkerController.getInstance().setServiceWorkerClient(
                            object : ServiceWorkerClient() {
                                override fun shouldInterceptRequest(request: WebResourceRequest?): WebResourceResponse? {
                                    val requestUrl = request?.url ?: return null
                                    val urlStr = requestUrl.toString()
                                    if (isTelegramMode && requestUrl.host.equals("appassets.androidplatform.net", true)) {
                                        return swAssetLoader?.shouldInterceptRequest(requestUrl)
                                    }
                                    val permitted = if (request.isForMainFrame) {
                                        StudyNavigationGuard.isNavPermitted(
                                            urlStr,
                                            swApprovedHosts,
                                            telegramMode = isTelegramMode,
                                            mainFrame = true
                                        )
                                    } else {
                                        StudyNavigationGuard.isSubframeRequestPermitted(
                                            urlStr,
                                            swApprovedHosts,
                                            request.requestHeaders,
                                            telegramMode = isTelegramMode
                                        )
                                    }
                                    if (!permitted) {
                                        return WebResourceResponse(
                                            "text/plain",
                                            "UTF-8",
                                            403,
                                            "Forbidden",
                                            emptyMap(),
                                            ByteArrayInputStream(ByteArray(0))
                                        )
                                    }
                                    return null
                                }
                            }
                        )

                        // Download listener for PDFs, documents, videos, and blobs
                        setDownloadListener { url, userAgent, contentDisposition, mimetype, contentLength ->
                            if (url.startsWith("blob:", ignoreCase = true)) {
                                if (!currentPageAllowed()) {
                                    Toast.makeText(appCtx, "Download blocked by policy", Toast.LENGTH_SHORT).show()
                                    return@setDownloadListener
                                }
                                val safeBlobUrl = JSONObject.quote(url)
                                evaluateJavascript(
                                    """
                                    (function() {
                                      fetch($safeBlobUrl)
                                        .then(function(res) { return res.blob(); })
                                        .then(function(blob) {
                                          var reader = new FileReader();
                                          reader.onloadend = function() {
                                            if (window.StudyDownloadBridge) {
                                              window.StudyDownloadBridge.saveBlob(reader.result, '', blob.type);
                                            }
                                          };
                                          reader.readAsDataURL(blob);
                                        });
                                    })();
                                    """.trimIndent(),
                                    null
                                )
                            } else {
                                val explicitHit = FocusInputFilter.explicitHit(url)
                                if (explicitHit != null) {
                                    onExplicitAttempt(explicitHit)
                                    Toast.makeText(appCtx, "Download blocked: explicit content detected", Toast.LENGTH_SHORT).show()
                                    return@setDownloadListener
                                }
                                if (!StudyNavigationGuard.isNavPermitted(url, approvedHosts, isTelegramMode)) {
                                    Toast.makeText(appCtx, "Download URL blocked by policy", Toast.LENGTH_SHORT).show()
                                    return@setDownloadListener
                                }
                                downloadMgr.startDownload(url, userAgent, contentDisposition, mimetype, contentLength)
                            }
                        }

                        // Native JavaScript bridge for in-page blob and intent downloads
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun saveBlob(base64Data: String, fileName: String?, mimeType: String?) {
                                    post {
                                        if (currentPageAllowed()) {
                                            downloadMgr.saveBlob(base64Data, fileName, mimeType)
                                        }
                                    }
                                }

                                @JavascriptInterface
                                fun triggerDownload(url: String, fileName: String?) {
                                    post {
                                        if (currentPageAllowed() && StudyNavigationGuard.isNavPermitted(url, approvedHosts, isTelegramMode)) {
                                            downloadMgr.startDownload(
                                                url = url,
                                                userAgent = settings.userAgentString,
                                                preferredFileName = fileName
                                            )
                                        } else {
                                            Toast.makeText(appCtx, "Download URL blocked by policy", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            },
                            StudyDownloadInterceptor.JS_BRIDGE_NAME
                        )

                        // Native JavaScript bridge for Focus Input Filter
                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onExplicitAttempt(detectedWord: String) {
                                    post {
                                        latestOnExplicitAttempt(detectedWord)
                                    }
                                }
                            },
                            "FocusInputBridge"
                        )

                        // This bridge exists only on the app-bundled Telegram frontend.
                        if (isTelegramMode) addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onLoginSuccess() {
                                    post {
                                        if (isTelegramLoginFlow && telegramFrontendActive()) {
                                            onTelegramLoginCompleted()
                                        }
                                    }
                                }

                                @JavascriptInterface
                                fun isPeerApproved(peerId: String, peerType: String): Boolean {
                                    if (isTelegramLoginFlow) return true
                                    return latestApprovedTelegramPeerKeys.contains("$peerType:$peerId")
                                }

                                @JavascriptInterface
                                fun onBlockedPeer(peerId: String, peerType: String, title: String, username: String, sourceUrl: String) {
                                    post {
                                        if (telegramFrontendActive() && !isTelegramLoginFlow) {
                                            onUnapprovedTelegramPeer(
                                                peerId,
                                                peerType,
                                                title,
                                                username,
                                                telegramSourceUrl.ifBlank { sourceUrl }
                                            )
                                        }
                                    }
                                }
                            },
                            "FocusGuardStudyBridge"
                        )

                        // Native JavaScript bridge for Telegram Web K Guard blocked-action feedback
                        if (isTelegramMode) addJavascriptInterface(
                            object {
                                private var lastBlockedToastAt = 0L

                                @JavascriptInterface
                                fun onBlockedAction(reason: String?) {
                                    post {
                                        val now = System.currentTimeMillis()
                                        if (now - lastBlockedToastAt < 1200L) return@post
                                        lastBlockedToastAt = now
                                        val clean = reason?.trim().orEmpty()
                                        val toastText = when {
                                            clean.isEmpty() -> TelegramWebKGuard.DEFAULT_BLOCKED_TOAST
                                            clean.startsWith("Focus Guard:", ignoreCase = true) -> clean
                                            else -> "Focus Guard: $clean"
                                        }
                                        Toast.makeText(appCtx, toastText, Toast.LENGTH_SHORT).show()
                                    }
                                }

                                @JavascriptInterface
                                fun requestPeerApproval(token: String?, title: String?, sourceUrl: String?) {
                                    post {
                                        val cleanToken = token?.trim().orEmpty()
                                        if (cleanToken.isEmpty()) {
                                            Toast.makeText(
                                                appCtx,
                                                "Focus Guard: Admin approval (PIN) required to join new channels/groups.",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            return@post
                                        }
                                        pendingApprovalToken = cleanToken
                                        pendingApprovalTitle = title?.trim()?.takeIf { it.isNotEmpty() } ?: cleanToken
                                        pendingApprovalUrl = sourceUrl?.trim().orEmpty()
                                    }
                                }
                            },
                            TelegramWebKGuard.JS_BRIDGE_NAME
                        )

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress / 100f
                                isLoading = newProgress < 100
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank()) {
                                    onTitleChanged(title)
                                }
                            }

                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                if (customVideoView != null) {
                                    callback?.onCustomViewHidden()
                                    return
                                }
                                customVideoView = view
                                customViewCallback = callback
                            }

                            override fun onHideCustomView() {
                                val view = customVideoView
                                customVideoView = null
                                (view?.parent as? ViewGroup)?.removeView(view)
                                customViewCallback?.onCustomViewHidden()
                                customViewCallback = null
                            }

                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: FileChooserParams?
                            ): Boolean {
                                fileChooserCallback?.onReceiveValue(null)
                                fileChooserCallback = filePathCallback

                                val allowedMimeTypes = arrayOf("application/pdf", "image/*", "text/plain")
                                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "*/*"
                                    putExtra(Intent.EXTRA_MIME_TYPES, allowedMimeTypes)
                                    putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                                    if (fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                                    }
                                }

                                return try {
                                    filePickerLauncher.launch(intent)
                                    true
                                } catch (e: Exception) {
                                    Log.e("FocusGuard_StudyWeb", "Failed to launch file chooser: ${e.message}")
                                    fileChooserCallback?.onReceiveValue(null)
                                    fileChooserCallback = null
                                    false
                                }
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message?
                            ): Boolean {
                                if (!isUserGesture) return false
                                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                val popupWv = WebView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    settings.apply {
                                        javaScriptEnabled = true
                                        domStorageEnabled = true
                                        databaseEnabled = true
                                        useWideViewPort = true
                                        loadWithOverviewMode = true
                                        setSupportMultipleWindows(false)
                                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                        allowFileAccess = false
                                        allowContentAccess = false
                                        @Suppress("DEPRECATION")
                                        allowFileAccessFromFileURLs = false
                                        @Suppress("DEPRECATION")
                                        allowUniversalAccessFromFileURLs = false
                                        userAgentString = "Mozilla/5.0 (Linux; Android 15; SM-A356E) AppleWebKit/537.36 " +
                                            "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                                    }
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                                    addJavascriptInterface(
                                        object {
                                            @JavascriptInterface
                                            fun onExplicitAttempt(detectedWord: String) {
                                                post { latestOnExplicitAttempt(detectedWord) }
                                            }
                                        },
                                        "FocusInputBridge"
                                    )

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onCloseWindow(window: WebView?) {
                                            val target = window ?: this@apply
                                            destroyPopupWebView(target)
                                        }
                                    }

                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                                            val reqUri = req?.url ?: return true
                                            val popupUrl = reqUri.toString()
                                            val scheme = reqUri.scheme?.lowercase(Locale.US) ?: ""
                                            if (scheme != "http" && scheme != "https") {
                                                return true
                                            }
                                            val explicitHit = FocusInputFilter.explicitHit(popupUrl)
                                            if (explicitHit != null) {
                                                onExplicitAttempt(explicitHit)
                                                Toast.makeText(appCtx, "Navigation blocked: explicit content detected", Toast.LENGTH_SHORT).show()
                                                v?.let { destroyPopupWebView(it) }
                                                return true
                                            }
                                            if (!StudyNavigationGuard.isNavPermitted(popupUrl, approvedHosts, isTelegramMode)) {
                                                Toast.makeText(appCtx, "Navigation blocked: Unapproved domain", Toast.LENGTH_SHORT).show()
                                                v?.let { destroyPopupWebView(it) }
                                                return true
                                            }
                                            popupOverlayHost = reqUri.host ?: "Sign In"
                                            return false
                                        }

                                        override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) {
                                            super.onPageStarted(v, url, favicon)
                                            if (url != null) {
                                                val parsedHost = try { Uri.parse(url).host } catch (_: Exception) { null }
                                                if (!parsedHost.isNullOrBlank()) {
                                                    popupOverlayHost = parsedHost
                                                }
                                                if (!StudyNavigationGuard.isNavPermitted(url, approvedHosts, isTelegramMode)) {
                                                    v?.stopLoading()
                                                    Toast.makeText(appCtx, "Navigation blocked: Unapproved domain", Toast.LENGTH_SHORT).show()
                                                    v?.let { destroyPopupWebView(it) }
                                                    return
                                                }
                                            }
                                            try {
                                                v?.evaluateJavascript(FocusInputFilter.buildInputFilterJs(), null)
                                            } catch (_: Exception) {}
                                        }

                                        override fun onPageFinished(v: WebView?, url: String?) {
                                            super.onPageFinished(v, url)
                                            try {
                                                v?.evaluateJavascript(FocusInputFilter.buildInputFilterJs(), null)
                                            } catch (_: Exception) {}
                                            try {
                                                CookieManager.getInstance().flush()
                                            } catch (_: Exception) {}
                                        }

                                        override fun shouldInterceptRequest(v: WebView?, req: WebResourceRequest?): WebResourceResponse? {
                                            val reqUrl = req?.url?.toString() ?: return null
                                            val permitted = if (req.isForMainFrame) {
                                                StudyNavigationGuard.isNavPermitted(
                                                    reqUrl,
                                                    approvedHosts,
                                                    telegramMode = isTelegramMode,
                                                    mainFrame = true
                                                )
                                            } else {
                                                StudyNavigationGuard.isSubframeRequestPermitted(
                                                    reqUrl,
                                                    approvedHosts,
                                                    req.requestHeaders,
                                                    telegramMode = isTelegramMode
                                                )
                                            }
                                            if (!permitted) {
                                                return WebResourceResponse(
                                                    "text/plain",
                                                    "UTF-8",
                                                    403,
                                                    "Forbidden",
                                                    emptyMap(),
                                                    ByteArrayInputStream(ByteArray(0))
                                                )
                                            }
                                            return super.shouldInterceptRequest(v, req)
                                        }
                                    }
                                }
                                popupOverlayWebView?.let { prev -> destroyPopupWebView(prev) }
                                activePopupWebViews.add(popupWv)
                                popupOverlayHost = "Sign In"
                                popupOverlayWebView = popupWv
                                transport.webView = popupWv
                                resultMsg.sendToTarget()
                                return true
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val targetUrl = request?.url?.toString() ?: return true
                                val scheme = request.url.scheme?.lowercase(Locale.US) ?: ""

                                if (isTelegramMode && request.url.host.equals("appassets.androidplatform.net", true) &&
                                    StudyNavigationGuard.isNavPermitted(targetUrl, approvedHosts, telegramMode = true)
                                ) {
                                    return false
                                }

                                // 1. Intercept 1DM / IDM / ADM intent URLs from cloud drive indexes
                                if (scheme == "intent") {
                                    val innerHttp = StudyDownloadManager.extractInnerHttpUrlFromIntent(targetUrl)
                                    if (innerHttp != null) {
                                        if (StudyNavigationGuard.isNavPermitted(innerHttp, approvedHosts, isTelegramMode)) {
                                            downloadMgr.startDownload(innerHttp, settings.userAgentString)
                                            return true
                                        }
                                    }
                                    return true // Prevent browser escape for unknown intent targets
                                }

                                // 2. Intercept Telegram links
                                if (TelegramLinkParser.isTelegramUrl(targetUrl)) {
                                    val dest = TelegramLinkParser.parseDestination(targetUrl)
                                    if (dest != null) {
                                        if (isTelegramMode && dest.webkRouteHash == targetTelegramRoute) {
                                            return false // Allow loading the designated route inside Telegram view
                                        }
                                        onTelegramLinkIntercepted(dest)
                                        return true
                                    }
                                }

                                // 3. Intercept non-web schemes
                                if (scheme != "http" && scheme != "https") {
                                    // Disallow external application intent launching to prevent browser escape
                                    return true
                                }

                                // 3.5. Intercept explicit keywords in URL navigation or search query
                                val explicitHit = FocusInputFilter.explicitHit(targetUrl)
                                if (explicitHit != null) {
                                    onExplicitAttempt(explicitHit)
                                    Toast.makeText(
                                        appCtx,
                                        "Navigation blocked: explicit content detected",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    return true
                                }

                                // 4. Intercept downloadable educational resources & documents directly
                                if (StudyNavigationGuard.isDownloadableUrl(targetUrl)) {
                                    if (StudyNavigationGuard.isNavPermitted(targetUrl, approvedHosts, isTelegramMode)) {
                                        downloadMgr.startDownload(targetUrl, settings.userAgentString)
                                        return true // Handled via background DownloadManager, keep webpage view intact
                                    }
                                }

                                // 5. Check website allowlist
                                if (!StudyNavigationGuard.isNavPermitted(targetUrl, approvedHosts, isTelegramMode)) {
                                    Toast.makeText(
                                        appCtx,
                                        "Navigation blocked: Domain not in approved study list",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    return true
                                }

                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val uri = request?.url ?: return null
                                val urlStr = uri.toString()
                                if (isTelegramMode && uri.host.equals("appassets.androidplatform.net", true)) {
                                    return webAssetLoader.shouldInterceptRequest(uri)
                                }
                                val isMain = request.isForMainFrame
                                val permitted = if (isMain) {
                                    StudyNavigationGuard.isNavPermitted(
                                        urlStr,
                                        approvedHosts,
                                        telegramMode = isTelegramMode,
                                        mainFrame = true
                                    )
                                } else {
                                    StudyNavigationGuard.isSubframeRequestPermitted(
                                        urlStr,
                                        approvedHosts,
                                        request.requestHeaders,
                                        telegramMode = isTelegramMode
                                    )
                                }
                                if (!permitted) {
                                    return WebResourceResponse(
                                        "text/plain",
                                        "UTF-8",
                                        403,
                                        "Forbidden",
                                        emptyMap(),
                                        ByteArrayInputStream(ByteArray(0))
                                    )
                                }

                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                isLoading = true
                                // Inject input filter, download interceptor, and Telegram Web K guard at page start
                                view?.evaluateJavascript(FocusInputFilter.buildInputFilterJs(), null)
                                view?.evaluateJavascript(StudyDownloadInterceptor.buildDownloadInterceptorJs(), null)
                                if (isTelegramMode) {
                                    view?.evaluateJavascript(
                                        TelegramWebKGuard.buildGuardJs(latestApprovedTelegramPeerKeys),
                                        null
                                    )
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isLoading = false
                                // Re-assert injections on page finish
                                view?.evaluateJavascript(FocusInputFilter.buildInputFilterJs(), null)
                                view?.evaluateJavascript(StudyDownloadInterceptor.buildDownloadInterceptorJs(), null)
                                if (isTelegramMode) {
                                    view?.evaluateJavascript(
                                        TelegramWebKGuard.buildGuardJs(latestApprovedTelegramPeerKeys),
                                        null
                                    )
                                }
                            }
                        }

                        loadUrl(initialUrl)
                        webViewInstance = this
                    }
                },
                update = { view ->
                    if (policyRevision != lastPolicyRevision) {
                        lastPolicyRevision = policyRevision
                        view.reload()
                    }
                    // Refresh Telegram Web K guard if approved peer keys changed
                    if (isTelegramMode && approvedTelegramPeerKeys != lastInjectedApprovedKeys) {
                        lastInjectedApprovedKeys = approvedTelegramPeerKeys
                        view.evaluateJavascript(
                            TelegramWebKGuard.buildGuardJs(approvedTelegramPeerKeys),
                            null
                        )
                    }
                    // Update route if in Telegram mode
                    if (isTelegramMode && targetTelegramRoute.isNotEmpty() && !isTelegramLoginFlow) {
                        view.evaluateJavascript(
                            "if (location.hash !== ${JSONObject.quote(targetTelegramRoute)}) location.hash = ${JSONObject.quote(targetTelegramRoute)};",
                            null
                        )
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        val activePopup = popupOverlayWebView
        if (activePopup != null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DarkBackground)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DarkSurface)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = GuardGreenText,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = popupOverlayHost,
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { destroyPopupWebView(activePopup) },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Popup",
                            tint = TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                key(activePopup) {
                    AndroidView(
                        factory = {
                            (activePopup.parent as? ViewGroup)?.removeView(activePopup)
                            activePopup
                        },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { v ->
                            (v.parent as? ViewGroup)?.removeView(v)
                        }
                    )
                }
            }
        }

        val activeCustomView = customVideoView
        if (activeCustomView != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                key(activeCustomView) {
                    AndroidView(
                        factory = {
                            (activeCustomView.parent as? ViewGroup)?.removeView(activeCustomView)
                            activeCustomView
                        },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { view ->
                            (view.parent as? ViewGroup)?.removeView(view)
                        }
                    )
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewInstance?.apply {
                stopLoading()
                webChromeClient = null
                webViewClient = WebViewClient()
                loadUrl("about:blank")
                removeAllViews()
                destroy()
            }
            webViewInstance = null
        }
    }
}

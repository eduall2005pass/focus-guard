package com.focusguard.study.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Message
import android.view.ViewGroup
import android.webkit.*
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.focusguard.study.filter.CoolingOffEvent
import com.focusguard.study.filter.FocusInputFilter
import com.focusguard.study.filter.StudyCoolingOffManager
import com.focusguard.study.filter.StudyNavigationGuard
import com.focusguard.study.repository.StudyWebsiteRegistry
import com.focusguard.ui.theme.DarkBackground
import com.focusguard.ui.theme.DarkSurface
import com.focusguard.ui.theme.FocusGuardTheme
import com.focusguard.ui.theme.GuardGreenText
import java.io.ByteArrayInputStream
import java.util.Locale

private const val DESKTOP_FALLBACK_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

private fun isAllowedHttpScheme(rawUrl: String?): Boolean {
    if (rawUrl.isNullOrBlank()) return false
    val scheme = try {
        Uri.parse(rawUrl.trim()).scheme?.lowercase(Locale.US)
    } catch (_: Exception) {
        null
    }
    return scheme == "http" || scheme == "https"
}

private fun isGtcUrl(rawUrl: String?): Boolean {
    if (rawUrl.isNullOrBlank()) return false
    val host = try {
        Uri.parse(rawUrl.trim()).host?.trim()?.lowercase(Locale.US)?.removePrefix("www.")
    } catch (_: Exception) {
        null
    }
    return host == "guessthecase.eu.org"
}

/**
 * Restricted In-App WebView Activity for App Logins & Web Authentication.
 *
 * Provides a dedicated, secure WebView handler for ACTION_VIEW / Custom Tabs intents
 * allowing third-party apps (e.g. Live MCQ, GitHub, ChatGPT, Banking apps) to complete
 * OAuth / SSO logins (Google, Apple, Facebook, Email, etc.) even when standalone
 * general-purpose browsers (Chrome, Firefox, etc.) are restricted.
 *
 * Real-time explicit filtering protects against distracting or explicit sites,
 * while authentication flows and OAuth callback redirections are fully preserved.
 */
class RestrictedAuthWebViewActivity : ComponentActivity() {

    private var targetUrl: String = ""
    private var webView: WebView? = null
    private var cachedApprovedHosts: Set<String> = emptySet()
    private var approvedHostsState by mutableStateOf<Set<String>>(emptySet())
    private var popupBackHandler: (() -> Boolean)? = null

    private fun extractUrlFromIntent(intent: Intent?): String {
        val dataString = intent?.dataString?.trim()
        val extraText = intent?.getStringExtra(Intent.EXTRA_TEXT)?.trim()
        return when {
            !dataString.isNullOrBlank() && isAllowedHttpScheme(dataString) -> dataString
            !extraText.isNullOrBlank() && isAllowedHttpScheme(extraText) -> extraText
            else -> ""
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        targetUrl = extractUrlFromIntent(intent)
        if (targetUrl.isBlank()) {
            Toast.makeText(this, "No valid login URL provided", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val coolingOffManager = StudyCoolingOffManager.getInstance(this)
        val isCoolingOff = coolingOffManager.isCoolingOffActive()
        if (isCoolingOff && !isGtcUrl(targetUrl)) {
            Toast.makeText(this, "Focus Guard: Cooling-off mode is active. Only GTC is available.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        cachedApprovedHosts = if (isCoolingOff) {
            setOf("guessthecase.eu.org")
        } else {
            StudyWebsiteRegistry(this).getAllowedHosts()
        }
        approvedHostsState = cachedApprovedHosts
        val isAllowed = StudyNavigationGuard.isNavPermitted(targetUrl, cachedApprovedHosts, telegramMode = false)
        if (!isAllowed) {
            Toast.makeText(this, "Focus Guard: Domain not allowed ($targetUrl)", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        setContent {
            FocusGuardTheme {
                RestrictedAuthScreen(
                    initialUrl = targetUrl,
                    approvedHosts = approvedHostsState,
                    onClose = { finish() },
                    onRegisterWebView = { wv -> webView = wv },
                    onRegisterPopupBackHandler = { handler -> popupBackHandler = handler }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newUrl = extractUrlFromIntent(intent)
        if (newUrl.isNotBlank()) {
            val coolingOffManager = StudyCoolingOffManager.getInstance(this)
            val isCoolingOff = coolingOffManager.isCoolingOffActive()
            if (isCoolingOff && !isGtcUrl(newUrl)) {
                Toast.makeText(this, "Focus Guard: Cooling-off mode is active. Only GTC is available.", Toast.LENGTH_LONG).show()
                finish()
                return
            }
            cachedApprovedHosts = if (isCoolingOff) {
                setOf("guessthecase.eu.org")
            } else {
                StudyWebsiteRegistry(this).getAllowedHosts()
            }
            approvedHostsState = cachedApprovedHosts
            if (StudyNavigationGuard.isNavPermitted(newUrl, cachedApprovedHosts, telegramMode = false)) {
                targetUrl = newUrl
                webView?.loadUrl(newUrl)
            } else {
                Toast.makeText(this, "Focus Guard: Domain not allowed ($newUrl)", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (popupBackHandler?.invoke() == true) {
            return
        }
        if (webView?.canGoBack() == true) {
            webView?.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        webView?.let { wv ->
            wv.stopLoading()
            wv.webChromeClient = null
            wv.webViewClient = WebViewClient()
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.destroy()
        }
        webView = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "FocusGuard_AuthWeb"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun RestrictedAuthScreen(
    initialUrl: String,
    approvedHosts: Set<String>,
    onClose: () -> Unit,
    onRegisterWebView: (WebView) -> Unit,
    onRegisterPopupBackHandler: ((() -> Boolean)?) -> Unit
) {
    val latestApprovedHosts by rememberUpdatedState(approvedHosts)
    var currentTitle by remember { mutableStateOf("Secure Login") }
    var currentHost by remember { mutableStateOf(try { Uri.parse(initialUrl).host ?: "" } catch (_: Exception) { "" }) }
    var loadProgress by remember { mutableFloatStateOf(0f) }
    var isLoading by remember { mutableStateOf(true) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    val activePopupWebViews = remember { mutableListOf<WebView>() }
    var popupOverlayWebView by remember { mutableStateOf<WebView?>(null) }
    var popupOverlayHost by remember { mutableStateOf("Sign In") }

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

    fun handlePopupBack(): Boolean {
        val activePopup = popupOverlayWebView ?: return false
        if (activePopup.canGoBack()) {
            activePopup.goBack()
        } else {
            destroyPopupWebView(activePopup)
        }
        return true
    }

    BackHandler(enabled = popupOverlayWebView != null) {
        handlePopupBack()
    }

    DisposableEffect(Unit) {
        onRegisterPopupBackHandler { handlePopupBack() }
        onDispose {
            onRegisterPopupBackHandler(null)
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

    Scaffold(
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = currentTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (currentHost.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "Secure",
                                        tint = GuardGreenText,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = currentHost,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "Close")
                        }
                    },
                    actions = {
                        if (webViewInstance?.canGoBack() == true) {
                            IconButton(onClick = { webViewInstance?.goBack() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back"
                                )
                            }
                        }
                        IconButton(onClick = { webViewInstance?.reload() }) {
                            Icon(imageVector = Icons.Default.Refresh, contentDescription = "Reload")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = DarkSurface
                    )
                )

                if (isLoading) {
                    LinearProgressIndicator(
                        progress = { loadProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = GuardGreenText
                    )
                }
            }
        },
        containerColor = DarkBackground
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(DarkBackground)
        ) {
            AndroidView(
                factory = { ctx ->
                    val appCtx = ctx.applicationContext
                    WebView(ctx).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            javaScriptCanOpenWindowsAutomatically = true
                            setSupportMultipleWindows(true)
                            cacheMode = WebSettings.LOAD_DEFAULT
                            userAgentString = DESKTOP_FALLBACK_UA
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            allowFileAccess = false
                            allowContentAccess = false
                            @Suppress("DEPRECATION")
                            allowFileAccessFromFileURLs = false
                            @Suppress("DEPRECATION")
                            allowUniversalAccessFromFileURLs = false
                        }

                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)

                        val coolingOffManager = StudyCoolingOffManager.getInstance(appCtx)
                        fun handleExplicitViolation(explicitHit: String) {
                            when (val event = coolingOffManager.recordViolation(explicitHit)) {
                                is CoolingOffEvent.Warning -> {
                                    Toast.makeText(
                                        appCtx,
                                        "Focus Guard: Explicit content blocked (${event.currentAttempts}/10)",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                is CoolingOffEvent.Triggered -> {
                                    Toast.makeText(
                                        appCtx,
                                        "1-hour cooling-off mode activated due to repeated blocked inputs.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    onClose()
                                }
                            }
                        }

                        addJavascriptInterface(
                            object {
                                @JavascriptInterface
                                fun onExplicitAttempt(detectedWord: String) {
                                    post { handleExplicitViolation(detectedWord) }
                                }
                            },
                            "FocusInputBridge"
                        )

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val uri = request?.url ?: return true
                                val url = uri.toString()
                                val scheme = uri.scheme?.lowercase(Locale.US) ?: ""

                                if (scheme != "http" && scheme != "https") {
                                    Toast.makeText(appCtx, "Focus Guard: Blocked unsupported scheme", Toast.LENGTH_SHORT).show()
                                    return true
                                }

                                // Real-time explicit filter check
                                val explicitHit = FocusInputFilter.explicitHit(url)
                                if (explicitHit != null) {
                                    handleExplicitViolation(explicitHit)
                                    return true
                                }

                                // Domain permit check
                                val isAllowed = StudyNavigationGuard.isNavPermitted(url, latestApprovedHosts, telegramMode = false)
                                if (!isAllowed) {
                                    Toast.makeText(appCtx, "Focus Guard: Domain not allowed ($url)", Toast.LENGTH_SHORT).show()
                                    return true
                                }

                                currentHost = uri.host ?: ""
                                return false
                            }

                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val uri = request?.url ?: return null
                                val urlStr = uri.toString()
                                val isMain = request.isForMainFrame

                                val permitted = if (isMain) {
                                    StudyNavigationGuard.isNavPermitted(
                                        urlStr,
                                        latestApprovedHosts,
                                        telegramMode = false,
                                        mainFrame = true
                                    )
                                } else {
                                    StudyNavigationGuard.isSubframeRequestPermitted(
                                        urlStr,
                                        latestApprovedHosts,
                                        request.requestHeaders,
                                        telegramMode = false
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
                                isLoading = true
                                url?.let {
                                    currentHost = try { Uri.parse(it).host ?: "" } catch (_: Exception) { "" }
                                }
                                try {
                                    view?.evaluateJavascript(FocusInputFilter.buildInputFilterJs(), null)
                                } catch (_: Exception) {}
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                view?.title?.let { t ->
                                    if (t.isNotBlank() && !t.startsWith("http")) currentTitle = t
                                }
                                try {
                                    view?.evaluateJavascript(FocusInputFilter.buildInputFilterJs(), null)
                                } catch (_: Exception) {}
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress / 100f
                                if (newProgress >= 100) isLoading = false
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                if (!title.isNullOrBlank() && !title.startsWith("http")) {
                                    currentTitle = title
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
                                    layoutParams = FrameLayout.LayoutParams(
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
                                        userAgentString = DESKTOP_FALLBACK_UA
                                        allowFileAccess = false
                                        allowContentAccess = false
                                        @Suppress("DEPRECATION")
                                        allowFileAccessFromFileURLs = false
                                        @Suppress("DEPRECATION")
                                        allowUniversalAccessFromFileURLs = false
                                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    }
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                                    addJavascriptInterface(
                                        object {
                                            @JavascriptInterface
                                            fun onExplicitAttempt(detectedWord: String) {
                                                post { handleExplicitViolation(detectedWord) }
                                            }
                                        },
                                        "FocusInputBridge"
                                    )

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onCloseWindow(window: WebView?) {
                                            destroyPopupWebView(window ?: this@apply)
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
                                                handleExplicitViolation(explicitHit)
                                                v?.let { destroyPopupWebView(it) }
                                                return true
                                            }
                                            if (!StudyNavigationGuard.isNavPermitted(popupUrl, latestApprovedHosts, telegramMode = false)) {
                                                Toast.makeText(appCtx, "Focus Guard: Domain not allowed", Toast.LENGTH_SHORT).show()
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
                                                val explicitHit = FocusInputFilter.explicitHit(url)
                                                if (explicitHit != null) {
                                                    v?.stopLoading()
                                                    handleExplicitViolation(explicitHit)
                                                    v?.let { destroyPopupWebView(it) }
                                                    return
                                                }
                                                if (!StudyNavigationGuard.isNavPermitted(url, latestApprovedHosts, telegramMode = false)) {
                                                    v?.stopLoading()
                                                    Toast.makeText(appCtx, "Focus Guard: Domain not allowed", Toast.LENGTH_SHORT).show()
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
                                                    latestApprovedHosts,
                                                    telegramMode = false,
                                                    mainFrame = true
                                                )
                                            } else {
                                                StudyNavigationGuard.isSubframeRequestPermitted(
                                                    reqUrl,
                                                    latestApprovedHosts,
                                                    req.requestHeaders,
                                                    telegramMode = false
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

                        loadUrl(initialUrl)
                        webViewInstance = this
                        onRegisterWebView(this)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )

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
                                color = Color.White,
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
                                tint = Color.LightGray,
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
        }
    }
}

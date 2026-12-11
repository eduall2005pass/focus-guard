package com.focusguard.study.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.focusguard.ui.theme.DarkBackground
import com.focusguard.ui.theme.DarkSurface
import com.focusguard.ui.theme.FocusGuardTheme
import com.focusguard.ui.theme.GuardGreenText
import java.io.ByteArrayOutputStream

/**
 * Opens a local .html / .htm file when the user taps it in a file manager (ACTION_VIEW) and
 * shows it in a locked-down WebView.
 *
 * Safety model (this is a parental-control / focus app, so a local file must not become a
 * way to reach the open web):
 *  - all network loads are blocked ([WebSettings.setBlockNetworkLoads]);
 *  - every navigation away from the document is cancelled, links never open;
 *  - file:// and content:// access from the page are disabled;
 *  - JavaScript is ON by default (the page still cannot reach the network), the toggle can turn it off;
 *  - the file is only read through the URI the user granted, size is capped.
 *
 * Self-contained HTML (inline CSS, data: URI images) renders fully. Relative assets such as
 * external CSS/JS/images next to the file are not resolved, because the page has no base URL.
 */
class LocalHtmlReaderActivity : ComponentActivity() {

    companion object {
        private const val MAX_BYTES = 8 * 1024 * 1024 // 8 MB
    }

    private sealed interface LoadState {
        data object Loading : LoadState
        data class Ready(val html: String, val title: String) : LoadState
        data class Failed(val message: String) : LoadState
    }

    private var state by mutableStateOf<LoadState>(LoadState.Loading)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val uri = intent?.data
        if (uri == null || !isAcceptableUri(uri)) {
            Toast.makeText(this, "Can't open this file", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val displayName = queryDisplayName(uri)
        Thread {
            val result = try {
                LoadState.Ready(readHtml(uri), displayName)
            } catch (e: TooLargeException) {
                LoadState.Failed("File is larger than ${MAX_BYTES / (1024 * 1024)} MB.")
            } catch (e: Exception) {
                LoadState.Failed("Could not read this file.")
            }
            runOnUiThread { state = result }
        }.start()

        setContent {
            FocusGuardTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DarkBackground)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    ReaderBody(displayName = displayName, loadState = state, onBack = { finish() })
                }
            }
        }
    }

    private class TooLargeException : Exception()

    private fun readHtml(uri: Uri): String {
        val input = contentResolver.openInputStream(uri) ?: throw IllegalStateException("no stream")
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                total += n
                if (total > MAX_BYTES) throw TooLargeException()
                out.write(buffer, 0, n)
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }

    /**
     * This activity is exported (file managers / other apps send ACTION_VIEW), so the incoming
     * URI is untrusted: only content:// and file:// are accepted, and file:// must not point
     * into this app's own private storage (databases, prefs, PIN data, ...).
     */
    private fun isAcceptableUri(uri: Uri): Boolean {
        return when (uri.scheme?.lowercase(java.util.Locale.US)) {
            "content" -> true
            "file" -> {
                val path = uri.path ?: return false
                try {
                    val canonical = java.io.File(path).canonicalPath
                    val privateRoots = listOfNotNull(
                        applicationInfo.dataDir,
                        applicationInfo.deviceProtectedDataDir
                    ).map { java.io.File(it).canonicalPath }
                    privateRoots.none { canonical == it || canonical.startsWith("$it/") }
                } catch (_: Exception) {
                    false
                }
            }
            else -> false
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        val fromProvider = try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        } catch (_: Exception) {
            null
        }
        return fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: "HTML file"
    }

    @Composable
    private fun ReaderBody(displayName: String, loadState: LoadState, onBack: () -> Unit) {
        var scriptsEnabled by remember { mutableStateOf(true) }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(DarkSurface)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text(
                text = displayName,
                modifier = Modifier.weight(1f),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text("Scripts", color = GuardGreenText, fontSize = 12.sp)
            Spacer(modifier = Modifier.width(6.dp))
            Switch(
                checked = scriptsEnabled,
                onCheckedChange = { scriptsEnabled = it },
                modifier = Modifier.padding(end = 8.dp)
            )
        }

        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            when (loadState) {
                is LoadState.Loading -> CircularProgressIndicator(color = GuardGreenText)
                is LoadState.Failed -> Text(
                    text = loadState.message,
                    color = Color.White,
                    modifier = Modifier.padding(24.dp)
                )
                is LoadState.Ready -> LockedHtmlView(
                    html = loadState.html,
                    scriptsEnabled = scriptsEnabled
                )
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun LockedHtmlView(html: String, scriptsEnabled: Boolean) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    settings.apply {
                        blockNetworkLoads = true
                        allowFileAccess = false
                        allowContentAccess = false
                        @Suppress("DEPRECATION")
                        allowFileAccessFromFileURLs = false
                        @Suppress("DEPRECATION")
                        allowUniversalAccessFromFileURLs = false
                        domStorageEnabled = false
                        javaScriptCanOpenWindowsAutomatically = false
                        setSupportMultipleWindows(false)
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        builtInZoomControls = true
                        displayZoomControls = false
                        useWideViewPort = true
                        loadWithOverviewMode = true
                    }
                    webViewClient = object : WebViewClient() {
                        // The document itself is loaded via loadDataWithBaseURL; never follow links.
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean = true
                    }
                }
            },
            update = { webView ->
                webView.settings.javaScriptEnabled = scriptsEnabled
                // Re-load when content or the script toggle changes.
                val tag = html.hashCode() to scriptsEnabled
                if (webView.tag != tag) {
                    webView.tag = tag
                    webView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                }
            },
            onRelease = { it.destroy() }
        )
    }
}

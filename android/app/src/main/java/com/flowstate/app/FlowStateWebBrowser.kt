package com.flowstate.app

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject

private data class FlowWebBookmark(val title: String, val url: String)

@Composable
fun FlowStateWebBrowser(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val preferences = remember(context) {
        context.getSharedPreferences("flowstate_web_browser", android.content.Context.MODE_PRIVATE)
    }
    var address by remember { mutableStateOf("") }
    var pageTitle by remember { mutableStateOf("Your web space") }
    var currentUrl by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Search the web or open a website.") }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var bookmarks by remember {
        mutableStateOf(
            runCatching {
                val saved = JSONArray(preferences.getString("bookmarks", "[]"))
                (0 until saved.length()).mapNotNull { index ->
                    val item = saved.optJSONObject(index) ?: return@mapNotNull null
                    val url = item.optString("url")
                    if (url.startsWith("https://") || url.startsWith("http://")) {
                        FlowWebBookmark(item.optString("title").ifBlank { Uri.parse(url).host ?: url }, url)
                    } else null
                }
            }.getOrDefault(emptyList())
        )
    }
    var webView by remember { mutableStateOf<WebView?>(null) }

    fun updateNavigation(view: WebView?) {
        canGoBack = view?.canGoBack() == true
        canGoForward = view?.canGoForward() == true
        currentUrl = view?.url.orEmpty()
        if (currentUrl.isNotBlank()) address = currentUrl
    }

    fun navigate(raw: String) {
        val value = raw.trim()
        if (value.isBlank()) return
        val target = when {
            value.startsWith("https://", true) || value.startsWith("http://", true) -> value
            value.contains(" ") || !android.util.Patterns.WEB_URL.matcher(value).matches() ->
                "https://duckduckgo.com/?q=" + Uri.encode(value)
            else -> "https://$value"
        }
        val uri = runCatching { Uri.parse(target) }.getOrNull() ?: return
        if (uri.scheme !in listOf("http", "https")) {
            status = "Only secure web addresses are supported."
            return
        }
        address = target
        status = "Loading…"
        webView?.loadUrl(target)
    }

    fun saveBookmark() {
        val view = webView ?: return
        val url = view.url ?: return
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        val title = view.title?.takeIf { it.isNotBlank() } ?: Uri.parse(url).host.orEmpty()
        bookmarks = (listOf(FlowWebBookmark(title, url)) + bookmarks.filterNot { it.url == url }).take(30)
        val array = JSONArray()
        bookmarks.forEach { array.put(JSONObject().put("title", it.title).put("url", it.url)) }
        preferences.edit().putString("bookmarks", array.toString()).apply()
        status = "Bookmark saved."
    }

    BackHandler {
        val view = webView
        if (view?.canGoBack() == true) {
            view.goBack()
            updateNavigation(view)
        } else onDismiss()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFFF7F6F3),
            shape = RoundedCornerShape(0.dp)
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("FlowState Web", color = Color(0xFF252B45), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                        Text(pageTitle, color = Color(0xFF687086), fontSize = 11.sp, maxLines = 1)
                    }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        placeholder = { Text("Search or enter a website") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { navigate(address) })
                    )
                    Button(onClick = { navigate(address) }) { Text("Go") }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    TextButton(onClick = {
                        webView?.let { if (it.canGoBack()) it.goBack(); updateNavigation(it) }
                    }, enabled = canGoBack) { Text("← Back") }
                    TextButton(onClick = {
                        webView?.let { if (it.canGoForward()) it.goForward(); updateNavigation(it) }
                    }, enabled = canGoForward) { Text("Forward →") }
                    TextButton(onClick = { webView?.reload() }, enabled = currentUrl.isNotBlank()) { Text("Refresh") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { saveBookmark() }, enabled = currentUrl.isNotBlank()) { Text("☆ Save") }
                    TextButton(onClick = {
                        val url = webView?.url ?: return@TextButton
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                            .onFailure { status = "No external browser is available." }
                    }, enabled = currentUrl.startsWith("http")) { Text("Open outside") }
                }

                if (bookmarks.isNotEmpty()) {
                    Text("BOOKMARKS", color = Color(0xFF687086), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        bookmarks.forEach { bookmark ->
                            Surface(
                                color = Color.White,
                                shape = RoundedCornerShape(12.dp),
                                onClick = {
                                    address = bookmark.url
                                    navigate(bookmark.url)
                                }
                            ) {
                                Text(
                                    bookmark.title,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    color = Color(0xFF34415F),
                                    fontSize = 12.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                if (progress in 1..99) {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Divider(color = Color(0xFFE5E2DD))
                }

                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth().background(Color.White),
                    factory = { viewContext ->
                        WebView(viewContext).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = false
                                allowFileAccess = false
                                allowContentAccess = false
                                allowFileAccessFromFileURLs = false
                                allowUniversalAccessFromFileURLs = false
                                javaScriptCanOpenWindowsAutomatically = false
                                setSupportMultipleWindows(false)
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                builtInZoomControls = true
                                displayZoomControls = false
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = true
                            }
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView, newProgress: Int) {
                                    progress = newProgress
                                    if (newProgress == 100) updateNavigation(view)
                                }

                                override fun onReceivedTitle(view: WebView, title: String?) {
                                    pageTitle = title?.takeIf { it.isNotBlank() } ?: "Web page"
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val uri = request.url
                                    return when (uri.scheme?.lowercase()) {
                                        "http", "https" -> false
                                        "mailto", "tel", "sms", "geo" -> {
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                                                .onFailure { status = "This link cannot be opened on this device." }
                                            true
                                        }
                                        else -> true
                                    }
                                }

                                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                    status = "Loading…"
                                    if (!url.isNullOrBlank()) address = url
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    status = "Ready"
                                    updateNavigation(view)
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError
                                ) {
                                    if (request.isForMainFrame) status = "Page couldn't load. Check your connection or try another address."
                                }

                                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                                    handler.cancel()
                                    status = "Connection blocked because the site's security certificate could not be verified."
                                }
                            }
                        }.also { view ->
                            webView = view
                            // Open a real start page immediately. Without this,
                            // the browser dialog appears as an empty white WebView
                            // until the user manually enters an address.
                            status = "Loading FlowState Web…"
                            view.loadUrl("https://duckduckgo.com/")
                        }
                    },
                    update = { if (webView !== it) webView = it }
                )

                Spacer(Modifier.height(5.dp))
                Text(
                    status,
                    color = Color(0xFF687086),
                    fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.Start)
                )
            }
        }
    }

    DisposableEffect(webView) {
        // Capture the instance associated with this effect. Reading the latest
        // mutable state inside onDispose could otherwise destroy a newly-created
        // WebView when the initial null key is replaced by the real instance.
        val viewToDispose = webView
        onDispose {
            viewToDispose?.apply {
                stopLoading()
                loadUrl("about:blank")
                clearHistory()
                removeAllViews()
                destroy()
            }
        }
    }
}

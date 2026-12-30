package app.ninerocli

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

const val DASHBOARD_URL = "http://127.0.0.1:20128/dashboard"

const val DASHBOARD_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

const val DASHBOARD_LOG_URL_MAX = 120

fun truncateDashboardLogUrl(url: String?): String {
    val text = url.orEmpty()
    return if (text.length <= DASHBOARD_LOG_URL_MAX) text else text.take(DASHBOARD_LOG_URL_MAX) + "..."
}

const val DASHBOARD_VIEWPORT_FIX =
    "(function(){var m=document.querySelector('meta[name=viewport]');" +
        "if(!m){m=document.createElement('meta');m.name='viewport';" +
        "document.head.appendChild(m);}" +
        "m.setAttribute('content','width=device-width, initial-scale=1');" +
        "window.scrollTo(0,0);" +
        "return window.innerWidth+'x'+window.innerHeight;})()"

const val DASHBOARD_DOM_PROBE =
    "(function(){var t=(document.body&&document.body.innerText)?document.body.innerText:'';" +
        "var clean=t.replace(/\\s+/g,' ').trim();" +
        "var br=document.body?document.body.getBoundingClientRect():null;" +
        "var first=null;var els=document.body?document.body.getElementsByTagName('*'):[];" +
        "for(var i=0;i<els.length;i++){var r=els[i].getBoundingClientRect();" +
        "var cs=window.getComputedStyle(els[i]);" +
        "if(r.width>0&&r.height>0&&cs.display!=='none'&&cs.visibility!=='hidden'){" +
        "first={tag:els[i].tagName,left:Math.round(r.left),top:Math.round(r.top)," +
        "width:Math.round(r.width),height:Math.round(r.height)};break;}}" +
        "return JSON.stringify({title:document.title,href:location.href," +
        "innerWidth:window.innerWidth,innerHeight:window.innerHeight," +
        "textLength:t.length,textStart:clean.substring(0,200)," +
        "scrollHeight:document.documentElement?document.documentElement.scrollHeight:0," +
        "scrollWidth:document.documentElement?document.documentElement.scrollWidth:0," +
        "bodyRect:br?{left:Math.round(br.left),top:Math.round(br.top)," +
        "width:Math.round(br.width),height:Math.round(br.height)}:null," +
        "firstVisible:first," +
        "bodyElements:document.body?document.body.getElementsByTagName('*').length:0});})()"

fun disableDashboardForceDark(view: WebView) {
    if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
        WebSettingsCompat.setForceDark(view.settings, WebSettingsCompat.FORCE_DARK_OFF)
    }
    if (Build.VERSION.SDK_INT >= 33) {
        view.settings.setAlgorithmicDarkeningAllowed(false)
    }
    view.settings.textZoom = 100
}

fun isTrackerUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val afterScheme = url.substringAfter("://", "")
    if (afterScheme.isEmpty()) return false
    val authority = afterScheme.substringBefore("/").substringBefore("?").substringBefore("#")
    val host = authority.substringAfterLast("@").substringBefore(":").lowercase()
    val trackers = listOf(
        "google-analytics.com",
        "googletagmanager.com",
        "doubleclick.net",
        "googlesyndication.com",
        "facebook.net",
        "connect.facebook.net",
        "hotjar.com",
        "clarity.ms",
        "sentry.io"
    )
    return trackers.any { host == it || host.endsWith("." + it) }
}

fun isLocalDashboardUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val afterScheme = url.substringAfter("://", "")
    if (afterScheme.isEmpty()) return false
    val authority = afterScheme.substringBefore("/").substringBefore("?").substringBefore("#")
    val hostPort = authority.substringAfterLast("@")
    val host = if (hostPort.startsWith("[")) {
        hostPort.substringBefore("]").removePrefix("[")
    } else {
        hostPort.substringBefore(":")
    }.lowercase()
    return host == "127.0.0.1" || host == "localhost" || host == "::1"
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DashboardScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("9rocli", 0) }
    var renderFast by remember {
        mutableStateOf(prefs.getBoolean("dashboard_render_fast", true))
    }
    val renderFastRef = rememberUpdatedState(renderFast)
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageFailed by remember { mutableStateOf(false) }
    var autoLoaded by remember { mutableStateOf(false) }
    val lastDomProbeAt = remember { java.util.concurrent.atomic.AtomicLong(0L) }

    fun openExternal(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            LogStore.append(
                "[dashboard] URL eksternal dibuka di browser sistem: ${truncateDashboardLogUrl(url)}"
            )
        } catch (error: Exception) {
            LogStore.append(
                "[dashboard] Gagal membuka URL eksternal ${truncateDashboardLogUrl(url)}: ${error.message}"
            )
        }
    }

    fun applyRenderMode(fast: Boolean) {
        renderFast = fast
        prefs.edit().putBoolean("dashboard_render_fast", fast).apply()
        val layerType = if (fast) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_SOFTWARE
        LogStore.append(
            "[dashboard] mode render " +
                if (fast) "cepat (hardware)" else "kompatibel (software)"
        )
        webView?.let { view ->
            view.setLayerType(layerType, null)
            view.invalidate()
            pageFailed = false
            autoLoaded = true
            view.loadUrl(DASHBOARD_URL)
        }
    }

    LaunchedEffect(AppState.routerHealthy, webView) {
        if (!AppState.routerHealthy) {
            autoLoaded = false
            return@LaunchedEffect
        }
        val view = webView ?: return@LaunchedEffect
        if (!autoLoaded) {
            autoLoaded = true
            pageFailed = false
            LogStore.append("[dashboard] 9Router sehat, memuat $DASHBOARD_URL")
            view.loadUrl(DASHBOARD_URL)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.onPause()
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(18.dp)) {
        Text("Dashboard 9Router", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = InkText)
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(999.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                DashboardRenderChip("Render Cepat", renderFast) {
                    if (!renderFast) applyRenderMode(true)
                }
                DashboardRenderChip("Render Kompatibel", !renderFast) {
                    if (renderFast) applyRenderMode(false)
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            GhostGlassButton(text = "Buka di Browser", enabled = true, modifier = Modifier.weight(1f)) {
                openExternal(DASHBOARD_URL)
            }
            Spacer(modifier = Modifier.width(12.dp))
            GhostGlassButton(text = "Muat Ulang", enabled = true, modifier = Modifier.weight(1f)) {
                webView?.let { view ->
                    pageFailed = false
                    autoLoaded = true
                    view.clearCache(true)
                    LogStore.append("[dashboard] Muat ulang manual, cache dibersihkan: $DASHBOARD_URL")
                    view.loadUrl(DASHBOARD_URL)
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        if (!AppState.routerRunning) {
            Text("9Router belum berjalan.", color = MutedText)
            Spacer(modifier = Modifier.height(12.dp))
        } else if (!AppState.routerHealthy) {
            Text("9Router sedang menyalakan...", color = MutedText)
            Spacer(modifier = Modifier.height(12.dp))
        } else if (pageFailed) {
            Text("Dashboard gagal dimuat.", color = MutedText)
            Spacer(modifier = Modifier.height(12.dp))
        }
        SolidPanel(modifier = Modifier.fillMaxSize(), clipContent = false) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { factoryContext ->
                    val cookies = CookieManager.getInstance()
                    cookies.setAcceptCookie(true)
                    WebView(factoryContext).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        visibility = View.VISIBLE
                        setLayerType(
                            if (renderFastRef.value) View.LAYER_TYPE_HARDWARE
                            else View.LAYER_TYPE_SOFTWARE,
                            null
                        )
                        setInitialScale(0)
                        setBackgroundColor(AndroidColor.parseColor("#05080F"))
                        cookies.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        @Suppress("DEPRECATION")
                        settings.databaseEnabled = true
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.setSupportMultipleWindows(true)
                        settings.userAgentString = DASHBOARD_USER_AGENT
                        disableDashboardForceDark(this)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest
                            ): Boolean {
                                val url = request.url.toString()
                                if (isLocalDashboardUrl(url)) return false
                                openExternal(url)
                                return true
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                CookieManager.getInstance().flush()
                                LogStore.append(
                                    "[dashboard] Selesai memuat: ${truncateDashboardLogUrl(url)}"
                                )
                                if (!isLocalDashboardUrl(url)) return
                                view.evaluateJavascript(DASHBOARD_VIEWPORT_FIX) { result ->
                                    LogStore.append(
                                        "[dashboard] viewport dipaksa width=device-width, ukuran " +
                                            (result ?: "tidak diketahui")
                                    )
                                }
                                val now = System.currentTimeMillis()
                                val previous = lastDomProbeAt.get()
                                if (now - previous < 5000L) return
                                if (!lastDomProbeAt.compareAndSet(previous, now)) return
                                view.postDelayed({
                                    if (view.url != url) return@postDelayed
                                    view.evaluateJavascript(DASHBOARD_DOM_PROBE) { result ->
                                        LogStore.append(
                                            "[dashboard-dom] " + (result ?: "hasil kosong")
                                        )
                                    }
                                }, 1500L)
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                error: WebResourceError
                            ) {
                                if (isTrackerUrl(request.url.toString())) return
                                LogStore.append(
                                    "[dashboard] Error ${error.errorCode} ${error.description} pada " +
                                        truncateDashboardLogUrl(request.url.toString()) +
                                        if (request.isForMainFrame) " (halaman utama)" else ""
                                )
                                if (request.isForMainFrame) pageFailed = true
                            }

                            override fun onReceivedHttpError(
                                view: WebView,
                                request: WebResourceRequest,
                                errorResponse: WebResourceResponse
                            ) {
                                if (isTrackerUrl(request.url.toString())) return
                                LogStore.append(
                                    "[dashboard] HTTP ${errorResponse.statusCode} ${errorResponse.reasonPhrase} pada " +
                                        truncateDashboardLogUrl(request.url.toString()) +
                                        if (request.isForMainFrame) " (halaman utama)" else ""
                                )
                                if (request.isForMainFrame) pageFailed = true
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                                if (isTrackerUrl(consoleMessage.sourceId())) return true
                                LogStore.append(
                                    "[dashboard] console ${consoleMessage.messageLevel()}: " +
                                        "${consoleMessage.message()} " +
                                        "(${truncateDashboardLogUrl(consoleMessage.sourceId())}" +
                                        ":${consoleMessage.lineNumber()})"
                                )
                                return true
                            }

                            override fun onCreateWindow(
                                view: WebView,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: Message
                            ): Boolean {
                                val popup = WebView(factoryContext)
                                popup.setLayerType(
                                    if (renderFastRef.value) View.LAYER_TYPE_HARDWARE
                                    else View.LAYER_TYPE_SOFTWARE,
                                    null
                                )
                                popup.settings.javaScriptEnabled = true
                                popup.settings.domStorageEnabled = true
                                popup.settings.userAgentString = DASHBOARD_USER_AGENT
                                disableDashboardForceDark(popup)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true)
                                popup.webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        popupView: WebView,
                                        request: WebResourceRequest
                                    ): Boolean {
                                        val url = request.url.toString()
                                        if (isLocalDashboardUrl(url)) {
                                            view.loadUrl(url)
                                        } else {
                                            openExternal(url)
                                        }
                                        popup.destroy()
                                        return true
                                    }
                                }
                                val transport = resultMsg.obj as WebView.WebViewTransport
                                transport.webView = popup
                                resultMsg.sendToTarget()
                                return true
                            }
                        }
                        clearCache(true)
                        onResume()
                        webView = this
                        if (!AppState.routerHealthy) {
                            LogStore.append("[dashboard] Menunggu 9Router sehat sebelum memuat dashboard.")
                        }
                    }
                },
                update = { view ->
                    view.visibility = View.VISIBLE
                    val layerType = if (renderFast) {
                        View.LAYER_TYPE_HARDWARE
                    } else {
                        View.LAYER_TYPE_SOFTWARE
                    }
                    if (view.layerType != layerType) {
                        view.setLayerType(layerType, null)
                        view.invalidate()
                    }
                    view.onResume()
                }
            )
        }
    }
}

@Composable
private fun DashboardRenderChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color(0xFF0B1220) else InkText,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) Color.White else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 6.dp)
    )
}

package com.raptor.app.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.raptor.app.data.History
import com.raptor.app.data.Net
import com.raptor.app.dl.Downloads
import java.util.UUID

/** Browser-wide settings (saved). */
object BrowserPrefs {
    private lateinit var ctx: Context
    private fun sp() = ctx.getSharedPreferences("raptor_browser", Context.MODE_PRIVATE)
    fun init(c: Context) { ctx = c.applicationContext }
    val ENGINES = listOf(
        "Google" to "https://www.google.com/search?q=", "Bing" to "https://www.bing.com/search?q=",
        "DuckDuckGo" to "https://duckduckgo.com/?q=", "Yahoo" to "https://search.yahoo.com/search?p=",
    )
    var adBlock: Boolean get() = sp().getBoolean("ads", true); set(v) = sp().edit().putBoolean("ads", v).apply()
    var engine: Int get() = sp().getInt("engine", 0); set(v) = sp().edit().putInt("engine", v).apply()
    var textZoom: Int get() = sp().getInt("zoom", 100); set(v) = sp().edit().putInt("zoom", v).apply()
    var darkWeb: Boolean get() = sp().getBoolean("dark", false); set(v) = sp().edit().putBoolean("dark", v).apply()
    var desktopDefault: Boolean get() = sp().getBoolean("desktop", false); set(v) = sp().edit().putBoolean("desktop", v).apply()
    var jsOn: Boolean get() = sp().getBoolean("js", true); set(v) = sp().edit().putBoolean("js", v).apply()
}

/** One browser tab with its own WebView (inside a pull-to-refresh layout) and the media found on its page. */
class Tab(ctx: Context, startUrl: String, val incognito: Boolean, private val onDownloadAsk: (String, String, String) -> Unit) {
    val id = UUID.randomUUID().toString().take(8)
    val title = mutableStateOf(if (incognito) "Incognito" else "Naya tab")
    val url = mutableStateOf(startUrl)
    val progress = mutableIntStateOf(0)
    val desktop = mutableStateOf(BrowserPrefs.desktopDefault)
    val media = mutableStateListOf<Sniffer.Media>()
    val canBack = mutableStateOf(false)
    private val first = startUrl
    val web: WebView = make(ctx)
    val root: SwipeRefreshLayout = SwipeRefreshLayout(ctx).apply {
        addView(web)
        setColorSchemeColors(0xFF22D3EE.toInt()); setProgressBackgroundColorSchemeColor(0xFF181E31.toInt())
        setOnRefreshListener { web.reload() }
        setOnChildScrollUpCallback { _, _ -> web.scrollY > 0 }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun make(ctx: Context): WebView = WebView(ctx).apply {
        settings.javaScriptEnabled = BrowserPrefs.jsOn
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadWithOverviewMode = true; settings.useWideViewPort = true
        settings.builtInZoomControls = true; settings.displayZoomControls = false
        settings.setSupportMultipleWindows(false)          // pop-up windows blocked
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.textZoom = BrowserPrefs.textZoom
        if (incognito) { settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE }
        if (desktop.value) settings.userAgentString = Net.UA_DESKTOP
        applyDark(this)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        addJavascriptInterface(object {
            @JavascriptInterface fun found(u: String) { post { add(Sniffer.check(u, null, this@Tab.url.value)) } }
        }, "RaptorJS")
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, u: String, favicon: Bitmap?) { this@Tab.url.value = u; if (media.isNotEmpty() && !sameSite(u)) media.clear() }
            override fun onPageFinished(view: WebView, u: String) {
                this@Tab.url.value = u; this@Tab.title.value = view.title ?: u; canBack.value = view.canGoBack()
                if (!incognito) History.add(u, view.title ?: "")
                try { root.isRefreshing = false } catch (_: Throwable) { }
                if (BrowserPrefs.adBlock) view.evaluateJavascript(AdBlock.HIDE_JS, null)
                view.evaluateJavascript(Sniffer.JS, null)
                view.postDelayed({ if (BrowserPrefs.adBlock) view.evaluateJavascript(AdBlock.HIDE_JS, null); view.evaluateJavascript(Sniffer.JS, null) }, 2500)
            }
            override fun doUpdateVisitedHistory(view: WebView, u: String, isReload: Boolean) { this@Tab.url.value = u; canBack.value = view.canGoBack() }
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                if (BrowserPrefs.adBlock && !req.isForMainFrame && AdBlock.isAdUrl(req.url.toString(), req.url.host)) { AdBlock.blocked++; return AdBlock.empty() }
                val m = Sniffer.check(req.url.toString(), null, this@Tab.url.value)
                if (m != null) view.post { add(m) }
                return null
            }
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val s = req.url.scheme ?: return false
                if (BrowserPrefs.adBlock && req.isForMainFrame && !req.hasGesture() && AdBlock.isAd(req.url.host)) return true
                return s != "http" && s != "https"   // intent:, whatsapp:, etc.
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) { this@Tab.progress.intValue = p; if (p > 60) view.evaluateJavascript(Sniffer.JS, null) }
            override fun onReceivedTitle(view: WebView, t: String?) { this@Tab.title.value = t ?: "" }
            override fun onShowCustomView(view: View, callback: CustomViewCallback) { Tabs.fullView.value = view to callback }
            override fun onHideCustomView() { Tabs.exitFull() }
        }
        setDownloadListener { u, ua, cd, mime, _ -> onDownloadAsk(u, URLUtil.guessFileName(u, cd, mime), ua ?: Net.UA) }
        setOnLongClickListener {
            val r = hitTestResult
            when (r.type) {
                WebView.HitTestResult.SRC_ANCHOR_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE, WebView.HitTestResult.IMAGE_TYPE -> {
                    val extra = r.extra ?: return@setOnLongClickListener false
                    if (r.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                        // ask the page for the real link under the finger
                        val msg = handler.obtainMessage(); requestFocusNodeHref(msg)
                        val href = msg.data?.getString("url")
                        Tabs.longPress.value = LongPress(href ?: extra, extra)
                    } else if (r.type == WebView.HitTestResult.IMAGE_TYPE) Tabs.longPress.value = LongPress(null, extra)
                    else Tabs.longPress.value = LongPress(extra, null)
                    true
                }
                else -> false
            }
        }
        loadUrl(first)
    }

    fun setDesktop(on: Boolean) {
        desktop.value = on
        web.settings.userAgentString = if (on) Net.UA_DESKTOP else null
        web.settings.useWideViewPort = true; web.settings.loadWithOverviewMode = true
        web.reload()
    }

    fun applyDark(w: WebView = web) {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) WebSettingsCompat.setAlgorithmicDarkeningAllowed(w.settings, BrowserPrefs.darkWeb)
        } catch (_: Throwable) { }
    }

    private fun sameSite(u: String) = try { java.net.URI(u).host == java.net.URI(url.value).host } catch (_: Exception) { false }

    private fun add(m: Sniffer.Media?) { if (m != null && media.none { it.url == m.url }) { media.add(0, m); if (media.size > 30) media.removeAt(media.size - 1) } }

    /** Headers so the server treats our download like the browser (cookies for logged-in FB/Insta, referer). */
    fun headersFor(u: String): Map<String, String> {
        val h = mutableMapOf("User-Agent" to (web.settings.userAgentString ?: Net.UA), "Referer" to url.value)
        CookieManager.getInstance().getCookie(u)?.let { h["Cookie"] = it }
        return h
    }
}

data class LongPress(val link: String?, val image: String?)

object Tabs {
    val tabs = mutableStateListOf<Tab>()
    val current = mutableIntStateOf(0)
    const val HOME = "https://www.google.com"
    val fullView = mutableStateOf<Pair<View, WebChromeClient.CustomViewCallback>?>(null)
    val longPress = mutableStateOf<LongPress?>(null)

    fun cur(): Tab? = tabs.getOrNull(current.intValue)

    fun open(ctx: Context, url: String = HOME, ask: (String, String, String) -> Unit, incognito: Boolean = false, background: Boolean = false): Tab {
        val t = Tab(ctx, normalize(url), incognito, ask); tabs += t; if (!background) current.intValue = tabs.size - 1; return t
    }

    fun close(i: Int) {
        if (i !in tabs.indices) return
        val t = tabs[i]
        (t.root.parent as? android.view.ViewGroup)?.removeView(t.root)
        t.web.destroy(); tabs.removeAt(i)
        current.intValue = current.intValue.coerceAtMost(tabs.size - 1).coerceAtLeast(0)
        if (tabs.none { it.incognito } && t.incognito) { /* incognito session over */ }
    }

    fun switch(dir: Int) { if (tabs.size > 1) current.intValue = (current.intValue + dir + tabs.size) % tabs.size }

    fun exitFull() { fullView.value?.second?.onCustomViewHidden(); fullView.value = null }

    fun normalize(s: String): String {
        val t = s.trim()
        return when {
            t.startsWith("http://") || t.startsWith("https://") || t.startsWith("about:") -> t
            t.contains(".") && !t.contains(" ") -> "https://$t"
            else -> BrowserPrefs.ENGINES[BrowserPrefs.engine.coerceIn(0, 3)].second + java.net.URLEncoder.encode(t, "UTF-8")
        }
    }

    fun applyAll() { tabs.forEach { it.web.settings.textZoom = BrowserPrefs.textZoom; it.web.settings.javaScriptEnabled = BrowserPrefs.jsOn; it.applyDark() } }

    fun queue(url: String, name: String, headers: Map<String, String>, kind: String = "http", now: Boolean = false) = Downloads.add(url, name, headers, kind, startNow = now)
}

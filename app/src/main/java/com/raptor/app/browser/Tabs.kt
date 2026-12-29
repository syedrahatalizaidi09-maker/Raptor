package com.raptor.app.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.raptor.app.data.History
import com.raptor.app.data.Net
import com.raptor.app.dl.Downloads
import java.util.UUID

/** One browser tab with its own WebView and the media found on its page. */
class Tab(ctx: Context, startUrl: String, private val onDownloadAsk: (String, String, String) -> Unit) {
    val id = UUID.randomUUID().toString().take(8)
    val title = mutableStateOf("Naya tab")
    val url = mutableStateOf(startUrl)
    val progress = mutableStateOf(0)
    val media = mutableStateListOf<Sniffer.Media>()
    private val first = startUrl
    val web: WebView = make(ctx)

    @SuppressLint("SetJavaScriptEnabled")
    private fun make(ctx: Context): WebView = WebView(ctx).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.loadWithOverviewMode = true; settings.useWideViewPort = true
        settings.builtInZoomControls = true; settings.displayZoomControls = false
        settings.setSupportMultipleWindows(false)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        addJavascriptInterface(object {
            @JavascriptInterface fun found(u: String) { post { add(Sniffer.check(u, null, this@apply.url ?: "")) } }
        }, "RaptorJS")
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, u: String, favicon: Bitmap?) { this@Tab.url.value = u; if (media.isNotEmpty() && !sameSite(u)) media.clear() }
            override fun onPageFinished(view: WebView, u: String) {
                this@Tab.url.value = u; this@Tab.title.value = view.title ?: u; History.add(u, view.title ?: "")
                view.evaluateJavascript(Sniffer.JS, null)
                view.postDelayed({ view.evaluateJavascript(Sniffer.JS, null) }, 2500)
            }
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val m = Sniffer.check(req.url.toString(), null, this@Tab.url.value)
                if (m != null) view.post { add(m) }
                return null
            }
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val s = req.url.scheme ?: return false
                return s != "http" && s != "https"   // intent:, whatsapp:, etc.
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) { this@Tab.progress.value = p; if (p > 60) view.evaluateJavascript(Sniffer.JS, null) }
            override fun onReceivedTitle(view: WebView, t: String?) { this@Tab.title.value = t ?: "" }
        }
        setDownloadListener { u, ua, cd, mime, _ -> onDownloadAsk(u, URLUtil.guessFileName(u, cd, mime), ua ?: Net.UA) }
        loadUrl(first)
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

object Tabs {
    val tabs = mutableStateListOf<Tab>()
    val current = mutableStateOf(0)
    const val HOME = "https://www.google.com"

    fun cur(): Tab? = tabs.getOrNull(current.value)

    fun open(ctx: Context, url: String = HOME, ask: (String, String, String) -> Unit): Tab {
        val t = Tab(ctx, normalize(url), ask); tabs += t; current.value = tabs.size - 1; return t
    }

    fun close(i: Int) {
        if (i !in tabs.indices) return
        tabs[i].web.destroy(); tabs.removeAt(i)
        current.value = current.value.coerceAtMost(tabs.size - 1).coerceAtLeast(0)
    }

    fun normalize(s: String): String {
        val t = s.trim()
        return when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            t.contains(".") && !t.contains(" ") -> "https://$t"
            else -> "https://www.google.com/search?q=" + java.net.URLEncoder.encode(t, "UTF-8")
        }
    }

    fun queue(url: String, name: String, headers: Map<String, String>, kind: String = "http", now: Boolean = false) = Downloads.add(url, name, headers, kind, startNow = now)
}

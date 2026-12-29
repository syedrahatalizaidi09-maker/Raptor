package com.raptor.app.proxy
import com.raptor.app.data.Net

import android.content.Context
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Proxy

/**
 * "Fast" RX9 mode: a free public proxy (any country in the world) that only Raptor uses —
 * the browser (WebView proxy override) and the download engine (OkHttp proxy selector).
 * No VPN permission needed, so it can't clash with other VPN apps.
 */
object FreeProxy {
    enum class Phase { OFF, FINDING, ON, ERROR }
    data class State(val phase: Phase = Phase.OFF, val country: String = Countries.AUTO, val message: String = "",
                     val proxy: ProxyServer? = null, val index: Int = 0, val found: Int = 0)

    val state = MutableStateFlow(State())
    val isOn get() = state.value.phase == Phase.ON
    @Volatile var current: ProxyServer? = null; private set
    private var list: List<ProxyServer> = emptyList()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun javaProxy(p: ProxyServer): Proxy =
        Proxy(if (p.type == ProxyType.SOCKS5) Proxy.Type.SOCKS else Proxy.Type.HTTP, InetSocketAddress.createUnresolved(p.host, p.port))

    /** What OkHttp should use right now. */
    fun okProxy(): Proxy = current?.let { p -> Proxy(if (p.type == ProxyType.SOCKS5) Proxy.Type.SOCKS else Proxy.Type.HTTP, InetSocketAddress(p.host, p.port)) } ?: Proxy.NO_PROXY

    fun connect(ctx: Context, cc: String) {
        job?.cancel()
        state.value = State(Phase.FINDING, cc, "Free proxies dhoond rahi hun…")
        job = scope.launch {
            try {
                val found = ProxyFinder.findWorking(cc) { t, total, ok -> state.value = state.value.copy(message = "Test: $t/$total · chal rahe: $ok") }
                if (found.isEmpty()) {
                    off(); state.value = State(Phase.ERROR, cc, "${Countries.nameOf(cc)} ka koi chalta hua free proxy abhi nahi mila. 'Auto' ya koi aur mulk try karein.")
                    return@launch
                }
                list = found; use(ctx, 0)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                off(); state.value = State(Phase.ERROR, cc, "Error: ${e.message}")
            }
        }
    }

    private fun use(ctx: Context, i: Int) {
        val p = list[i]; current = p
        applyWeb(p)
        state.value = State(Phase.ON, state.value.country, "", p, i, list.size)
        Net.reset()
    }

    fun next(ctx: Context) { if (list.size > 1) use(ctx, (state.value.index + 1) % list.size) else connect(ctx, state.value.country) }

    fun off() {
        job?.cancel(); current = null; list = emptyList()
        clearWeb(); Net.reset()
        state.value = State(Phase.OFF, state.value.country)
    }

    private fun applyWeb(p: ProxyServer) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        val scheme = if (p.type == ProxyType.SOCKS5) "socks5" else "http"
        val cfg = ProxyConfig.Builder().addProxyRule("$scheme://${p.host}:${p.port}").addBypassRule("127.0.0.1").addBypassRule("localhost").build()
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try { ProxyController.getInstance().setProxyOverride(cfg, { it.run() }, {}) } catch (_: Throwable) { }
        }
    }

    private fun clearWeb() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        android.os.Handler(android.os.Looper.getMainLooper()).post { try { ProxyController.getInstance().clearProxyOverride({ it.run() }, {}) } catch (_: Throwable) { } }
    }
}

/** Is any RX9 mode routing Raptor right now? */
object Rx9 {
    val isOn get() = RaptorVpn.isOn || FreeProxy.isOn
    fun label(): String = when {
        FreeProxy.isOn -> "${Countries.flagOf(FreeProxy.state.value.country)} ${Countries.nameOf(FreeProxy.state.value.country)} (Fast)"
        RaptorVpn.isOn -> "${Countries.flagOf(RaptorVpn.state.value.country)} ${Countries.nameOf(RaptorVpn.state.value.country)} (Secure)"
        else -> "OFF"
    }
}

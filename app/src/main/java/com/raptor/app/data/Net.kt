package com.raptor.app.data

import com.raptor.app.proxy.FreeProxy
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit

/** One shared HTTP client tuned for many parallel connections. Follows RX9 (Fast mode via proxy selector, Secure mode via the VPN tunnel). */
object Net {
    const val UA = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"
    const val UA_DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
    private val pool = ConnectionPool(64, 5, TimeUnit.MINUTES)
    val http: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply { maxRequests = 128; maxRequestsPerHost = 48 })
        .connectionPool(pool)
        .proxySelector(object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> = listOf(FreeProxy.okProxy())
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {}
        })
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS).writeTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true).followRedirects(true).followSslRedirects(true)
        .build()

    /** Drop pooled connections so new requests take the new route. */
    fun reset() { try { pool.evictAll() } catch (_: Exception) { } }
}

package com.raptor.app.speed

import com.raptor.app.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/** Speed test on Cloudflare's speed servers (goes through RX9 when the proxy is ON). */
object SpeedTest {
    data class Result(val downMbps: Double = 0.0, val upMbps: Double = 0.0, val pingMs: Long = 0, val jitterMs: Long = 0, val live: Double = 0.0, val phase: String = "")

    private const val BASE = "https://speed.cloudflare.com"

    suspend fun run(update: (Result) -> Unit): Result = coroutineScope {
        var r = Result(phase = "Ping…"); update(r)
        val pings = mutableListOf<Long>()
        repeat(8) {
            val t0 = System.nanoTime()
            try { Net.http.newCall(Request.Builder().url("$BASE/__down?bytes=0").build()).execute().close(); pings += (System.nanoTime() - t0) / 1_000_000 } catch (_: Exception) { }
        }
        val ping = pings.drop(1).minOrNull() ?: pings.minOrNull() ?: 0
        val jitter = if (pings.size > 2) pings.drop(1).zipWithNext { a, b -> kotlin.math.abs(a - b) }.average().toLong() else 0
        r = r.copy(pingMs = ping, jitterMs = jitter, phase = "Download…"); update(r)
        // download: 6 connections for ~8 seconds
        val got = AtomicLong(0); val start = System.nanoTime(); val dur = 8_000_000_000L
        val dl = (0 until 6).map {
            async(Dispatchers.IO) {
                val buf = ByteArray(64 * 1024)
                while (System.nanoTime() - start < dur) {
                    try { Net.http.newCall(Request.Builder().url("$BASE/__down?bytes=50000000").build()).execute().use { res -> val s = res.body!!.byteStream(); while (System.nanoTime() - start < dur) { val n = s.read(buf); if (n < 0) break; got.addAndGet(n.toLong()) } } } catch (_: Exception) { }
                }
            }
        }
        while (dl.any { it.isActive }) { val s = (System.nanoTime() - start) / 1e9; if (s > 0.3) update(r.copy(live = got.get() * 8 / s / 1e6)); kotlinx.coroutines.delay(250) }
        dl.awaitAll()
        val down = got.get() * 8 / ((System.nanoTime() - start) / 1e9) / 1e6
        r = r.copy(downMbps = down, live = 0.0, phase = "Upload…"); update(r)
        // upload: 4 connections, 2 MB chunks for ~6 seconds
        val sent = AtomicLong(0); val us = System.nanoTime(); val ud = 6_000_000_000L
        val body = ByteArray(2 * 1024 * 1024)
        val up = (0 until 4).map {
            async(Dispatchers.IO) {
                while (System.nanoTime() - us < ud) {
                    try { Net.http.newCall(Request.Builder().url("$BASE/__up").post(body.toRequestBody("application/octet-stream".toMediaType())).build()).execute().close(); sent.addAndGet(body.size.toLong()) } catch (_: Exception) { break }
                }
            }
        }
        while (up.any { it.isActive }) { val s = (System.nanoTime() - us) / 1e9; if (s > 0.3) update(r.copy(live = sent.get() * 8 / s / 1e6)); kotlinx.coroutines.delay(250) }
        up.awaitAll()
        r = r.copy(upMbps = sent.get() * 8 / ((System.nanoTime() - us) / 1e9) / 1e6, live = 0.0, phase = "")
        update(r); r
    }

    /** Plain-language meaning. */
    fun meaning(r: Result): List<String> {
        val mbs = r.downMbps / 8
        val gb = if (mbs > 0) 1024 / mbs else 0.0
        val surf = when { r.downMbps >= 50 -> "bohat tez — 4K streaming bhi theek"; r.downMbps >= 15 -> "acha — HD video theek"; r.downMbps >= 5 -> "theek — normal browsing, SD/720p video"; else -> "slow — pages dheere khulenge" }
        val game = when { r.pingMs in 1..40 -> "ping kam hai, video call/game smooth"; r.pingMs in 41..100 -> "ping theek hai"; else -> "ping zyada hai, call atak sakti hai" }
        return listOf("🌐 Surfing: $surf", "⬇ Downloading: ~${String.format("%.1f", mbs)} MB/s (1 GB ≈ ${if (gb >= 60) String.format("%.0f min", gb / 60) else String.format("%.0f sec", gb)})", "📶 $game")
    }
}

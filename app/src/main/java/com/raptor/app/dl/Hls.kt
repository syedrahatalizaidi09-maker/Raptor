package com.raptor.app.dl

import android.content.Context
import com.raptor.app.data.Net
import com.raptor.app.data.Storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File
import java.nio.ByteBuffer
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

/** HLS (.m3u8) streams: picks the chosen quality, downloads many segments at once, decrypts AES-128, joins them. */
object Hls {
    data class Variant(val url: String, val height: Int, val bandwidth: Long, val label: String)

    private fun get(url: String, headers: Map<String, String>): String =
        Net.http.newCall(Downloads.req(url, headers)).execute().use { r -> if (!r.isSuccessful) throw Exception("HTTP ${r.code}"); r.body!!.string() }

    private fun abs(base: String, u: String) = try { base.toHttpUrl().resolve(u.trim())?.toString() ?: u } catch (_: Exception) { u }

    /** Qualities of a master playlist (empty if it is already a media playlist). */
    fun variants(url: String, headers: Map<String, String>): List<Variant> {
        val t = get(url, headers)
        if (!t.contains("#EXT-X-STREAM-INF")) return emptyList()
        val lines = t.lines(); val out = mutableListOf<Variant>()
        for (i in lines.indices) {
            val l = lines[i]
            if (!l.startsWith("#EXT-X-STREAM-INF")) continue
            val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: continue
            val res = Regex("RESOLUTION=(\\d+)x(\\d+)").find(l)
            val bw = Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0
            val h = res?.groupValues?.get(2)?.toIntOrNull() ?: 0
            out += Variant(abs(url, next), h, bw, if (h > 0) "${h}p" else "${bw / 1000} kbps")
        }
        return out.distinctBy { it.url }.sortedByDescending { it.bandwidth }
    }

    /** Total seconds of a media playlist (sum of #EXTINF). 0 if unknown. */
    fun duration(url: String, headers: Map<String, String>): Double = try {
        var t = get(url, headers)
        if (t.contains("#EXT-X-STREAM-INF")) { val v = variants(url, headers).firstOrNull(); if (v != null) t = get(v.url, headers) }
        Regex("#EXTINF:([0-9.]+)").findAll(t).sumOf { it.groupValues[1].toDoubleOrNull() ?: 0.0 }
    } catch (_: Exception) { 0.0 }

    /** Estimated bytes for a variant: bandwidth(bits/s) x duration / 8. 0 if unknown. */
    fun estimateSize(v: Variant, durationSec: Double): Long = if (v.bandwidth > 0 && durationSec > 0) (v.bandwidth * durationSec / 8).toLong() else 0L

    private class Seg(val url: String, val keyUrl: String?, val iv: ByteArray?, val seq: Long)

    suspend fun run(ctx: Context, d: Dl) {
        var url = d.url
        var text = get(url, d.headers)
        if (text.contains("#EXT-X-STREAM-INF")) { url = variants(url, d.headers).first().url; text = get(url, d.headers) }
        val segs = mutableListOf<Seg>()
        var key: String? = null; var iv: ByteArray? = null; var map: String? = null
        var seq = Regex("#EXT-X-MEDIA-SEQUENCE:(\\d+)").find(text)?.groupValues?.get(1)?.toLongOrNull() ?: 0
        for (raw in text.lines()) {
            val l = raw.trim()
            when {
                l.startsWith("#EXT-X-KEY") -> {
                    val m = Regex("METHOD=([^,]+)").find(l)?.groupValues?.get(1)
                    if (m == "NONE") { key = null; iv = null }
                    else if (m == "AES-128") {
                        key = abs(url, Regex("URI=\"([^\"]+)\"").find(l)!!.groupValues[1])
                        iv = Regex("IV=0[xX]([0-9a-fA-F]+)").find(l)?.groupValues?.get(1)?.let { h -> h.padStart(32, '0').chunked(2).map { it.toInt(16).toByte() }.toByteArray() }
                    } else throw Exception("Ye video DRM se mehfooz hai ($m) — download nahi ho sakti")
                }
                l.startsWith("#EXT-X-MAP") -> map = Regex("URI=\"([^\"]+)\"").find(l)?.groupValues?.get(1)?.let { abs(url, it) }
                l.isNotEmpty() && !l.startsWith("#") -> { segs += Seg(abs(url, l), key, iv, seq); seq++ }
            }
        }
        if (segs.isEmpty()) throw Exception("Playlist khali hai")
        d.segs = segs.size
        val dir = File(ctx.cacheDir, "dl/${d.id}").apply { mkdirs() }
        val keys = HashMap<String, ByteArray>()
        fun keyBytes(u: String) = synchronized(keys) { keys.getOrPut(u) { Net.http.newCall(Downloads.req(u, d.headers)).execute().use { it.body!!.bytes() } } }
        val done = java.util.concurrent.atomic.AtomicInteger(segs.indices.count { File(dir, "$it.ts").exists() })
        d.segDone = done.get()
        d.done.set(dir.listFiles()?.filter { it.name.endsWith(".ts") }?.sumOf { it.length() } ?: 0)
        val queue = java.util.concurrent.ConcurrentLinkedQueue(segs.indices.filter { !File(dir, "$it.ts").exists() })
        coroutineScope {
            (0 until Downloads.partsPerFile.coerceIn(2, 16)).map {
                async(Dispatchers.IO) {
                    while (true) {
                        val i = queue.poll() ?: break
                        val s = segs[i]; var fails = 0
                        while (true) {
                            coroutineContext.ensureActive()
                            try {
                                var b = Net.http.newCall(Downloads.req(s.url, d.headers)).execute().use { r -> if (!r.isSuccessful) throw Exception("HTTP ${r.code}"); r.body!!.bytes() }
                                if (s.keyUrl != null) {
                                    val ivb = s.iv ?: ByteArray(16).also { a -> for (k in 0 until 8) a[15 - k] = (s.seq shr (8 * k)).toByte() }
                                    val c = Cipher.getInstance("AES/CBC/PKCS5Padding"); c.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes(s.keyUrl), "AES"), IvParameterSpec(ivb))
                                    b = c.doFinal(b)
                                }
                                val tmp = File(dir, "$i.tmp"); tmp.writeBytes(b); tmp.renameTo(File(dir, "$i.ts"))
                                d.done.addAndGet(b.size.toLong()); d.segDone = done.incrementAndGet()
                                break
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e
                            } catch (e: Exception) { if (++fails > 6) throw Exception("Segment ${i + 1} fail: ${e.message}"); delay(700L * fails) }
                        }
                    }
                }
            }.awaitAll()
        }
        d.phase = "Jor rahi hun…"
        val ext = if (map != null) "mp4" else "ts"
        if (!d.name.endsWith(".$ext")) d.name = d.name.substringBeforeLast('.') + ".$ext"
        d.uri = Storage.create(ctx, d.name)
        d.total = d.done.get()
        Storage.channel(ctx, d.uri).use { out ->
            var pos = 0L
            fun put(bytes: ByteArray) { var w = 0; while (w < bytes.size) w += out.ch.write(ByteBuffer.wrap(bytes, w, bytes.size - w), pos + w); pos += bytes.size }
            if (map != null) put(Net.http.newCall(Downloads.req(map!!, d.headers)).execute().use { it.body!!.bytes() })
            for (i in segs.indices) put(File(dir, "$i.ts").readBytes())
        }
        Storage.finish(ctx, d.uri)
        dir.deleteRecursively()
    }
}

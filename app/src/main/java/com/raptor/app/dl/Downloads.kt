package com.raptor.app.dl

import android.content.Context
import com.raptor.app.data.Net
import com.raptor.app.data.Storage
import com.raptor.app.proxy.RaptorVpn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/** One part of a multi-connection download: bytes [start..end], next byte to fetch = pos. */
class Part(@Volatile var start: Long, @Volatile var end: Long, @Volatile var pos: Long)

class Dl(
    val id: String, var url: String, var name: String, val kind: String,   // kind: http | hls | yt
    val headers: Map<String, String>, var order: Long, val created: Long,
) {
    @Volatile var status = Downloads.QUEUED
    @Volatile var uri = ""
    @Volatile var total = -1L
    val done = AtomicLong(0)
    @Volatile var error = ""
    @Volatile var finished = 0L
    @Volatile var proxy = false
    @Volatile var ranges = false
    @Volatile var speed = 0L
    @Volatile var phase = ""
    var audioUrl = ""
    val parts = mutableListOf<Part>()
    var segs = 0; @Volatile var segDone = 0
    internal var lastDone = 0L
    val progress: Float get() = if (total > 0) (done.get().toFloat() / total).coerceIn(0f, 1f) else if (segs > 0) segDone.toFloat() / segs else 0f
}

/**
 * Raptor's download engine: every file is split into many parts that download at the same time
 * (like IDM), idle connections take over the biggest remaining part, and a queue with priority runs
 * N files at once (or one by one). Survives pauses and app restarts (resume).
 */
object Downloads {
    const val QUEUED = "queued"; const val RUNNING = "running"; const val PAUSED = "paused"; const val DONE = "done"; const val FAILED = "failed"

    private lateinit var app: Context
    private val lock = Any()
    private val items = mutableListOf<Dl>()
    private val jobs = HashMap<String, Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val tick = MutableStateFlow(0L)
    val totalSpeed = MutableStateFlow(0L)
    @Volatile private var dirty = false

    private fun sp() = app.getSharedPreferences("raptor_dl", Context.MODE_PRIVATE)
    var maxParallel: Int get() = sp().getInt("parallel", 3); set(v) { sp().edit().putInt("parallel", v.coerceIn(1, 6)).apply(); schedule() }
    var oneByOne: Boolean get() = sp().getBoolean("one", false); set(v) { sp().edit().putBoolean("one", v).apply(); schedule() }
    var partsPerFile: Int get() = sp().getInt("parts", 16); set(v) = sp().edit().putInt("parts", v.coerceIn(1, 32)).apply()

    fun list(): List<Dl> = synchronized(lock) { items.sortedWith(compareBy<Dl> { rank(it.status) }.thenBy { if (it.status == DONE) -it.finished else it.order }) }
    private fun rank(s: String) = when (s) { RUNNING -> 0; QUEUED -> 1; PAUSED -> 2; FAILED -> 3; else -> 4 }
    fun get(id: String) = synchronized(lock) { items.firstOrNull { it.id == id } }
    fun active() = synchronized(lock) { items.count { it.status == RUNNING || it.status == QUEUED } }

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        load()
        synchronized(lock) { items.filter { it.status == RUNNING }.forEach { it.status = QUEUED } }
        scope.launch {
            while (isActive) {
                var sum = 0L
                synchronized(lock) { items.forEach { d -> if (d.status == RUNNING) { val n = d.done.get(); d.speed = ((n - d.lastDone) * 2).coerceAtLeast(0); d.lastDone = n; sum += d.speed } else d.speed = 0 } }
                totalSpeed.value = sum
                tick.value = tick.value + 1
                if (dirty) { dirty = false; save() }
                delay(500)
            }
        }
        schedule()
    }

    // ------------------------------------------------------------ queue

    fun add(url: String, name: String, headers: Map<String, String> = emptyMap(), kind: String = "http", audioUrl: String = "", startNow: Boolean = false): Dl {
        val d: Dl
        synchronized(lock) {
            val o = if (startNow) (items.minOfOrNull { it.order } ?: 0) - 1 else (items.maxOfOrNull { it.order } ?: 0) + 1
            d = Dl(UUID.randomUUID().toString().take(12), url, Storage.safeName(name), kind, headers, o, System.currentTimeMillis())
            d.audioUrl = audioUrl
            items += d
        }
        changed(); schedule()
        if (startNow && d.status == QUEUED) start(d)
        return d
    }

    fun schedule() {
        if (!::app.isInitialized) return
        val toStart = mutableListOf<Dl>()
        synchronized(lock) {
            val limit = if (oneByOne) 1 else maxParallel
            var running = items.count { it.status == RUNNING }
            for (d in items.filter { it.status == QUEUED }.sortedBy { it.order }) {
                if (running >= limit) break
                toStart += d; running++
            }
        }
        toStart.forEach { start(it) }
        DownloadService.update(app)
    }

    private fun start(d: Dl) {
        synchronized(lock) {
            if (jobs[d.id]?.isActive == true) return
            d.status = RUNNING; d.error = ""; d.proxy = com.raptor.app.proxy.Rx9.isOn; d.lastDone = d.done.get()
            jobs[d.id] = scope.launch {
                try {
                    when (d.kind) { "hls" -> Hls.run(app, d); "yt" -> runYt(d); else -> runHttp(d) }
                    d.status = DONE; d.finished = System.currentTimeMillis(); d.phase = ""
                    Notify.done(app, d)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    if (d.status == RUNNING) d.status = PAUSED
                } catch (e: Throwable) {
                    d.status = FAILED; d.error = (e.message ?: e.javaClass.simpleName).take(160)
                } finally {
                    synchronized(lock) { jobs.remove(d.id) }
                    changed(); schedule()
                }
            }
        }
        changed()
    }

    fun pause(id: String) { val d = get(id) ?: return; d.status = PAUSED; jobs[id]?.cancel(); changed(); schedule() }
    fun resume(id: String) { val d = get(id) ?: return; if (d.status != DONE) { d.status = QUEUED; changed(); schedule() } }
    fun startNow(id: String) { val d = get(id) ?: return; synchronized(lock) { d.order = (items.minOfOrNull { it.order } ?: 0) - 1 }; d.status = QUEUED; start(d); schedule() }
    fun pauseAll() = list().filter { it.status == RUNNING || it.status == QUEUED }.forEach { pause(it.id) }
    fun resumeAll() = list().filter { it.status == PAUSED || it.status == FAILED }.forEach { resume(it.id) }

    fun remove(id: String, deleteFile: Boolean) {
        val d = get(id) ?: return
        jobs[id]?.cancel()
        synchronized(lock) { items.remove(d) }
        if (deleteFile || d.status != DONE) { if (d.uri.isNotBlank()) Storage.delete(app, d.uri); File(app.cacheDir, "dl/${d.id}").deleteRecursively() }
        changed(); schedule()
    }

    fun clearFinished() { synchronized(lock) { items.removeAll { it.status == DONE } }; changed() }

    /** Priority: move up (-1) or down (+1) among waiting/running items. */
    fun move(id: String, dir: Int) {
        synchronized(lock) {
            val q = items.filter { it.status != DONE }.sortedBy { it.order }
            val i = q.indexOfFirst { it.id == id }; val j = i + dir
            if (i < 0 || j !in q.indices) return
            val a = q[i]; val b = q[j]; val t = a.order; a.order = b.order; b.order = t
        }
        changed(); schedule()
    }

    /** Drag & drop result: new order of ids (waiting items). */
    fun reorder(ids: List<String>) { synchronized(lock) { ids.forEachIndexed { i, id -> items.firstOrNull { it.id == id }?.order = i.toLong() } }; changed(); schedule() }

    private fun changed() { dirty = true; tick.value = tick.value + 1 }

    // ------------------------------------------------------------ HTTP (multi-part)

    internal fun req(url: String, headers: Map<String, String>, range: String? = null): Request {
        val b = Request.Builder().url(url).header("User-Agent", headers["User-Agent"] ?: Net.UA)
        headers.forEach { (k, v) -> if (!k.equals("User-Agent", true) && !k.equals("Range", true)) b.header(k, v) }
        if (range != null) b.header("Range", range)
        return b.build()
    }

    private suspend fun runHttp(d: Dl) {
        if (d.uri.isBlank()) { d.uri = Storage.create(app, d.name); changed() }
        val out = Storage.channel(app, d.uri)
        try { fetchInto(d, d.url, d.parts, out.ch) { t -> d.total = t } } finally { out.close() }
        Storage.finish(app, d.uri)
    }

    /** Probes the server, splits into parts and downloads them in parallel into [ch]. */
    internal suspend fun fetchInto(d: Dl, url: String, parts: MutableList<Part>, ch: java.nio.channels.FileChannel, setTotal: (Long) -> Unit) {
        if (parts.isEmpty()) {
            d.phase = "Server check…"
            var total = -1L; var ranges = false
            Net.http.newCall(req(url, d.headers, "bytes=0-0")).execute().use { r ->
                if (!r.isSuccessful) throw Exception("Server ne mana kiya (HTTP ${r.code})")
                val cr = r.header("Content-Range")
                if (r.code == 206 && cr != null && cr.contains("/")) { ranges = true; total = cr.substringAfter('/').trim().toLongOrNull() ?: -1 }
                else total = r.body?.contentLength() ?: -1
            }
            d.ranges = ranges; setTotal(total)
            val n = if (ranges && total > 2_000_000) partsPerFile.coerceAtMost((total / 1_000_000).toInt().coerceAtLeast(1)) else 1
            if (n <= 1 || total <= 0) parts += Part(0, if (total > 0) total - 1 else Long.MAX_VALUE, 0)
            else { val size = total / n; for (i in 0 until n) { val s = i * size; parts += Part(s, if (i == n - 1) total - 1 else s + size - 1, s) } }
            changed()
        } else if (!d.ranges) { parts.clear(); parts += Part(0, if (d.total > 0) d.total - 1 else Long.MAX_VALUE, 0); d.done.set(0) }
        d.done.set(parts.sumOf { it.pos - it.start })
        d.phase = ""
        val pending = parts.filter { it.pos <= it.end }.toMutableList()
        coroutineScopeWorkers(d, url, parts, pending, ch)
        if (d.total > 0 && d.done.get() < d.total) throw Exception("Download adhoora raha — Retry karein")
    }

    private suspend fun coroutineScopeWorkers(d: Dl, url: String, parts: MutableList<Part>, pending: MutableList<Part>, ch: java.nio.channels.FileChannel) {
        kotlinx.coroutines.coroutineScope {
            val workers = (0 until maxOf(1, if (d.ranges) partsPerFile else 1)).map {
                async(Dispatchers.IO) {
                    while (true) {
                        val p = synchronized(parts) {
                            pending.removeFirstOrNull() ?: if (d.ranges) steal(parts) else null
                        } ?: break
                        runPart(d, url, p, ch)
                    }
                }
            }
            workers.awaitAll()
        }
    }

    /** An idle connection takes half of the biggest remaining part (keeps every connection busy until the end). */
    private fun steal(parts: MutableList<Part>): Part? {
        val big = parts.maxByOrNull { if (it.end == Long.MAX_VALUE) -1 else it.end - it.pos } ?: return null
        val left = big.end - big.pos
        if (big.end == Long.MAX_VALUE || left < 2_000_000) return null
        val mid = big.pos + left / 2
        val np = Part(mid + 1, big.end, mid + 1)
        big.end = mid
        parts += np
        return np
    }

    private suspend fun runPart(d: Dl, url: String, p: Part, ch: java.nio.channels.FileChannel) {
        var fails = 0
        val buf = ByteArray(256 * 1024)
        while (p.pos <= p.end) {
            coroutineContext.ensureActive()
            try {
                val range = if (d.ranges) "bytes=${p.pos}-${p.end}" else null
                val call = Net.http.newCall(req(url, d.headers, range))
                val job = coroutineContext[Job]
                val h = job?.invokeOnCompletion { call.cancel() }
                try {
                    call.execute().use { r ->
                        if (d.ranges && r.code != 206) throw Exception("HTTP ${r.code}")
                        if (!d.ranges && !r.isSuccessful) throw Exception("HTTP ${r.code}")
                        val inp = r.body!!.byteStream()
                        while (p.pos <= p.end) {
                            val want = if (p.end == Long.MAX_VALUE) buf.size.toLong() else minOf(buf.size.toLong(), p.end - p.pos + 1)
                            val n = inp.read(buf, 0, want.toInt())
                            if (n < 0) { if (p.end == Long.MAX_VALUE) { p.end = p.pos - 1; if (d.total <= 0) d.total = p.pos }; break }
                            var w = 0
                            while (w < n) w += ch.write(ByteBuffer.wrap(buf, w, n - w), p.pos + w)
                            p.pos += n; d.done.addAndGet(n.toLong()); fails = 0
                        }
                    }
                } finally { h?.dispose() }
                if (p.pos <= p.end && p.end != Long.MAX_VALUE) throw Exception("connection band hua")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                if (!d.ranges && p.pos > 0) throw Exception("Ye server resume support nahi karta: ${e.message}")
                if (++fails > 8) throw Exception("Part fail: ${e.message}")
                delay(800L * fails)
            }
        }
    }

    // ------------------------------------------------------------ YouTube HD (video + audio → one MP4)

    private suspend fun runYt(d: Dl) {
        val dir = File(app.cacheDir, "dl/${d.id}").apply { mkdirs() }
        val v = File(dir, "v.mp4"); val a = File(dir, "a.m4a")
        val vParts = d.parts
        d.phase = "Video…"
        java.io.RandomAccessFile(v, "rw").use { raf -> fetchInto(d, d.url, vParts, raf.channel) { t -> d.total = t } }
        val vTotal = d.total
        d.phase = "Audio…"
        val aParts = mutableListOf<Part>()
        val ad = Dl(d.id + "a", d.audioUrl, "a", "http", d.headers, 0, 0)
        java.io.RandomAccessFile(a, "rw").use { raf -> fetchInto(ad, d.audioUrl, aParts, raf.channel) { t -> d.total = vTotal + t } }
        d.done.set(vTotal + ad.done.get())
        d.phase = "Video + audio jor rahi hun…"
        val outF = File(dir, d.name.substringBeforeLast('.') + ".mp4")
        Merge.mux(v, a, outF)
        d.phase = "Save…"
        d.uri = Storage.importFile(app, outF)
        dir.deleteRecursively()
    }

    // ------------------------------------------------------------ persistence

    private fun file() = File(app.filesDir, "downloads.json")

    private fun save() {
        val a = JSONArray()
        synchronized(lock) {
            items.forEach { d ->
                a.put(JSONObject().put("id", d.id).put("url", d.url).put("name", d.name).put("kind", d.kind).put("order", d.order)
                    .put("created", d.created).put("status", d.status).put("uri", d.uri).put("total", d.total).put("done", d.done.get())
                    .put("error", d.error).put("finished", d.finished).put("proxy", d.proxy).put("ranges", d.ranges).put("audio", d.audioUrl)
                    .put("headers", JSONObject(d.headers as Map<*, *>))
                    .put("parts", JSONArray().apply { synchronized(d.parts) { d.parts.forEach { put(JSONArray().put(it.start).put(it.end).put(it.pos)) } } }))
            }
        }
        try { file().writeText(a.toString()) } catch (_: Exception) { }
    }

    private fun load() {
        try {
            val a = JSONArray(file().readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val h = o.optJSONObject("headers") ?: JSONObject()
                val d = Dl(o.getString("id"), o.getString("url"), o.getString("name"), o.optString("kind", "http"),
                    h.keys().asSequence().associateWith { h.getString(it) }, o.optLong("order"), o.optLong("created"))
                d.status = o.optString("status", QUEUED); d.uri = o.optString("uri"); d.total = o.optLong("total", -1); d.done.set(o.optLong("done"))
                d.error = o.optString("error"); d.finished = o.optLong("finished"); d.proxy = o.optBoolean("proxy"); d.ranges = o.optBoolean("ranges"); d.audioUrl = o.optString("audio")
                o.optJSONArray("parts")?.let { p -> for (k in 0 until p.length()) p.getJSONArray(k).let { x -> d.parts += Part(x.getLong(0), x.getLong(1), x.getLong(2)) } }
                items += d
            }
        } catch (_: Exception) { }
    }
}

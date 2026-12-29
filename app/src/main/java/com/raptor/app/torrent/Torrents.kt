package com.raptor.app.torrent

import android.content.Context
import com.raptor.app.data.Storage
import com.raptor.app.dl.DownloadService
import com.raptor.app.dl.Notify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.libtorrent4j.AlertListener
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.settings_pack
import java.io.File

/** Torrents with libtorrent: max connections, DHT/PEX/LSD, extra public trackers for more seeds. */
object Torrents {
    data class Item(val key: String, val source: String, var name: String, var handle: TorrentHandle? = null,
                    var paused: Boolean = false, var finished: Boolean = false, var moved: Boolean = false, var error: String = "")

    private lateinit var app: Context
    private var session: SessionManager? = null
    private val items = mutableListOf<Item>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val tick = MutableStateFlow(0L)
    var autoMove = true

    private val TRACKERS = listOf(
        "udp://tracker.opentrackr.org:1337/announce", "udp://open.stealth.si:80/announce", "udp://tracker.torrent.eu.org:451/announce",
        "udp://exodus.desync.com:6969/announce", "udp://open.demonii.com:1337/announce", "udp://tracker.moeking.me:6969/announce",
        "udp://explodie.org:6969/announce", "udp://tracker.dler.org:6969/announce", "udp://opentracker.io:6969/announce",
        "udp://tracker.tiny-vps.com:6969/announce", "https://tracker.tamersunion.org:443/announce", "udp://tracker1.bt.moack.co.kr:80/announce",
    )

    fun dir(ctx: Context) = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "Torrents").apply { mkdirs() }

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        scope.launch {
            try {
                val sp = SettingsPack()
                fun i(t: settings_pack.int_types, v: Int) = try { sp.setInteger(t.swigValue(), v) } catch (_: Throwable) { }
                fun b(t: settings_pack.bool_types, v: Boolean) = try { sp.setBoolean(t.swigValue(), v) } catch (_: Throwable) { }
                i(settings_pack.int_types.connections_limit, 600)
                i(settings_pack.int_types.active_downloads, 8)
                i(settings_pack.int_types.active_seeds, 4)
                i(settings_pack.int_types.active_limit, 20)
                i(settings_pack.int_types.max_out_request_queue, 1500)
                i(settings_pack.int_types.unchoke_slots_limit, 16)
                b(settings_pack.bool_types.enable_dht, true)
                b(settings_pack.bool_types.enable_lsd, true)
                b(settings_pack.bool_types.enable_upnp, true)
                b(settings_pack.bool_types.enable_natpmp, true)
                b(settings_pack.bool_types.announce_to_all_trackers, true)
                b(settings_pack.bool_types.announce_to_all_tiers, true)
                val s = SessionManager()
                s.addListener(object : AlertListener {
                    override fun types(): IntArray? = null
                    override fun alert(a: Alert<*>) {
                        when (a) {
                            is AddTorrentAlert -> {
                                val h = a.handle(); val hx = try { h.infoHash().toHex() } catch (_: Throwable) { "" }
                                synchronized(items) {
                                    val found = items.firstOrNull { x -> x.handle == null && (x.key.equals(hx, true) || x.name == h.name()) }
                                    if (found != null) { found.handle = h; if (found.paused) h.pause() }
                                }
                                tick.value = tick.value + 1
                            }
                            is TorrentFinishedAlert -> onFinished(a.handle())
                            else -> {}
                        }
                    }
                })
                s.start(SessionParams(sp))
                session = s
                load()
            } catch (e: Throwable) { session = null }
        }
    }

    private fun hashOf(magnet: String) = Regex("btih:([a-zA-Z0-9]+)").find(magnet)?.groupValues?.get(1)?.lowercase() ?: magnet.hashCode().toString()

    fun addMagnet(magnet: String, resumeOnly: Boolean = false) {
        val s = session ?: throw Exception("Torrent engine shuru nahi hua — app dobara kholein")
        var m = magnet.trim()
        if (!m.startsWith("magnet:")) throw Exception("Ye magnet link nahi")
        TRACKERS.forEach { if (!m.contains(java.net.URLEncoder.encode(it, "UTF-8"))) m += "&tr=" + java.net.URLEncoder.encode(it, "UTF-8") }
        val key = hashOf(m)
        if (!resumeOnly && synchronized(items) { items.any { it.key == key } }) throw Exception("Ye torrent pehle se list mein hai")
        val name = Regex("[?&]dn=([^&]+)").find(m)?.groupValues?.get(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") } ?: "Torrent ${key.take(8)}"
        if (!resumeOnly) synchronized(items) { items += Item(key, m, name) }
        s.download(m, dir(app), org.libtorrent4j.TorrentFlags.AUTO_MANAGED)
        save(); tick.value = tick.value + 1; DownloadService.update(app)
    }

    fun addFile(bytes: ByteArray, resumeOnly: Boolean = false, keyIn: String? = null) {
        val s = session ?: throw Exception("Torrent engine shuru nahi hua")
        val ti = TorrentInfo(bytes)
        val key = keyIn ?: ti.infoHash().toHex().lowercase()
        if (!resumeOnly) {
            if (synchronized(items) { items.any { it.key == key } }) throw Exception("Ye torrent pehle se list mein hai")
            File(app.filesDir, "torrents").mkdirs(); File(app.filesDir, "torrents/$key.torrent").writeBytes(bytes)
            synchronized(items) { items += Item(key, "file:$key", ti.name()) }
        }
        s.download(ti, dir(app))
        save(); tick.value = tick.value + 1; DownloadService.update(app)
    }

    fun list(): List<Item> = synchronized(items) { items.toList() }
    fun status(i: Item): TorrentStatus? = try { i.handle?.takeIf { it.isValid }?.status() } catch (_: Throwable) { null }
    fun activeCount() = if (!::app.isInitialized) 0 else list().count { !it.finished && !it.paused }
    fun totalSpeed(): Long = list().sumOf { (status(it)?.downloadPayloadRate() ?: 0).toLong() }

    fun pause(i: Item) { i.paused = true; try { i.handle?.pause() } catch (_: Throwable) { }; save(); tick.value = tick.value + 1 }
    fun resume(i: Item) { i.paused = false; try { i.handle?.resume() } catch (_: Throwable) { }; save(); tick.value = tick.value + 1; DownloadService.update(app) }

    fun remove(i: Item, deleteFiles: Boolean) {
        try { i.handle?.let { h -> if (deleteFiles) session?.remove(h, org.libtorrent4j.SessionHandle.DELETE_FILES) else session?.remove(h) } } catch (_: Throwable) { try { i.handle?.let { session?.remove(it) } } catch (_: Throwable) { } }
        synchronized(items) { items.remove(i) }
        File(app.filesDir, "torrents/${i.key}.torrent").delete()
        save(); tick.value = tick.value + 1
    }

    /** Files inside the torrent (name, size, wanted). */
    fun files(i: Item): List<Triple<String, Long, Boolean>> = try {
        val h = i.handle ?: return emptyList(); val ti = h.torrentFile() ?: return emptyList(); val fs = ti.files()
        val pr = h.filePriorities()
        (0 until fs.numFiles()).map { Triple(fs.fileName(it), fs.fileSize(it), pr.getOrNull(it) != Priority.IGNORE) }
    } catch (_: Throwable) { emptyList() }

    fun setWanted(i: Item, index: Int, want: Boolean) = try {
        val h = i.handle!!; val pr = h.filePriorities(); pr[index] = if (want) Priority.DEFAULT else Priority.IGNORE; h.prioritizeFiles(pr); tick.value = tick.value + 1
    } catch (_: Throwable) { }

    private fun onFinished(h: TorrentHandle) {
        val it = synchronized(items) { items.firstOrNull { x -> x.handle == h } } ?: return
        if (it.finished) return
        it.finished = true; save(); tick.value = tick.value + 1
        Notify.show(app, it.key.hashCode(), "✅ Torrent mukammal", it.name)
        if (autoMove) scope.launch { moveToDownloads(it) }
    }

    /** Copies the finished files to Download/Raptor/Torrents (visible in Files/Gallery) and stops seeding. */
    fun moveToDownloads(i: Item) {
        try {
            val h = i.handle ?: return; val ti = h.torrentFile() ?: return; val fs = ti.files()
            val base = dir(app)
            for (k in 0 until fs.numFiles()) {
                val f = File(base, fs.filePath(k)); if (f.exists() && f.length() > 0) Storage.importFile(app, f, "Torrents")
            }
            session?.remove(h)
            for (k in 0 until fs.numFiles()) File(base, fs.filePath(k)).delete()
            File(base, ti.name()).deleteRecursively()
            i.moved = true; i.handle = null; save(); tick.value = tick.value + 1
        } catch (e: Throwable) { i.error = "Move nahi hua: ${e.message}" }
    }

    // ---- persistence (re-added on start; libtorrent checks the files already downloaded and continues) ----
    private fun save() {
        if (!::app.isInitialized) return
        val a = JSONArray(); list().forEach { a.put(JSONObject().put("key", it.key).put("src", it.source).put("name", it.name).put("paused", it.paused).put("finished", it.finished).put("moved", it.moved)) }
        File(app.filesDir, "torrents.json").writeText(a.toString())
    }

    private fun load() {
        try {
            val a = JSONArray(File(app.filesDir, "torrents.json").readText())
            for (k in 0 until a.length()) {
                val o = a.getJSONObject(k)
                val it = Item(o.getString("key"), o.getString("src"), o.optString("name"), paused = o.optBoolean("paused"), finished = o.optBoolean("finished"), moved = o.optBoolean("moved"))
                synchronized(items) { items += it }
                if (it.moved) continue
                try {
                    if (it.source.startsWith("magnet:")) addMagnet(it.source, resumeOnly = true)
                    else addFile(File(app.filesDir, "torrents/${it.key}.torrent").readBytes(), resumeOnly = true, keyIn = it.key)
                } catch (e: Throwable) { it.error = e.message ?: "error" }
            }
        } catch (_: Exception) { }
        tick.value = tick.value + 1
    }
}

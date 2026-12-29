package com.raptor.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raptor.app.dl.Dl
import com.raptor.app.dl.Downloads
import com.raptor.app.dl.Notify
import com.raptor.app.player.PlayerActivity
import com.raptor.app.torrent.Torrents

fun openFile(ctx: Context, uri: String, name: String) {
    val u = Uri.parse(uri)
    val mime = com.raptor.app.data.Storage.mimeOf(name)
    if (mime.startsWith("video/") || mime.startsWith("audio/") || name.endsWith(".ts") || name.endsWith(".mkv")) {
        ctx.startActivity(Intent(ctx, PlayerActivity::class.java).setData(u).putExtra("title", name)); return
    }
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (_: Exception) { Ui.toast.value = "Is file ko kholne wali app nahi mili" }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadsScreen() {
    val ctx = LocalContext.current
    val tick by Downloads.tick.collectAsState()
    val ttick by Torrents.tick.collectAsState()
    val speed by Downloads.totalSpeed.collectAsState()
    val list = remember2(tick) { Downloads.list() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Mode", color = Dim, fontSize = 11.sp)
                        FlowRow {
                            listOf(1, 2, 3, 5).forEach { n -> Chip(if (n == 1) "1 ek waqt" else "$n ek saath", !Downloads.oneByOne && Downloads.maxParallel == n) { Downloads.oneByOne = false; Downloads.maxParallel = n } }
                            Chip("Ek ek kar ke (auto)", Downloads.oneByOne, Violet) { Downloads.oneByOne = true }
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) { Text("Total speed", color = Dim, fontSize = 11.sp); Text("${Notify.human(speed + Torrents.totalSpeed())}/s", color = Green, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                }
                Text("Har file ${Downloads.partsPerFile} hisson mein ek saath aati hai (full speed).  ${if (tick >= 0) "" else ""}", color = Dim, fontSize = 11.sp)
                RowSpaced { SmallBtn("⏸ Sab rokein") { Downloads.pauseAll() }; SmallBtn("▶ Sab chalao", Green) { Downloads.resumeAll() }; SmallBtn("🧹 Mukammal hatao", Dim) { Downloads.clearFinished() } }
            }
        }
        if (list.isEmpty() && Torrents.list().isEmpty()) item { Card { Text("Abhi koi download nahi. Browser mein video kholein aur ⬇ dabayein, ya Social mein link paste karein.", color = Dim, fontSize = 13.sp) } }
        val waiting = list.filter { it.status != Downloads.DONE }
        items(list, key = { it.id }) { d -> DlRow(ctx, d, waiting.indexOf(d) + 1, waiting.size) }
        val tl = Torrents.list()
        if (tl.isNotEmpty()) { item { Label("Torrents (${tl.size})  ${if (ttick >= 0) "" else ""}") }; items(tl, key = { "t" + it.key }) { TorrentRow(it) } }
        item { Text(" ", modifier = Modifier.padding(30.dp)) }
    }
}

@Composable private fun <T> remember2(k: Any, f: () -> T): T = androidx.compose.runtime.remember(k) { f() }

@Composable
private fun DlRow(ctx: Context, d: Dl, pos: Int, of: Int) {
    val color = when (d.status) { Downloads.RUNNING -> Green; Downloads.QUEUED -> Cyan; Downloads.PAUSED -> Amber; Downloads.FAILED -> Red; else -> Violet }
    Card(onClick = if (d.status == Downloads.DONE && d.uri.isNotBlank()) ({ openFile(ctx, d.uri, d.name) }) else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (pos > 0) Text("$pos", color = TextC, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = 8.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name, color = TextC, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                val sizeTxt = if (d.total > 0) "${Notify.human(d.done.get())} / ${Notify.human(d.total)}" else if (d.segs > 0) "${d.segDone}/${d.segs} hisse" else Notify.human(d.done.get())
                Text(listOfNotNull(sizeTxt, if (d.parts.size > 1) "${d.parts.size} parts" else null, if (d.kind == "hls") "stream" else if (d.kind == "yt") "HD merge" else null, if (d.proxy) "🛡 RX9" else null, d.phase.ifBlank { null }).joinToString(" · "), color = Dim, fontSize = 11.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(when (d.status) { Downloads.RUNNING -> "${(d.progress * 100).toInt()}%"; Downloads.QUEUED -> "Queue"; Downloads.PAUSED -> "Ruka"; Downloads.FAILED -> "Fail"; else -> "✓" }, color = color, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                if (d.status == Downloads.RUNNING) Text("${Notify.human(d.speed)}/s", color = Dim, fontSize = 11.sp)
            }
        }
        if (d.status != Downloads.DONE) Bar(d.progress, color)
        if (d.error.isNotBlank() && d.status == Downloads.FAILED) Text("⚠ ${d.error}", color = Red, fontSize = 11.sp)
        RowSpaced {
            when (d.status) {
                Downloads.RUNNING -> SmallBtn("⏸ Roko") { Downloads.pause(d.id) }
                Downloads.QUEUED -> SmallBtn("▶ Abhi shuru", Green) { Downloads.startNow(d.id) }
                Downloads.PAUSED, Downloads.FAILED -> SmallBtn(if (d.status == Downloads.FAILED) "⟳ Retry" else "▶ Chalao", Green) { Downloads.resume(d.id) }
                else -> SmallBtn("▶ Kholein", Cyan) { openFile(ctx, d.uri, d.name) }
            }
            if (d.status != Downloads.DONE) { if (pos > 1) SmallBtn("▲") { Downloads.move(d.id, -1) }; if (pos in 1 until of) SmallBtn("▼") { Downloads.move(d.id, +1) } }
            SmallBtn("🗑", Dim) { Downloads.remove(d.id, d.status != Downloads.DONE) }
        }
    }
}

@Composable
fun TorrentRow(i: Torrents.Item) {
    val st = Torrents.status(i)
    Card {
        Text("🧲 ${st?.name()?.ifBlank { null } ?: i.name}", color = TextC, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        val p = st?.progress() ?: if (i.finished) 1f else 0f
        Text(when {
            i.moved -> "✓ Mukammal · Download/Raptor/Torrents mein"
            st == null -> if (i.error.isNotBlank()) "⚠ ${i.error}" else "Metadata dhoond rahi hun…"
            else -> "${(p * 100).toInt()}% · ${Notify.human(st.totalWantedDone())}/${Notify.human(st.totalWanted())} · seeds ${st.numSeeds()} · peers ${st.numPeers()} · ${Notify.human(st.downloadPayloadRate().toLong())}/s"
        }, color = Dim, fontSize = 11.sp)
        if (!i.moved) Bar(p, Violet)
        RowSpaced {
            if (!i.finished) { if (i.paused) SmallBtn("▶ Chalao", Green) { Torrents.resume(i) } else SmallBtn("⏸ Roko") { Torrents.pause(i) } }
            if (i.finished && !i.moved) SmallBtn("📁 Downloads mein le jao", Cyan) { Thread { Torrents.moveToDownloads(i) }.start() }
            SmallBtn("🗑", Dim) { Torrents.remove(i, !i.moved) }
        }
    }
}

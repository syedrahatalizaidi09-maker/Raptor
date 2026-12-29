package com.raptor.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raptor.app.data.Net
import com.raptor.app.dl.Downloads
import com.raptor.app.dl.Hls
import com.raptor.app.dl.Notify
import com.raptor.app.proxy.RaptorVpn
import com.raptor.app.social.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Something the user can download (from the browser, a link, YouTube…). */
data class Ask(val url: String, val name: String, val headers: Map<String, String>, val kind: String = "http", val audioUrl: String = "", val note: String = "")

object Ui {
    val ask = mutableStateOf<Ask?>(null)
    val hls = mutableStateOf<Ask?>(null)
    val yt = mutableStateOf<Pair<String, Map<String, String>>?>(null)
    val toast = mutableStateOf("")
    val tab = mutableStateOf(0)

    fun offer(a: Ask) { if (a.kind == "hls") hls.value = a else ask.value = a }
}

private fun nameFrom(url: String, fallback: String): String {
    val n = url.substringBefore('?').substringAfterLast('/').let { java.net.URLDecoder.decode(it, "UTF-8") }
    return if (n.contains('.') && n.length in 3..120) n else fallback
}

/** Size check + name + "Abhi download" / "Queue mein". */
@Composable
fun AskDialog() {
    val a = Ui.ask.value ?: return
    var name by remember(a) { mutableStateOf(a.name.ifBlank { nameFrom(a.url, "video_${System.currentTimeMillis() / 1000}.mp4") }) }
    var size by remember(a) { mutableStateOf("…") }
    LaunchedEffect(a) {
        size = withContext(Dispatchers.IO) {
            try {
                Net.http.newCall(Downloads.req(a.url, a.headers, "bytes=0-0")).execute().use { r ->
                    val t = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: r.body?.contentLength() ?: -1
                    if (!r.isSuccessful) "HTTP ${r.code}" else if (t > 0) Notify.human(t) + if (r.code == 206) " · tez (kai hisson mein)" else " · ek connection" else "size maloom nahi"
                }
            } catch (e: Exception) { "check nahi hua" }
        }
    }
    AlertDialog(onDismissRequest = { Ui.ask.value = null }, containerColor = CardC,
        title = { Text("⬇ Download", color = TextC, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("File ka naam") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Size: $size", color = Dim, fontSize = 12.sp)
                if (a.note.isNotBlank()) Text(a.note, color = Dim, fontSize = 12.sp)
                if (com.raptor.app.proxy.Rx9.isOn) Text("🛡 RX9 proxy ke zariye download hoga", color = Green, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { Downloads.add(a.url, name, a.headers, a.kind, a.audioUrl, startNow = true); Ui.ask.value = null; Ui.toast.value = "Download shuru" }) { Text("Abhi download", color = Cyan, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { Downloads.add(a.url, name, a.headers, a.kind, a.audioUrl); Ui.ask.value = null; Ui.toast.value = "Queue mein daal diya" }) { Text("Queue mein", color = TextC) } })
}

/** HLS stream: pick the quality first. */
@Composable
fun HlsDialog() {
    val a = Ui.hls.value ?: return
    var list by remember(a) { mutableStateOf<List<Hls.Variant>?>(null) }
    var err by remember(a) { mutableStateOf("") }
    LaunchedEffect(a) { try { list = withContext(Dispatchers.IO) { Hls.variants(a.url, a.headers) } } catch (e: Exception) { err = e.message ?: "error" } }
    val base = a.name.ifBlank { "stream_${System.currentTimeMillis() / 1000}" }.substringBeforeLast('.')
    AlertDialog(onDismissRequest = { Ui.hls.value = null }, containerColor = CardC,
        title = { Text("Quality chunein", color = TextC, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    err.isNotBlank() -> Text("❌ $err", color = Red)
                    list == null -> CircularProgressIndicator(color = Cyan)
                    list!!.isEmpty() -> Text("Ek hi quality hai.", color = Dim)
                    else -> list!!.forEach { v ->
                        Card(onClick = { Ui.hls.value = null; Ui.ask.value = a.copy(url = v.url, name = "$base ${v.label}.mp4", kind = "hls") }) {
                            Text(v.label, color = TextC, fontWeight = FontWeight.Bold); Text("${v.bandwidth / 1000} kbps", color = Dim, fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = { if (list?.isEmpty() == true) TextButton(onClick = { Ui.hls.value = null; Ui.ask.value = a.copy(name = "$base.mp4", kind = "hls") }) { Text("Download", color = Cyan) } },
        dismissButton = { TextButton(onClick = { Ui.hls.value = null }) { Text("Band", color = Dim) } })
}

/** YouTube link → qualities (HD = video + audio joined). */
@Composable
fun YouTubeDialog() {
    val (url, headers) = Ui.yt.value ?: return
    var info by remember(url) { mutableStateOf<YouTube.Info?>(null) }
    var err by remember(url) { mutableStateOf("") }
    LaunchedEffect(url) { try { info = withContext(Dispatchers.IO) { YouTube.info(url) } } catch (e: Throwable) { err = (e.message ?: e.javaClass.simpleName).take(200) } }
    AlertDialog(onDismissRequest = { Ui.yt.value = null }, containerColor = CardC,
        title = { Text(info?.title ?: "YouTube", color = TextC, fontWeight = FontWeight.Bold, maxLines = 2) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Sirf apni ya ijazat wali videos download karein — YouTube ki shartein (terms) is ki ijazat nahi deti.", color = Amber, fontSize = 11.sp)
                when {
                    err.isNotBlank() -> Text("❌ YouTube ne jawab nahi diya: $err\n(YouTube apna tareeqa badalta rehta hai — Raptor ka naya version chahiye ho sakta hai.)", color = Red, fontSize = 12.sp)
                    info == null -> CircularProgressIndicator(color = Cyan)
                    else -> info!!.options.forEach { o ->
                        Card(onClick = {
                            Ui.yt.value = null
                            val safe = info!!.title.take(80)
                            Ui.ask.value = if (o.audioUrl.isNotBlank()) Ask(o.url, "$safe ${o.label.substringBefore(' ')}.mp4", headers, "yt", o.audioUrl, "HD: video aur audio alag aayenge, Raptor jor kar ek MP4 banayega")
                                           else Ask(o.url, "$safe.${o.ext}", headers)
                        }) { Text(o.label, color = TextC, fontWeight = FontWeight.Bold, fontSize = 13.sp); if (o.note.isNotBlank()) Text(o.note, color = Cyan, fontSize = 11.sp) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { Ui.yt.value = null }) { Text("Band", color = Dim) } })
}

@Composable
fun MediaRow(icon: String, title: String, sub: String, onClick: () -> Unit) {
    Card(onClick = onClick) { Text("$icon  $title", color = TextC, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2); if (sub.isNotBlank()) Text(sub, color = Dim, fontSize = 11.sp, maxLines = 1) }
}

fun defaultHeaders() = mapOf("User-Agent" to Net.UA)
@Suppress("unused") private fun Modifier.click(f: () -> Unit) = this.clickable(onClick = f)

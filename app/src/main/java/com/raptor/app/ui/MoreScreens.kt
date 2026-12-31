package com.raptor.app.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raptor.app.browser.Tabs
import com.raptor.app.data.History
import com.raptor.app.dl.Downloads
import com.raptor.app.dl.Notify
import com.raptor.app.player.PlayerActivity
import com.raptor.app.player.PlayerHolder
import com.raptor.app.proxy.Countries
import com.raptor.app.proxy.RaptorVpn
import com.raptor.app.proxy.FreeProxy
import com.raptor.app.proxy.Rx9
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.raptor.app.proxy.VpnGate
import com.raptor.app.speed.SpeedTest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/* ---------------- Player / library tab ---------------- */
@Composable
fun LibraryScreen() {
    val ctx = LocalContext.current
    val tick by Downloads.tick.collectAsState()
    val media = remember(tick) { Downloads.list().filter { it.status == Downloads.DONE && it.uri.isNotBlank() } }
    var mix by remember { mutableStateOf(PlayerHolder.mixWithOthers(ctx)) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) ctx.startActivity(Intent(ctx, PlayerActivity::class.java).setData(u))
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card {
                Text("▶ Raptor Player", color = TextC, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("Har format: MP4, MKV, AVI, TS, FLV, WEBM, MP3, FLAC… (FFmpeg codecs). Speed, Boost, Subtitle, A-B loop, PiP, background play.", color = Dim, fontSize = 11.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Doosri apps ke saath chale", color = TextC, fontSize = 13.sp)
                        Text("ON: Chrome/YouTube ki awaaz band nahi hogi, dono saath chalenge", color = Dim, fontSize = 11.sp)
                    }
                    Switch(mix, { mix = it; PlayerHolder.prefs(ctx).edit().putBoolean("mix", it).apply() }, colors = SwitchDefaults.colors(checkedTrackColor = Cyan))
                }
                Btn("📂 Phone se video kholein", Violet) { pick.launch(arrayOf("video/*", "audio/*")) }
            }
        }
        item { Label("Raptor ki downloads (${media.size})") }
        if (media.isEmpty()) item { Text("Abhi koi mukammal file nahi.", color = Dim, fontSize = 12.sp) }
        items(media, key = { it.id }) { d ->
            MediaRow(if (com.raptor.app.data.Storage.mimeOf(d.name).startsWith("audio")) "🎵" else "🎬", d.name, Notify.human(maxOf(d.total, d.done.get()))) { openFile(ctx, d.uri, d.name) }
        }
        item { Text(" ", Modifier.padding(30.dp)) }
    }
}

/* ---------------- Speed test ---------------- */
@Composable
fun SpeedScreen(onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var r by remember { mutableStateOf<SpeedTest.Result?>(null) }
    var running by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { SmallBtn("‹ Wapas") { onClose() }; Text("Internet speed", color = TextC, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
        val live = r?.live ?: 0.0
        Box(Modifier.fillMaxWidth().padding(10.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(220.dp)) {
                val sw = 18.dp.toPx(); val s = Size(size.width - sw, size.height - sw); val o = Offset(sw / 2, sw / 2)
                drawArc(Line, 150f, 240f, false, o, s, style = Stroke(sw, cap = StrokeCap.Round))
                val frac = (kotlin.math.log10(1 + live) / kotlin.math.log10(1001.0)).toFloat().coerceIn(0f, 1f)
                drawArc(Cyan, 150f, 240f * frac, false, o, s, style = Stroke(sw, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(String.format(Locale.US, "%.1f", live), color = TextC, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Text("Mbps", color = Dim); Text(r?.phase ?: "", color = Cyan, fontSize = 12.sp)
            }
        }
        r?.let { x ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Card(Modifier.weight(1f)) { Text("⬇ Download", color = Dim, fontSize = 11.sp); Text(String.format(Locale.US, "%.1f Mbps", x.downMbps), color = Green, fontWeight = FontWeight.Bold) }
                Card(Modifier.weight(1f)) { Text("⬆ Upload", color = Dim, fontSize = 11.sp); Text(String.format(Locale.US, "%.1f Mbps", x.upMbps), color = Violet, fontWeight = FontWeight.Bold) }
                Card(Modifier.weight(1f)) { Text("Ping", color = Dim, fontSize = 11.sp); Text("${x.pingMs} ms", color = Amber, fontWeight = FontWeight.Bold) }
            }
            if (!running && x.downMbps > 0) Card { Text("Is ka matlab", color = Cyan, fontWeight = FontWeight.Bold); SpeedTest.meaning(x).forEach { Text("• $it", color = TextC, fontSize = 13.sp) } }
        }
        Btn(if (running) "Test chal raha hai…" else "▶ Test shuru karein", Cyan, Modifier.fillMaxWidth(), enabled = !running) {
            running = true
            scope.launch { try { r = SpeedTest.run { r = it } } catch (e: Exception) { Ui.toast.value = "Test fail: ${e.message}" }; running = false }
        }
        Card {
            Text("Surfing vs Downloading", color = TextC, fontWeight = FontWeight.Bold)
            Text("• Surfing (pages, social): ping (ms) zyada ahem hai — kam ping = page jaldi khulta hai.\n• Downloading: Mbps ahem hai. 8 Mbps = 1 MB/second. Raptor ek file ko 16 hisson mein laata hai, is liye wo is speed ke qareeb pohanchta hai.\n• Proxy ON ho to speed server par depend karti hai — test proxy ke andar se hota hai.", color = Dim, fontSize = 12.sp)
            if (com.raptor.app.proxy.Rx9.isOn) Text("🛡 Abhi RX9 proxy ON hai — yeh speed proxy ke zariye hai.", color = Green, fontSize = 12.sp)
        }
    }
}

/* ---------------- History ---------------- */
@Composable
fun HistoryScreen(onClose: () -> Unit, open: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    var v by remember { mutableStateOf(0) }
    val fmt = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.US) }
    val all = remember(v) { History.all() }
    val list = all.filter { q.isBlank() || it.title.contains(q, true) || it.url.contains(q, true) }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SmallBtn("‹ Wapas") { onClose() }; Text("History (${all.size})", color = TextC, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
            SmallBtn("Sab mitao", Red) { History.clear(); v++ }
        }
        OutlinedTextField(q, { q = it }, label = { Text("🔍 Dhoondein") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list.take(500)) { h ->
                Card(onClick = { open(h.url) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(h.title, color = TextC, fontSize = 13.sp, maxLines = 1); Text(h.url, color = Dim, fontSize = 10.sp, maxLines = 1)
                            Text(fmt.format(Date(h.t)), color = Dim, fontSize = 10.sp)
                        }
                        SmallBtn("✕", Dim) { History.remove(h); v++ }
                    }
                }
            }
        }
    }
}

/* ---------------- Settings ---------------- */
@Composable
fun SettingsScreen(onClose: () -> Unit) {
    var parts by remember { mutableStateOf(Downloads.partsPerFile) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { SmallBtn("‹ Wapas") { onClose() }; Text("Settings", color = TextC, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
        Card {
            Text("Ek file ke hisse (connections): $parts", color = TextC)
            Text("Zyada = zyada speed (agar server ijazat de). 16 behtareen hai.", color = Dim, fontSize = 11.sp)
            Row { listOf(4, 8, 16, 24, 32).forEach { n -> Chip("$n", parts == n) { parts = n; Downloads.partsPerFile = n } } }
        }
        Card {
            Text("Files kahan save hoti hain", color = TextC, fontWeight = FontWeight.Bold)
            Text("Phone storage › Download › Raptor\n(Status: Raptor/Status · Torrents: Raptor/Torrents)", color = Dim, fontSize = 12.sp)
        }
        Card {
            Text("Background", color = TextC, fontWeight = FontWeight.Bold)
            Text("Downloads/torrents chalte waqt notification nazar aati hai — is se Android app ko band nahi karta. Kuch phones (Xiaomi, Oppo, Vivo) par Settings › Battery › Raptor › 'No restrictions' karein.", color = Dim, fontSize = 12.sp)
        }
        Card { Text("Raptor v1.3 · RX9 proxy built-in", color = Dim, fontSize = 11.sp) }
    }
}

/* ---------------- RX9 proxy sheet ---------------- */
@Composable
fun ProxySheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val st by RaptorVpn.state.collectAsState()
    val fp by FreeProxy.state.collectAsState()
    val sp = remember { RaptorVpn.prefs(ctx) }
    var mode by remember { mutableStateOf(sp.getString("mode", "fast") ?: "fast") }
    var cc by remember { mutableStateOf(RaptorVpn.country(ctx)) }
    var secure by remember { mutableStateOf<Map<String, Int>?>(null) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(mode) { if (mode == "secure" && secure == null) secure = try { VpnGate.countries(VpnGate.load(ctx.cacheDir)).associate { it.code to it.count } } catch (_: Exception) { emptyMap() } }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) RaptorVpn.send(ctx, RaptorVpn.ACTION_CONNECT) else Ui.toast.value = "Ijazat nahi mili"
    }
    fun connect() {
        RaptorVpn.setCountry(ctx, cc)
        if (mode == "fast") { if (st.phase != RaptorVpn.Phase.OFF) RaptorVpn.send(ctx, RaptorVpn.ACTION_DISCONNECT); FreeProxy.connect(ctx, cc) }
        else { FreeProxy.off(); val i = VpnService.prepare(ctx); if (i != null) perm.launch(i) else RaptorVpn.send(ctx, RaptorVpn.ACTION_CONNECT) }
    }
    fun disconnect() { FreeProxy.off(); if (st.phase != RaptorVpn.Phase.OFF) RaptorVpn.send(ctx, RaptorVpn.ACTION_DISCONNECT) }
    val busy = fp.phase == FreeProxy.Phase.FINDING || st.phase == RaptorVpn.Phase.FINDING || st.phase == RaptorVpn.Phase.CONNECTING
    val on = Rx9.isOn

    AlertDialog(onDismissRequest = onClose, containerColor = CardC,
        title = { Text("🛡 RX9 proxy (sirf Raptor ke liye)", color = TextC, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    Chip("⚡ Fast · har mulk", mode == "fast") { mode = "fast"; sp.edit().putString("mode", "fast").apply() }
                    Chip("🔒 Secure · VPN", mode == "secure", Violet) { mode = "secure"; sp.edit().putString("mode", "secure").apply() }
                }
                Text(if (mode == "fast") "Free proxy — duniya ka koi bhi mulk. Blocked sites kholne ke liye. VPN ijazat nahi chahiye." else "Encrypted VPN Gate server — zyada mehfooz, lekin kam mulk (sirf jahan server hain).", color = Dim, fontSize = 11.sp)
                val (txt, col) = when {
                    fp.phase == FreeProxy.Phase.ON -> "✅ ON (Fast) · ${Countries.flagOf(fp.country)} ${Countries.nameOf(fp.country)} · ${fp.proxy?.typeLabel} ${fp.proxy?.latencyMs} ms · ${fp.index + 1}/${fp.found}" to Green
                    st.phase == RaptorVpn.Phase.ON -> "✅ ON (Secure) · ${Countries.flagOf(st.country)} ${Countries.nameOf(st.country)} · ${st.ping} ms" to Green
                    fp.phase == FreeProxy.Phase.FINDING -> "🔎 ${fp.message}" to Amber
                    st.phase == RaptorVpn.Phase.FINDING || st.phase == RaptorVpn.Phase.CONNECTING -> "⏳ ${st.message.ifBlank { "Connect ho raha hai…" }}" to Amber
                    fp.phase == FreeProxy.Phase.ERROR -> "❌ ${fp.message}" to Red
                    st.phase == RaptorVpn.Phase.ERROR -> "❌ ${st.message}" to Red
                    else -> "OFF — Raptor seedha internet use kar raha hai" to Dim
                }
                Text(txt, color = col, fontSize = 13.sp)
                OutlinedTextField(q, { q = it }, label = { Text("🔍 Mulk dhoondein (${Countries.all.size} mulk)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                val sel = Countries.nameOf(cc)
                Text("Chuna hua: ${Countries.flagOf(cc)} $sel", color = Cyan, fontSize = 12.sp)
                LazyColumn(Modifier.heightIn(max = 250.dp)) {
                    val world = listOf(com.raptor.app.proxy.Country(Countries.AUTO, "Auto (sab se tez)")) + Countries.popular + Countries.all.filter { it.code !in Countries.popularCodes }
                    val shown = world.filter { q.isBlank() || it.name.contains(q, true) || it.code.equals(q, true) }
                    items(shown, key = { it.code + (if (it in Countries.popular) "p" else "") }) { c ->
                        val n = secure?.get(c.code)
                        val usable = mode == "fast" || c.code == Countries.AUTO || secure == null || (n ?: 0) > 0
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (cc == c.code) Color(0xFF22304F) else Color.Transparent)
                            .clickable { if (usable) cc = c.code else Ui.toast.value = "Is mulk ka Secure server nahi — '⚡ Fast' mode chunein" }.padding(vertical = 8.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${c.flag}  ${c.name}", color = if (usable) TextC else Dim, fontSize = 14.sp, modifier = Modifier.weight(1f))
                            if (mode == "secure" && n != null && n > 0) Text("$n server", color = Violet, fontSize = 11.sp)
                        }
                    }
                }
                if (mode == "secure" && secure?.isEmpty() == true) Text("VPN Gate ki list nahi aayi (shayad aap ke mulk mein block hai). '⚡ Fast' mode use karein.", color = Red, fontSize = 12.sp)
            }
        },
        confirmButton = {
            Row {
                if (on) TextButton(onClick = { if (FreeProxy.isOn) FreeProxy.next(ctx) else RaptorVpn.send(ctx, RaptorVpn.ACTION_NEXT) }) { Text("Agla server", color = Amber) }
                if (on || busy) TextButton(onClick = { disconnect() }) { Text("Band", color = Red) }
                TextButton(onClick = { connect() }) { Text(if (on) "Badlein" else "Connect", color = Cyan, fontWeight = FontWeight.Bold) }
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Theek", color = Dim) } })
}

@Suppress("unused") private fun tabsN() = Tabs.tabs.size

@Composable
fun CrashDialog(text: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    androidx.compose.material3.AlertDialog(onDismissRequest = onClose, containerColor = CardC,
        title = { Text("⚠ Raptor band ho gayi thi", color = Red, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) },
        text = {
            androidx.compose.foundation.layout.Column(androidx.compose.foundation.layout.Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                Text("Ye error report mujhe bhej dein taake main theek kar sakun:", color = Dim, fontSize = 13.sp)
                Text(text.take(3000), color = TextC, fontSize = 11.sp)
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = {
            (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("crash", text)); Ui.toast.value = "Copy ho gaya — mujhe paste kar dein"
        }) { Text("📋 Copy", color = Cyan) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onClose) { Text("Theek", color = Dim) } })
}

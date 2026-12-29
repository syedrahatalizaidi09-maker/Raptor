package com.raptor.app.ui

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.raptor.app.browser.Tab
import com.raptor.app.browser.Tabs
import com.raptor.app.data.History
import com.raptor.app.social.YouTube

object BrowserUi { val showTabs = mutableStateOf(false); val showMedia = mutableStateOf(false); val showMenu = mutableStateOf(false) }

fun askFromBrowser(u: String, name: String, ua: String) { Ui.ask.value = Ask(u, name, Tabs.cur()?.headersFor(u) ?: mapOf("User-Agent" to ua)) }

@Composable
fun BrowserScreen(onHistory: () -> Unit) {
    val ctx = LocalContext.current
    if (Tabs.tabs.isEmpty()) Tabs.open(ctx, Tabs.HOME, ::askFromBrowser)
    val t = Tabs.cur() ?: return
    val focus = LocalFocusManager.current
    var addr by remember(t.id, t.url.value) { mutableStateOf(t.url.value) }

    Column(Modifier.fillMaxSize()) {
        // address bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(50)).background(CardC).border(1.dp, Line, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                BasicTextField(addr, { addr = it }, singleLine = true, textStyle = TextStyle(color = TextC, fontSize = 13.sp), cursorBrush = SolidColor(Cyan),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { t.web.loadUrl(Tabs.normalize(addr)); focus.clearFocus() }), modifier = Modifier.fillMaxWidth())
            }
            SmallBtn(if (History.isMarked(t.url.value)) "★" else "☆", Amber) { History.toggle(t.url.value, t.title.value); addr = addr + "" }
            Box(Modifier.size(32.dp).border(1.5.dp, TextC, RoundedCornerShape(7.dp)).clickable { BrowserUi.showTabs.value = true }, contentAlignment = Alignment.Center) {
                Text("${Tabs.tabs.size}", color = TextC, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            SmallBtn("⋮") { BrowserUi.showMenu.value = true }
        }
        if (t.progress.value in 1..99) LinearProgressIndicator(progress = { t.progress.value / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp), color = Cyan, trackColor = Bg)
        Box(Modifier.weight(1f)) {
            key(t.id) {
                AndroidView(factory = { _ -> (t.web.parent as? ViewGroup)?.removeView(t.web); t.web }, modifier = Modifier.fillMaxSize())
            }
            val yt = YouTube.isYouTube(t.url.value) && (t.url.value.contains("watch") || t.url.value.contains("shorts") || t.url.value.contains("youtu.be"))
            val n = t.media.size + if (yt) 1 else 0
            if (n > 0) {
                Box(Modifier.align(Alignment.BottomEnd).padding(18.dp).clip(RoundedCornerShape(50)).background(Cyan).clickable { BrowserUi.showMedia.value = true }.padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Text("⬇ $n", color = Color(0xFF062029), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (BrowserUi.showMedia.value) MediaSheet(t)
    if (BrowserUi.showTabs.value) TabsSheet()
    if (BrowserUi.showMenu.value) AlertDialog(onDismissRequest = { BrowserUi.showMenu.value = false }, containerColor = CardC,
        title = { Text("Browser", color = TextC) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                MediaRow("＋", "Naya tab", "") { BrowserUi.showMenu.value = false; Tabs.open(ctx, Tabs.HOME, ::askFromBrowser) }
                MediaRow("🕘", "History", "") { BrowserUi.showMenu.value = false; onHistory() }
                MediaRow("⟳", "Reload", "") { BrowserUi.showMenu.value = false; t.web.reload() }
                MediaRow("→", "Aage", "") { BrowserUi.showMenu.value = false; if (t.web.canGoForward()) t.web.goForward() }
                MediaRow("🏠", "Home (Google)", "") { BrowserUi.showMenu.value = false; t.web.loadUrl(Tabs.HOME) }
                Label("Bookmarks")
                History.bookmarks().forEach { b -> MediaRow("★", b.title, b.url) { BrowserUi.showMenu.value = false; t.web.loadUrl(b.url) } }
            }
        }, confirmButton = { TextButton(onClick = { BrowserUi.showMenu.value = false }) { Text("Band", color = Dim) } })
}

@Composable
private fun MediaSheet(t: Tab) {
    AlertDialog(onDismissRequest = { BrowserUi.showMedia.value = false }, containerColor = CardC,
        title = { Text("⚡ Is page par mili files", color = Cyan, fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (YouTube.isYouTube(t.url.value)) item {
                    MediaRow("▶", "YouTube — quality chunein", "720p, 1080p HD, sirf audio…") { BrowserUi.showMedia.value = false; Ui.yt.value = t.url.value to t.headersFor(t.url.value) }
                }
                items(t.media.toList()) { m ->
                    val icon = when (m.kind) { "hls" -> "📺"; "audio" -> "🎵"; else -> "🎬" }
                    MediaRow(icon, m.label.ifBlank { "Video" }, m.url.take(70)) {
                        BrowserUi.showMedia.value = false
                        Ui.offer(Ask(m.url, if (m.kind == "hls") t.title.value.take(60) else "", t.headersFor(m.url), if (m.kind == "hls") "hls" else "http"))
                    }
                }
                item { Text("Video nazar na aaye to pehle page par video play karein, phir ⬇ dabayein. Instagram/FB stories ke liye isi browser mein login karein.", color = Dim, fontSize = 11.sp) }
            }
        }, confirmButton = { TextButton(onClick = { BrowserUi.showMedia.value = false }) { Text("Band", color = Dim) } })
}

@Composable
private fun TabsSheet() {
    val ctx = LocalContext.current
    AlertDialog(onDismissRequest = { BrowserUi.showTabs.value = false }, containerColor = CardC,
        title = { Row(verticalAlignment = Alignment.CenterVertically) { Text("Tabs (${Tabs.tabs.size})", color = TextC, modifier = Modifier.weight(1f)); SmallBtn("＋ Naya", Cyan) { Tabs.open(ctx, Tabs.HOME, ::askFromBrowser); BrowserUi.showTabs.value = false } } },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(Tabs.tabs.toList()) { i, tab ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (i == Tabs.current.value) Color(0xFF22304F) else Bg)
                        .clickable { Tabs.current.value = i; BrowserUi.showTabs.value = false }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(tab.title.value.ifBlank { "Tab" }, color = TextC, fontSize = 13.sp, maxLines = 1); Text(tab.url.value, color = Dim, fontSize = 10.sp, maxLines = 1) }
                        SmallBtn("✕", Red) { Tabs.close(i); if (Tabs.tabs.isEmpty()) Tabs.open(ctx, Tabs.HOME, ::askFromBrowser) }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { BrowserUi.showTabs.value = false }) { Text("Band", color = Dim) } })
}

@Suppress("unused") @Composable private fun Dot(c: Color) = Spacer(Modifier.size(8.dp).clip(CircleShape).background(c))

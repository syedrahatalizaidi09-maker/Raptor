package com.raptor.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.raptor.app.MainActivity
import com.raptor.app.R
import com.raptor.app.browser.AdBlock
import com.raptor.app.browser.BrowserPrefs
import com.raptor.app.browser.Tab
import com.raptor.app.browser.Tabs
import com.raptor.app.data.History
import com.raptor.app.social.YouTube

object BrowserUi {
    val showTabs = mutableStateOf(false); val showMedia = mutableStateOf(false); val showMenu = mutableStateOf(false)
    val find = mutableStateOf(false); val showMarks = mutableStateOf(false)
}

fun askFromBrowser(u: String, name: String, ua: String) { Ui.ask.value = Ask(u, name, Tabs.cur()?.headersFor(u) ?: mapOf("User-Agent" to ua)) }

private fun copy(ctx: Context, s: String) { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", s)); Ui.toast.value = "Copy ho gaya" }
private fun share(ctx: Context, s: String) = ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s), "Share"))

@Composable
fun BrowserScreen(onHistory: () -> Unit) {
    val ctx = LocalContext.current
    if (Tabs.tabs.isEmpty()) Tabs.open(ctx, Tabs.HOME, ::askFromBrowser)
    val t = Tabs.cur() ?: return
    val focus = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    var addr by remember(t.id, t.url.value, focused) { mutableStateOf(TextFieldValue(if (focused) t.url.value else pretty(t.url.value), TextRange(0, if (focused) t.url.value.length else 0))) }
    var dragX by remember { mutableStateOf(0f) }
    var mk by remember { mutableIntStateOf(0) }

    fun go(s: String) { t.web.loadUrl(Tabs.normalize(s)); focus.clearFocus() }

    Column(Modifier.fillMaxSize()) {
        // ---------- big address bar (swipe left/right on it = switch tab) ----------
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
            .pointerInput(Tabs.tabs.size) { detectHorizontalDragGestures(onDragEnd = { if (dragX > 120) Tabs.switch(-1) else if (dragX < -120) Tabs.switch(1); dragX = 0f }) { _, d -> dragX += d } },
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(24.dp)).background(if (t.incognito) Color(0xFF2A2140) else CardC)
                .border(1.dp, if (focused) Cyan else Line, RoundedCornerShape(24.dp)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (t.incognito) "🕶" else if (t.url.value.startsWith("https")) "🔒" else "ⓘ", fontSize = 15.sp, color = Dim)
                Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    if (addr.text.isEmpty()) Text("Search ya website likhein", color = Dim, fontSize = 16.sp)
                    BasicTextField(addr, { addr = it }, singleLine = true, textStyle = TextStyle(color = TextC, fontSize = 16.sp), cursorBrush = SolidColor(Cyan),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { go(addr.text) }),
                        modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused })
                }
                if (focused && addr.text.isNotEmpty()) Text("✕", color = Dim, fontSize = 18.sp, modifier = Modifier.clickable { addr = TextFieldValue("") }.padding(4.dp))
                else Text(if (mk >= 0 && History.isMarked(t.url.value)) "★" else "☆", color = Amber, fontSize = 20.sp, modifier = Modifier.clickable { History.toggle(t.url.value, t.title.value); mk++ }.padding(4.dp))
            }
            Box(Modifier.padding(start = 8.dp).size(36.dp).border(2.dp, TextC, RoundedCornerShape(8.dp)).clickable { BrowserUi.showTabs.value = true }, contentAlignment = Alignment.Center) {
                Text("${Tabs.tabs.size}", color = TextC, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Text("⋮", color = TextC, fontSize = 26.sp, modifier = Modifier.clickable { BrowserUi.showMenu.value = true }.padding(horizontal = 10.dp))
        }
        if (t.progress.intValue in 1..99) LinearProgressIndicator(progress = { t.progress.intValue / 100f }, modifier = Modifier.fillMaxWidth().height(3.dp), color = Cyan, trackColor = Bg)

        Box(Modifier.weight(1f)) {
            key(t.id) { AndroidView(factory = { _ -> (t.root.parent as? ViewGroup)?.removeView(t.root); t.root }, modifier = Modifier.fillMaxSize()) }

            // edge swipes: left edge → back, right edge → forward
            EdgeSwipe(Modifier.align(Alignment.CenterStart), "‹") { if (t.web.canGoBack()) t.web.goBack() }
            EdgeSwipe(Modifier.align(Alignment.CenterEnd), "›", fromRight = true) { if (t.web.canGoForward()) t.web.goForward() }

            val yt = YouTube.isYouTube(t.url.value) && (t.url.value.contains("watch") || t.url.value.contains("shorts") || t.url.value.contains("youtu.be"))
            val n = t.media.size + if (yt) 1 else 0
            if (!focused) {
                Box(Modifier.align(Alignment.BottomEnd).padding(18.dp).clip(RoundedCornerShape(50)).background(if (n > 0) Cyan else CardC)
                    .border(if (n > 0) 0.dp else 1.dp, Line, RoundedCornerShape(50)).clickable { BrowserUi.showMedia.value = true }.padding(horizontal = 20.dp, vertical = 14.dp)) {
                    Text(if (n > 0) "⬇  $n" else "⬇", color = if (n > 0) Color(0xFF062029) else TextC, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (BrowserUi.find.value) FindBar(t, Modifier.align(Alignment.BottomCenter))

            // suggestions while typing
            if (focused) Suggestions(addr.text) { go(it) }
        }
    }

    if (BrowserUi.showMedia.value) MediaSheet(t)
    if (BrowserUi.showTabs.value) TabsSheet()
    if (BrowserUi.showMenu.value) MenuSheet(t, onHistory)
    if (BrowserUi.showMarks.value) MarksSheet(t)
    LongPressSheet()
}

private fun pretty(u: String) = u.removePrefix("https://").removePrefix("http://").removePrefix("www.").removeSuffix("/")

@Composable
private fun EdgeSwipe(modifier: Modifier, arrow: String, fromRight: Boolean = false, act: () -> Unit) {
    var d by remember { mutableStateOf(0f) }
    Box(modifier.width(16.dp).fillMaxHeight(0.7f).pointerInput(Unit) {
        detectHorizontalDragGestures(onDragEnd = { if ((if (fromRight) -d else d) > 140) act(); d = 0f }, onDragCancel = { d = 0f }) { _, x -> d += x }
    }) {
        val p = ((if (fromRight) -d else d) / 140f).coerceIn(0f, 1f)
        if (p > 0.05f) Box(Modifier.align(Alignment.Center).size((28 + 16 * p).dp).clip(RoundedCornerShape(50)).background(Cyan.copy(alpha = 0.3f + 0.6f * p)), contentAlignment = Alignment.Center) {
            Text(arrow, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun Suggestions(q: String, pick: (String) -> Unit) {
    val list = remember(q) {
        val marks = History.bookmarks().map { "★" to it }
        val hist = History.all().distinctBy { it.url }.map { "🕘" to com.raptor.app.data.Mark(it.url, it.title) }
        (marks + hist).filter { q.isBlank() || it.second.url.contains(q, true) || it.second.title.contains(q, true) }.distinctBy { it.second.url }.take(7)
    }
    Column(Modifier.fillMaxWidth().background(Bg).padding(horizontal = 10.dp)) {
        if (q.isNotBlank() && !q.contains(".")) Row(Modifier.fillMaxWidth().clickable { pick(q) }.padding(12.dp)) { Text("🔍  ", fontSize = 16.sp); Text("\"$q\" dhoondein — ${BrowserPrefs.ENGINES[BrowserPrefs.engine].first}", color = Cyan, fontSize = 15.sp) }
        list.forEach { (ic, m) ->
            Row(Modifier.fillMaxWidth().clickable { pick(m.url) }.padding(vertical = 10.dp, horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$ic  ", fontSize = 15.sp, color = Dim)
                Column { Text(m.title, color = TextC, fontSize = 15.sp, maxLines = 1); Text(pretty(m.url), color = Dim, fontSize = 12.sp, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun FindBar(t: Tab, modifier: Modifier) {
    var q by remember { mutableStateOf("") }
    var res by remember { mutableStateOf("") }
    remember(t.id) { t.web.setFindListener { active, count, done -> if (done) res = if (count == 0) "0" else "${active + 1}/$count" }; 0 }
    Row(modifier.fillMaxWidth().background(CardC).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(Bg).padding(10.dp)) {
            if (q.isEmpty()) Text("Page mein dhoondein…", color = Dim, fontSize = 15.sp)
            BasicTextField(q, { q = it; t.web.findAllAsync(it) }, singleLine = true, textStyle = TextStyle(color = TextC, fontSize = 15.sp), cursorBrush = SolidColor(Cyan), modifier = Modifier.fillMaxWidth())
        }
        Text(" $res ", color = Dim, fontSize = 13.sp)
        SmallBtn("▲") { t.web.findNext(false) }; SmallBtn("▼") { t.web.findNext(true) }
        SmallBtn("✕", Red) { t.web.clearMatches(); BrowserUi.find.value = false }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MenuSheet(t: Tab, onHistory: () -> Unit) {
    val ctx = LocalContext.current
    var v by remember { mutableIntStateOf(0) }   // forces refresh of toggles
    fun close() { BrowserUi.showMenu.value = false }
    AlertDialog(onDismissRequest = { close() }, containerColor = CardC,
        title = { Text("Browser ${if (v >= 0) "" else ""}", color = TextC, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Tile("＋", "Naya tab") { close(); Tabs.open(ctx, Tabs.HOME, ::askFromBrowser) }
                    Tile("🕶", "Incognito") { close(); Tabs.open(ctx, Tabs.HOME, ::askFromBrowser, incognito = true); Ui.toast.value = "Incognito: history save nahi hogi" }
                    Tile("🕘", "History") { close(); onHistory() }
                    Tile("★", "Bookmarks") { close(); BrowserUi.showMarks.value = true }
                    Tile("⟳", "Reload") { close(); t.web.reload() }
                    Tile("→", "Aage") { close(); if (t.web.canGoForward()) t.web.goForward() }
                    Tile("🔍", "Page mein dhoondo") { close(); BrowserUi.find.value = true }
                    Tile("⬆", "Upar jao") { close(); t.web.pageUp(true) }
                    Tile("↗", "Share") { close(); share(ctx, t.url.value) }
                    Tile("⧉", "Link copy") { close(); copy(ctx, t.url.value) }
                    Tile("📄", "PDF save") {
                        close()
                        try { (ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager).print(t.title.value.ifBlank { "Raptor page" }, t.web.createPrintDocumentAdapter(t.title.value.ifBlank { "page" }), PrintAttributes.Builder().build()) }
                        catch (e: Exception) { Ui.toast.value = "PDF nahi ban saki" }
                    }
                    Tile("🌐", "Translate") { close(); t.web.loadUrl("https://translate.google.com/translate?sl=auto&tl=ur&u=" + Uri.encode(t.url.value)) }
                    Tile("📌", "Home screen") {
                        close()
                        val i = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(t.url.value)).putExtra("browse", true)
                        try {
                            val sc = ShortcutInfoCompat.Builder(ctx, "web" + t.url.value.hashCode()).setShortLabel(t.title.value.ifBlank { pretty(t.url.value) }.take(20))
                                .setIcon(IconCompat.createWithResource(ctx, R.mipmap.ic_launcher)).setIntent(i).build()
                            if (!ShortcutManagerCompat.requestPinShortcut(ctx, sc, null)) Ui.toast.value = "Ye launcher shortcut nahi leta"
                        } catch (e: Exception) { Ui.toast.value = "Shortcut nahi bana" }
                    }
                    Tile("🧭", "Doosre browser mein") { close(); try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(t.url.value))) } catch (_: Exception) { } }
                    Tile("🧹", "Cookies/cache saaf") {
                        close(); CookieManager.getInstance().removeAllCookies(null); WebStorage.getInstance().deleteAllData()
                        Tabs.tabs.forEach { it.web.clearCache(true) }; Ui.toast.value = "Saaf ho gaya (logins bhi nikal gaye)"
                    }
                }
                Label("Settings")
                Toggle("🖥 Desktop mode (is tab mein)", t.desktop.value) { t.setDesktop(it); v++ }
                Toggle("🛡 Ad blocker${if (AdBlock.blocked > 0) " · ${AdBlock.blocked} ads roke" else ""}", BrowserPrefs.adBlock) { BrowserPrefs.adBlock = it; v++; t.web.reload() }
                Toggle("🌙 Websites dark", BrowserPrefs.darkWeb) { BrowserPrefs.darkWeb = it; Tabs.applyAll(); v++ }
                Toggle("⚙ JavaScript", BrowserPrefs.jsOn) { BrowserPrefs.jsOn = it; Tabs.applyAll(); t.web.reload(); v++ }
                Toggle("🖥 Har naya tab desktop mode mein", BrowserPrefs.desktopDefault) { BrowserPrefs.desktopDefault = it; v++ }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("🔠 Text size ${BrowserPrefs.textZoom}%", color = TextC, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    SmallBtn("A−") { BrowserPrefs.textZoom = (BrowserPrefs.textZoom - 10).coerceAtLeast(60); Tabs.applyAll(); v++ }
                    SmallBtn("A+") { BrowserPrefs.textZoom = (BrowserPrefs.textZoom + 10).coerceAtMost(200); Tabs.applyAll(); v++ }
                }
                Text("🔎 Search engine", color = TextC, fontSize = 14.sp)
                FlowRow { BrowserPrefs.ENGINES.forEachIndexed { i, (n, _) -> Chip(n, BrowserPrefs.engine == i) { BrowserPrefs.engine = i; v++ } } }
                Text("Gestures: upar se neeche kheenchein = reload · left kinare se kheenchein = wapas · right kinare se = aage · address bar par left/right = tab badlein", color = Dim, fontSize = 11.sp)
            }
        }, confirmButton = { TextButton(onClick = { close() }) { Text("Band", color = Dim) } })
}

@Composable
private fun Tile(icon: String, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = 20.sp, color = Cyan, modifier = Modifier.width(38.dp)); Text(label, color = TextC, fontSize = 16.sp)
    }
}

@Composable
private fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { set(!on) }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextC, fontSize = 14.sp, modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(on, set, colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Cyan))
    }
}

@Composable
private fun MarksSheet(t: Tab) {
    var v by remember { mutableIntStateOf(0) }
    val marks = remember(v) { History.bookmarks() }
    AlertDialog(onDismissRequest = { BrowserUi.showMarks.value = false }, containerColor = CardC,
        title = { Text("★ Bookmarks", color = TextC, fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(marks) { b ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Bg).clickable { BrowserUi.showMarks.value = false; t.web.loadUrl(b.url) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(b.title, color = TextC, fontSize = 14.sp, maxLines = 1); Text(pretty(b.url), color = Dim, fontSize = 11.sp, maxLines = 1) }
                        SmallBtn("✕", Dim) { History.toggle(b.url, b.title); v++ }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { BrowserUi.showMarks.value = false }) { Text("Band", color = Dim) } })
}

@Composable
private fun LongPressSheet() {
    val ctx = LocalContext.current
    val lp = Tabs.longPress.value ?: return
    fun close() { Tabs.longPress.value = null }
    val headers = Tabs.cur()?.headersFor(lp.link ?: lp.image ?: "") ?: defaultHeaders()
    AlertDialog(onDismissRequest = { close() }, containerColor = CardC,
        title = { Text((lp.link ?: lp.image ?: "").take(90), color = Dim, fontSize = 12.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                lp.link?.let { l ->
                    MediaRow("＋", "Naye tab mein kholein", "") { close(); Tabs.open(ctx, l, ::askFromBrowser) }
                    MediaRow("⧉", "Peeche naye tab mein", "") { close(); Tabs.open(ctx, l, ::askFromBrowser, background = true); Ui.toast.value = "Tab khul gaya" }
                    MediaRow("🕶", "Incognito tab mein", "") { close(); Tabs.open(ctx, l, ::askFromBrowser, incognito = true) }
                    MediaRow("📋", "Link copy", "") { close(); copy(ctx, l) }
                    MediaRow("↗", "Link share", "") { close(); share(ctx, l) }
                    MediaRow("⬇", "Link download karein", "") { close(); Ui.ask.value = Ask(l, "", headers) }
                }
                lp.image?.let { im ->
                    if (im.startsWith("http")) {
                        MediaRow("🖼", "Tasveer download", "") { close(); Ui.ask.value = Ask(im, "", headers) }
                        MediaRow("👁", "Tasveer naye tab mein", "") { close(); Tabs.open(ctx, im, ::askFromBrowser) }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { close() }) { Text("Band", color = Dim) } })
}

data class Pick(val label: String, val url: String, val kind: String, val size: Long, val sub: String = "")

@Composable
private fun MediaSheet(t: Tab) {
    val ctx = LocalContext.current
    var picks by remember(t.id) { mutableStateOf<List<Pick>?>(null) }
    var loading by remember(t.id) { mutableStateOf(true) }
    val mediaKey = t.media.size
    androidx.compose.runtime.LaunchedEffect(mediaKey, BrowserUi.showMedia.value) {
        if (!BrowserUi.showMedia.value) return@LaunchedEffect
        loading = true
        picks = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { resolve(t) }
        loading = false
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { } }

    AlertDialog(onDismissRequest = { BrowserUi.showMedia.value = false }, containerColor = CardC,
        title = { Text("⬇  Download", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 20.sp) },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(t.title.value.ifBlank { pretty(t.url.value) }, color = TextC, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 3)
                    if (com.raptor.app.proxy.Rx9.isOn) Text("🛡 RX9 ON", color = Green, fontSize = 12.sp)
                }
                if (YouTube.isYouTube(t.url.value)) item {
                    Quality("▶ YouTube — qualities", "720p / 1080p HD / audio", Cyan) { BrowserUi.showMedia.value = false; Ui.yt.value = t.url.value to t.headersFor(t.url.value) }
                }
                when {
                    loading -> item { Row(verticalAlignment = Alignment.CenterVertically) { androidx.compose.material3.CircularProgressIndicator(color = Cyan, modifier = Modifier.size(22.dp)); Text("  Video buffer kar ke qualities nikaal raha hun…", color = Dim, fontSize = 14.sp) } }
                    picks.isNullOrEmpty() && !YouTube.isYouTube(t.url.value) -> item {
                        Text("Abhi koi video nahi mili.", color = Amber, fontSize = 15.sp)
                        Text("Pehle page par video ▶ play karein (thoda chalne dein), phir ye button dobara dabayein.", color = Dim, fontSize = 13.sp)
                        SmallBtn("🔄 Dobara dhoondo", Cyan) { t.web.evaluateJavascript(com.raptor.app.browser.Sniffer.JS, null); t.web.postDelayed({ t.web.evaluateJavascript(com.raptor.app.browser.Sniffer.JS, null) }, 1500) }
                    }
                    else -> items(picks ?: emptyList()) { p ->
                        Quality(p.label, (if (p.size > 0) com.raptor.app.dl.Notify.human(p.size) else "size maloom nahi") + (if (p.sub.isNotBlank()) " · ${p.sub}" else ""),
                            if (p.kind == "audio") Violet else TextC) {
                            BrowserUi.showMedia.value = false
                            val base = t.title.value.ifBlank { "video_${System.currentTimeMillis()/1000}" }.let { com.raptor.app.data.Storage.safeName(it) }.take(70)
                            val ext = if (p.kind == "hls" || p.kind == "dash") "mp4" else p.url.substringBefore('?').substringAfterLast('.', "mp4").take(4)
                            Ui.ask.value = Ask(p.url, "$base ${p.label}.$ext".replace("  ", " "), t.headersFor(p.url), if (p.kind == "hls") "hls" else "http")
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { BrowserUi.showMedia.value = false }) { Text("Band", color = Dim, fontSize = 15.sp) } })
}

@Composable
private fun Quality(label: String, size: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Bg).border(1.dp, Line, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(label, color = color, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2); Text(size, color = Dim, fontSize = 13.sp) }
        Text("⬇", color = Cyan, fontSize = 20.sp)
    }
}

/** Turns the raw sniffed media into a clean quality list with sizes (HLS → variants). Runs off the UI thread. */
private fun resolve(t: Tab): List<Pick> {
    val out = mutableListOf<Pick>()
    val seen = HashSet<String>()
    for (m in t.media.toList()) {
        val h = t.headersFor(m.url)
        try {
            when (m.kind) {
                "hls" -> {
                    val vars = com.raptor.app.dl.Hls.variants(m.url, h)
                    if (vars.isEmpty()) { if (seen.add(m.url)) out += Pick("Stream", m.url, "hls", 0, "HLS") }
                    else {
                        val dur = try { com.raptor.app.dl.Hls.duration(m.url, h) } catch (_: Exception) { 0.0 }
                        for (v in vars) if (seen.add(v.url)) out += Pick(v.label, v.url, "hls", com.raptor.app.dl.Hls.estimateSize(v, dur), "HD")
                    }
                }
                "dash" -> if (seen.add(m.url)) out += Pick("Stream (DASH)", m.url, "dash", 0, "")
                "audio" -> if (seen.add(m.url)) out += Pick("Audio", m.url, "audio", headSize(m.url, h))
                else -> if (seen.add(m.url)) out += Pick(if (m.label.length > 2) m.label else "Video", m.url, "video", headSize(m.url, h))
            }
        } catch (_: Exception) { if (seen.add(m.url)) out += Pick(if (m.label.length > 2) m.label else "Video", m.url, m.kind, 0) }
    }
    // biggest first (the real video is usually the biggest), HLS qualities keep their order
    return out.sortedByDescending { it.size }
}

private fun headSize(url: String, headers: Map<String, String>): Long = try {
    com.raptor.app.data.Net.http.newCall(com.raptor.app.dl.Downloads.req(url, headers, "bytes=0-0")).execute().use { r ->
        r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: r.body?.contentLength() ?: 0L
    }
} catch (_: Exception) { 0L }

@Composable
private fun TabsSheet() {
    val ctx = LocalContext.current
    AlertDialog(onDismissRequest = { BrowserUi.showTabs.value = false }, containerColor = CardC,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tabs (${Tabs.tabs.size})", color = TextC, modifier = Modifier.weight(1f))
                SmallBtn("🕶", Violet) { Tabs.open(ctx, Tabs.HOME, ::askFromBrowser, incognito = true); BrowserUi.showTabs.value = false }
                SmallBtn("＋ Naya", Cyan) { Tabs.open(ctx, Tabs.HOME, ::askFromBrowser); BrowserUi.showTabs.value = false }
            }
        },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(Tabs.tabs.toList()) { i, tab ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (i == Tabs.current.intValue) Color(0xFF22304F) else Bg)
                        .clickable { Tabs.current.intValue = i; BrowserUi.showTabs.value = false }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text((if (tab.incognito) "🕶 " else "") + tab.title.value.ifBlank { "Tab" }, color = TextC, fontSize = 14.sp, maxLines = 1)
                            Text(pretty(tab.url.value), color = Dim, fontSize = 11.sp, maxLines = 1)
                        }
                        SmallBtn("✕", Red) { Tabs.close(i); if (Tabs.tabs.isEmpty()) Tabs.open(ctx, Tabs.HOME, ::askFromBrowser) }
                    }
                }
                item { if (Tabs.tabs.size > 1) SmallBtn("Sab tabs band", Red) { while (Tabs.tabs.isNotEmpty()) Tabs.close(0); Tabs.open(ctx, Tabs.HOME, ::askFromBrowser); BrowserUi.showTabs.value = false } }
            }
        }, confirmButton = { TextButton(onClick = { BrowserUi.showTabs.value = false }) { Text("Band", color = Dim) } })
}

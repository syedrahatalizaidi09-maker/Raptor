package com.raptor.app

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raptor.app.browser.Tabs
import com.raptor.app.dl.Downloads
import com.raptor.app.dl.Notify
import com.raptor.app.proxy.RaptorVpn
import com.raptor.app.ui.*

class MainActivity : ComponentActivity() {
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        handle(intent)
        val crash = Crash.last(this)
        setContent { RaptorTheme {
            var showCrash by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(crash) }
            Root(finishApp = { moveTaskToBack(true) })
            showCrash?.let { com.raptor.app.ui.CrashDialog(it) { Crash.clear(this@MainActivity); showCrash = null } }
        } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handle(intent) }

    private fun handle(i: Intent?) {
        i ?: return
        if (i.hasExtra("tab")) Ui.tab.value = i.getIntExtra("tab", 0)
        val shared = when (i.action) {
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> i.dataString
            else -> null
        }
        val link = shared?.let { Regex("(https?://\\S+|magnet:\\S+)").find(it)?.value }
        if (link != null) pending.value = if (i.getBooleanExtra("browse", false)) "browse:$link" else link
    }

    companion object { val pending = mutableStateOf<String?>(null) }
}

private val TABS = listOf("🌐" to "Browser", "⬇" to "Downloads", "★" to "Social", "▶" to "Player", "🧲" to "Torrent")

@Composable
fun Root(finishApp: () -> Unit) {
    val ctx = LocalContext.current
    var overlay by remember { mutableStateOf("") }   // "", history, speed, settings
    var proxy by remember { mutableStateOf(false) }
    val st by RaptorVpn.state.collectAsState()
    val speed by Downloads.totalSpeed.collectAsState()
    var lastBack by remember { mutableStateOf(0L) }

    fun openUrl(u: String) { Tabs.open(ctx, u, ::askFromBrowser); Ui.tab.value = 0; overlay = "" }

    // shared links (from other apps)
    val pend = MainActivity.pending.value
    LaunchedEffect(pend) {
        val p = pend ?: return@LaunchedEffect
        MainActivity.pending.value = null
        when {
            p.startsWith("browse:") -> openUrl(p.removePrefix("browse:"))
            p.startsWith("magnet:") -> { try { com.raptor.app.torrent.Torrents.addMagnet(p); Ui.tab.value = 4 } catch (e: Exception) { Ui.toast.value = e.message ?: "" } }
            com.raptor.app.social.YouTube.isYouTube(p) -> { Ui.tab.value = 2; Ui.yt.value = p to defaultHeaders() }
            else -> openUrl(p)
        }
    }

    // back key: overlays → web page back → browser tab → exit
    BackHandler {
        val t = Tabs.cur()
        when {
            Tabs.fullView.value != null -> Tabs.exitFull()
            Tabs.longPress.value != null -> Tabs.longPress.value = null
            proxy -> proxy = false
            BrowserUi.find.value -> { Tabs.cur()?.web?.clearMatches(); BrowserUi.find.value = false }
            BrowserUi.showMenu.value -> BrowserUi.showMenu.value = false
            BrowserUi.showMedia.value -> BrowserUi.showMedia.value = false
            BrowserUi.showTabs.value -> BrowserUi.showTabs.value = false
            overlay.isNotEmpty() -> overlay = ""
            Ui.tab.value == 0 && t != null && t.web.canGoBack() -> t.web.goBack()
            Ui.tab.value != 0 -> Ui.tab.value = 0
            System.currentTimeMillis() - lastBack < 2000 -> finishApp()
            else -> { lastBack = System.currentTimeMillis(); Toast.makeText(ctx, "Band karne ke liye dobara Back dabayein", Toast.LENGTH_SHORT).show() }
        }
    }

    val toast = Ui.toast.value
    LaunchedEffect(toast) { if (toast.isNotBlank()) { Toast.makeText(ctx, toast, Toast.LENGTH_SHORT).show(); Ui.toast.value = "" } }

    Column(Modifier.fillMaxSize().background(Bg).statusBarsPadding().navigationBarsPadding()) {
        // top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("RAPTOR", color = Cyan, fontWeight = FontWeight.Black, fontSize = 18.sp, letterSpacing = 2.sp)
            if (speed > 0) Text("  ⬇ ${Notify.human(speed)}/s", color = Green, fontSize = 11.sp)
            Box(Modifier.weight(1f))
            val fp by com.raptor.app.proxy.FreeProxy.state.collectAsState()
            val on = com.raptor.app.proxy.Rx9.isOn
            val busy = st.phase == RaptorVpn.Phase.FINDING || st.phase == RaptorVpn.Phase.CONNECTING || fp.phase == com.raptor.app.proxy.FreeProxy.Phase.FINDING
            val ccOn = if (fp.phase == com.raptor.app.proxy.FreeProxy.Phase.ON) fp.country else st.country
            Box(Modifier.clip(RoundedCornerShape(50)).border(1.dp, if (on) Green else if (busy) Amber else Line, RoundedCornerShape(50)).clickable { proxy = true }.padding(horizontal = 10.dp, vertical = 5.dp)) {
                Text("🛡 RX9 · " + if (on) "${ccOn.takeIf { it != "AUTO" } ?: "ON"} ON" else if (busy) "…" else "OFF", color = if (on) Green else if (busy) Amber else Dim, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            SmallBtn("⚡") { overlay = "speed" }
            SmallBtn("⚙") { overlay = "settings" }
        }
        Box(Modifier.weight(1f)) {
            when (overlay) {
                "history" -> HistoryScreen({ overlay = "" }) { openUrl(it) }
                "speed" -> SpeedScreen { overlay = "" }
                "settings" -> SettingsScreen { overlay = "" }
                else -> when (Ui.tab.value) {
                    0 -> BrowserScreen(onHistory = { overlay = "history" })
                    1 -> DownloadsScreen()
                    2 -> SocialScreen(openBrowser = { openUrl(it) })
                    3 -> LibraryScreen()
                    else -> TorrentScreen()
                }
            }
        }
        // bottom nav
        Row(Modifier.fillMaxWidth().background(CardC).padding(vertical = 6.dp)) {
            TABS.forEachIndexed { i, (ic, name) ->
                val sel = Ui.tab.value == i && overlay.isEmpty()
                Column(Modifier.weight(1f).clickable { Ui.tab.value = i; overlay = "" }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val badge = if (i == 1) Downloads.active().takeIf { it > 0 }?.let { " $it" } ?: "" else ""
                    Text(ic + badge, color = if (sel) Cyan else Dim, fontSize = 17.sp)
                    Text(name, color = if (sel) Cyan else Dim, fontSize = 10.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
    AskDialog(); HlsDialog(); YouTubeDialog()
    // full-screen web video (YouTube/FB player full-screen button)
    val fv = Tabs.fullView.value
    val act = ctx as? android.app.Activity
    LaunchedEffect(fv != null) {
        act?.requestedOrientation = if (fv != null) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        act?.window?.let { w -> val c = androidx.core.view.WindowCompat.getInsetsController(w, w.decorView)
            if (fv != null) { c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars()); c.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE } else c.show(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    }
    if (fv != null) androidx.compose.runtime.key(fv.first) { androidx.compose.ui.viewinterop.AndroidView(factory = { _ -> (fv.first.parent as? android.view.ViewGroup)?.removeView(fv.first); android.widget.FrameLayout(ctx).apply { setBackgroundColor(android.graphics.Color.BLACK); addView(fv.first) } },
        modifier = Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) }
    if (proxy) ProxySheet { proxy = false }
}

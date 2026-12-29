package com.raptor.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raptor.app.dl.Notify
import com.raptor.app.torrent.Torrents

@Composable
fun TorrentScreen() {
    val ctx = LocalContext.current
    val tick by Torrents.tick.collectAsState()
    var magnet by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) try { Torrents.addFile(ctx.contentResolver.openInputStream(u)!!.use { it.readBytes() }); Ui.toast.value = "Torrent add ho gaya" } catch (e: Exception) { Ui.toast.value = e.message ?: "error" }
    }
    // refresh every second while visible
    androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); Torrents.tick.value = Torrents.tick.value + 1 } }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card {
            OutlinedTextField(magnet, { magnet = it }, label = { Text("🧲 Magnet link paste karein") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
            RowSpaced {
                Btn("＋ Add", Violet, enabled = magnet.startsWith("magnet:")) { try { Torrents.addMagnet(magnet); magnet = ""; Ui.toast.value = "Torrent shuru" } catch (e: Exception) { Ui.toast.value = e.message ?: "error" } }
                Btn(".torrent file", Cyan) { pick.launch(arrayOf("application/x-bittorrent", "*/*")) }
            }
            Text("⚙ Max seeds mode: 600 connections · DHT · PEX · LSD · 12 extra trackers", color = Dim, fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(Torrents.autoMove, { Torrents.autoMove = it; Torrents.tick.value = Torrents.tick.value + 1 }, colors = CheckboxDefaults.colors(checkedColor = Cyan))
                Text("Mukammal hone par Download/Raptor/Torrents mein le jao", color = TextC, fontSize = 12.sp)
            }
        }
        Card(border = Amber) {
            Text("⚠ Sirf qanooni / ijazat wali files", color = Amber, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text("Copyright wali movies/software download karna jurm ho sakta hai — zimmedari user ki.", color = Dim, fontSize = 11.sp)
        }
        Torrents.list().forEach { i ->
            TorrentRow(i)
            val files = if (open == i.key) Torrents.files(i) else emptyList()
            SmallBtn(if (open == i.key) "Files chhupao" else "📂 Files chunein", Cyan) { open = if (open == i.key) null else i.key }
            files.forEachIndexed { k, (n, sz, want) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(want, { Torrents.setWanted(i, k, it) }, colors = CheckboxDefaults.colors(checkedColor = Violet))
                    Text(n, color = if (want) TextC else Dim, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1); Text(Notify.human(sz), color = Dim, fontSize = 11.sp)
                }
            }
        }
        Text(" $tick".takeLast(0))
    }
}

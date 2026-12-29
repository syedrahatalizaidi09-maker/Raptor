package com.raptor.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raptor.app.browser.Tabs
import com.raptor.app.social.WhatsApp
import com.raptor.app.social.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun SocialScreen(openBrowser: (String) -> Unit) {
    val ctx = LocalContext.current
    var link by remember { mutableStateOf("") }
    var statuses by remember { mutableStateOf(WhatsApp.list(ctx)) }
    val grant = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u -> if (u != null) { WhatsApp.keep(ctx, u); statuses = WhatsApp.list(ctx); Ui.toast.value = "Status folder mil gaya" } }

    fun go(u: String) {
        val l = u.trim(); if (!l.startsWith("http")) { Ui.toast.value = "Sahi link paste karein"; return }
        if (YouTube.isYouTube(l)) Ui.yt.value = l to defaultHeaders()
        else openBrowser(l)   // FB / Insta / others: open, play the video, tap ⬇ (login there for stories)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Card(border = Line) {
            OutlinedTextField(link, { link = it }, label = { Text("Link paste karein (YouTube, Insta, FB, koi bhi)") }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
            RowSpaced {
                Btn("➜ Video dhoondo") { go(link) }
                Btn("📋 Paste", Violet) {
                    val c = (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    link = c; if (c.startsWith("http")) go(c)
                }
            }
            Text("YouTube: quality list seedha aayegi. Insta/FB: link browser mein khulega — video play karein phir ⬇ dabayein.", color = Dim, fontSize = 11.sp)
        }
        Label("Aap ki apps")
        AppCard("f", "Facebook", "Video · Reels · Story (login ke baad)", Color(0xFF1877F2)) { openBrowser("https://m.facebook.com") }
        AppCard("◎", "Instagram", "Reels · Story · Post (login ke baad)", Pink) { openBrowser("https://www.instagram.com") }
        AppCard("▶", "YouTube", "Video · Shorts · sirf audio", Red) { openBrowser("https://m.youtube.com") }
        AppCard("✆", "WhatsApp status", "Jo status aap dekh chuke hain", Green) {
            if (WhatsApp.granted(ctx).isEmpty()) grant.launch(WhatsApp.initialUri(WhatsApp.FOLDERS[0].first)) else statuses = WhatsApp.list(ctx)
        }
        Label("WhatsApp status (${statuses.size})")
        if (WhatsApp.granted(ctx).isEmpty()) Card {
            Text("Status dekhne ke liye ek dafa WhatsApp ka '.Statuses' folder chunein (agle screen par 'Use this folder' dabayein).", color = Dim, fontSize = 12.sp)
            RowSpaced {
                Btn("WhatsApp folder", Green) { grant.launch(WhatsApp.initialUri(WhatsApp.FOLDERS[0].first)) }
                Btn("WA Business", Cyan) { grant.launch(WhatsApp.initialUri(WhatsApp.FOLDERS[1].first)) }
            }
        }
        statuses.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { s -> StatusTile(ctx, s, Modifier.weight(1f)) }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
        Text(" ", Modifier.padding(30.dp))
    }
}

@Composable
private fun AppCard(icon: String, title: String, sub: String, color: Color, onClick: () -> Unit) {
    Card(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(12.dp)).background(color), contentAlignment = Alignment.Center) { Text(icon, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
            Column(Modifier.padding(start = 12.dp).weight(1f)) { Text(title, color = TextC, fontWeight = FontWeight.Bold); Text(sub, color = Dim, fontSize = 11.sp) }
            Text("›", color = Dim, fontSize = 20.sp)
        }
    }
}

@Composable
private fun StatusTile(ctx: Context, s: WhatsApp.Status, modifier: Modifier) {
    var bmp by remember(s.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(s.uri) {
        bmp = withContext(Dispatchers.IO) {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 29) ctx.contentResolver.loadThumbnail(s.uri, android.util.Size(300, 300), null)
                else ctx.contentResolver.openInputStream(s.uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }) }
            } catch (_: Exception) { null }
        }
    }
    Box(modifier.aspectRatio(0.66f).clip(RoundedCornerShape(12.dp)).background(CardC)) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (s.video) Text("▶", color = Color.White, fontSize = 22.sp, modifier = Modifier.align(Alignment.Center))
        Box(Modifier.align(Alignment.BottomCenter).padding(6.dp).clip(RoundedCornerShape(50)).background(Color(0xCC000000))) {
            SmallBtn("⬇ Save", Color.White) { try { WhatsApp.save(ctx, s); Ui.toast.value = "Save ho gaya: Download/Raptor/Status" } catch (e: Exception) { Ui.toast.value = e.message ?: "error" } }
        }
    }
}

@Suppress("unused") private fun tabsCount() = Tabs.tabs.size

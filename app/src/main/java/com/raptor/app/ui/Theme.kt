package com.raptor.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF0E1220); val CardC = Color(0xFF181E31); val Line = Color(0xFF262E48)
val TextC = Color(0xFFF2F4FA); val Dim = Color(0xFF8D96B2)
val Cyan = Color(0xFF22D3EE); val Violet = Color(0xFFA78BFA); val Green = Color(0xFF34D399); val Red = Color(0xFFF87171); val Amber = Color(0xFFFBBF24); val Pink = Color(0xFFF472B6)

@Composable
fun RaptorTheme(content: @Composable () -> Unit) {
    // Make ALL text ~18% bigger app-wide (user asked for a bigger, easy-to-read font).
    val d = LocalDensity.current
    val bigger = Density(d.density, (d.fontScale * 1.18f).coerceAtMost(1.5f))
    MaterialTheme(darkColorScheme(primary = Cyan, secondary = Violet, background = Bg, surface = CardC, onSurface = TextC, onBackground = TextC)) {
        CompositionLocalProvider(LocalDensity provides bigger, content = content)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, border: Color? = null, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardC)
    if (border != null) m = m.border(1.dp, border, RoundedCornerShape(14.dp))
    if (onClick != null) m = m.clickable(onClick = onClick)
    Column(m.padding(12.dp), content = content)
}

@Composable
fun Chip(label: String, on: Boolean, color: Color = Cyan, onClick: () -> Unit) {
    Text(label, color = if (on) Color(0xFF062029) else TextC, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier.padding(3.dp).clip(RoundedCornerShape(50)).background(if (on) color else Color(0xFF2A324D)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp))
}

@Composable
fun Btn(label: String, color: Color = Cyan, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(50)).background(if (enabled) color else Color(0xFF2A324D)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (enabled) Color(0xFF062029) else Dim, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SmallBtn(label: String, color: Color = TextC, onClick: () -> Unit) {
    Text(label, color = color, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp))
}

@Composable
fun Bar(p: Float, color: Color) = LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), color = color, trackColor = Color(0xFF2A324D))

@Composable
fun Label(t: String) = Text(t.uppercase(), color = Dim, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))

@Composable
fun RowSpaced(content: @Composable () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }

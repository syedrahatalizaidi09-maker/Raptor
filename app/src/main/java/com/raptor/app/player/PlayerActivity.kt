package com.raptor.app.player

import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder

/** Raptor player: all formats (FFmpeg audio), speed, volume boost, subtitles, audio tracks, A-B loop, popup, background, lock. */
@OptIn(UnstableApi::class)
class PlayerActivity : ComponentActivity() {
    private lateinit var view: PlayerView
    private lateinit var tools: LinearLayout
    private lateinit var lockOverlay: FrameLayout
    private var boost: LoudnessEnhancer? = null
    private var boostLevel = 0
    private var background = false
    private val h = Handler(Looper.getMainLooper())

    private val pickSub = registerForActivityResult(ActivityResultContracts.OpenDocument()) { u: Uri? ->
        if (u != null) {
            val name = nameOf(u).lowercase()
            val mime = when { name.endsWith(".vtt") -> MimeTypes.TEXT_VTT; name.endsWith(".ass") || name.endsWith(".ssa") -> MimeTypes.TEXT_SSA; else -> MimeTypes.APPLICATION_SUBRIP }
            val p = PlayerHolder.player ?: return@registerForActivityResult
            val pos = p.currentPosition
            PlayerHolder.uri?.let { PlayerHolder.play(this, it, PlayerHolder.title, listOf(MediaItem.SubtitleConfiguration.Builder(u).setMimeType(mime).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build())) }
            p.seekTo(pos); toast("Subtitle lag gaya")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        view = PlayerView(this).apply { useController = true; setShowSubtitleButton(true); setShowNextButton(false); setShowPreviousButton(false) }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(12, 30, 12, 8); setBackgroundColor(0x99000000.toInt()) }
        val scroll = HorizontalScrollView(this).apply { addView(tools); isHorizontalScrollBarEnabled = false }
        root.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        lockOverlay = FrameLayout(this).apply {
            visibility = View.GONE; isClickable = true
            addView(TextView(this@PlayerActivity).apply { text = "🔓 Unlock"; setTextColor(Color.WHITE); textSize = 16f; setPadding(30, 20, 30, 20); setBackgroundColor(0xAA222244.toInt())
                setOnClickListener { lockOverlay.visibility = View.GONE; view.useController = true; scroll.visibility = View.VISIBLE } },
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.TOP).apply { topMargin = 80; marginEnd = 30 })
        }
        root.addView(lockOverlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v -> scroll.visibility = if (lockOverlay.visibility == View.VISIBLE) View.GONE else v })

        tool("⏪ ✕") { finish() }
        tool("⚡ Speed") { speed() }
        tool("🔊 Boost") { boost() }
        tool("💬 Subtitle") { pickSub.launch(arrayOf("*/*")) }
        tool("🎧 Audio") { tracks(C.TRACK_TYPE_AUDIO, "Audio track") }
        tool("🔤 Sub track") { tracks(C.TRACK_TYPE_TEXT, "Subtitle track") }
        tool("🔁 A-B") { ab() }
        tool("🪟 Popup") { pip() }
        tool("🎵 Background") { background = !background; toast(if (background) "Background play ON — app band karne par bhi awaaz chalegi" else "Background play OFF") }
        tool("🔄 Rotate") { requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE }
        tool("📐 Fit") { view.resizeMode = (view.resizeMode + 1) % 5; toast(listOf("Fit", "Width", "Height", "Fill", "Zoom")[view.resizeMode]) }
        tool("🎶 Mix") {
            val m = !PlayerHolder.mixWithOthers(this); PlayerHolder.prefs(this).edit().putBoolean("mix", m).apply()
            PlayerHolder.player?.let { PlayerHolder.applyAudio(this, it) }
            toast(if (m) "Doosri apps (YouTube/Chrome) ki awaaz ke saath chalega" else "Normal: doosri app ki awaaz rok dega")
        }
        tool("🔒 Lock") { lockOverlay.visibility = View.VISIBLE; view.hideController(); view.useController = false; scroll.visibility = View.GONE }

        handleIntent(intent)
        h.post(object : Runnable { override fun run() { abCheck(); h.postDelayed(this, 200) } })
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }

    private fun handleIntent(i: Intent?) {
        val u = i?.data ?: PlayerHolder.uri ?: run { finish(); return }
        val p = PlayerHolder.get(this)
        if (i?.data != null && i.data != PlayerHolder.uri) PlayerHolder.play(this, u, i.getStringExtra("title") ?: nameOf(u))
        view.player = p
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: androidx.media3.common.PlaybackException) { toast("Ye file nahi chal saki: ${error.errorCodeName}") }
        })
    }

    private fun tool(label: String, act: () -> Unit) {
        tools.addView(TextView(this).apply {
            text = label; setTextColor(Color.WHITE); textSize = 13f; setPadding(22, 14, 22, 14)
            setBackgroundColor(0x33FFFFFF); setOnClickListener { act() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = 10 })
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun nameOf(u: Uri): String = try { contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } } catch (_: Exception) { null } ?: (u.lastPathSegment ?: "video")

    private fun speed() {
        val opts = arrayOf("0.5x", "0.75x", "1x", "1.25x", "1.5x", "1.75x", "2x", "3x")
        AlertDialog.Builder(this).setTitle("Speed").setItems(opts) { _, w -> PlayerHolder.player?.setPlaybackSpeed(opts[w].dropLast(1).toFloat()) }.show()
    }

    private fun boost() {
        val p = PlayerHolder.player ?: return
        boostLevel = (boostLevel + 1) % 4
        try {
            if (boost == null) boost = LoudnessEnhancer(p.audioSessionId)
            boost!!.setTargetGain(boostLevel * 600); boost!!.enabled = boostLevel > 0
            toast(if (boostLevel == 0) "Volume boost OFF" else "Volume boost +${boostLevel * 6} dB")
        } catch (e: Exception) { toast("Boost is phone par nahi chala") }
    }

    private fun tracks(type: Int, title: String) {
        val p = PlayerHolder.player ?: return
        if (p.currentTracks.groups.none { it.type == type }) { toast("Koi aur track nahi"); return }
        TrackSelectionDialogBuilder(this, title, p, type).build().show()
    }

    private fun ab() {
        val p = PlayerHolder.player ?: return
        when {
            PlayerHolder.abA < 0 -> { PlayerHolder.abA = p.currentPosition; toast("A set — ab B dabayein") }
            PlayerHolder.abB < 0 -> { PlayerHolder.abB = p.currentPosition; if (PlayerHolder.abB <= PlayerHolder.abA) { PlayerHolder.abA = -1; PlayerHolder.abB = -1; toast("B, A ke baad hona chahiye") } else toast("A-B loop ON") }
            else -> { PlayerHolder.abA = -1; PlayerHolder.abB = -1; toast("A-B loop OFF") }
        }
    }

    private fun abCheck() {
        val p = PlayerHolder.player ?: return
        if (PlayerHolder.abA >= 0 && PlayerHolder.abB > 0 && p.currentPosition >= PlayerHolder.abB) p.seekTo(PlayerHolder.abA)
    }

    private fun pip() {
        if (Build.VERSION.SDK_INT >= 26) try { enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()) } catch (_: Exception) { toast("Popup is phone par band hai") }
    }

    override fun onUserLeaveHint() { super.onUserLeaveHint(); if (!background && PlayerHolder.player?.isPlaying == true) pip() }

    override fun onStop() {
        super.onStop()
        PlayerHolder.savePos(this)
        if (Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode) return
        if (background && PlayerHolder.player?.isPlaying == true) {
            try { startForegroundService(Intent(this, BgPlayService::class.java)) } catch (_: Exception) { }
        } else PlayerHolder.player?.pause()
    }

    override fun onStart() { super.onStart(); try { if (BgPlay.running) startService(Intent(this, BgPlayService::class.java).setAction("detach")) } catch (_: Exception) { } }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        try { boost?.release() } catch (_: Exception) { }
        if (!background) { view.player = null; if (isFinishing) PlayerHolder.release(this) }
        super.onDestroy()
    }
}

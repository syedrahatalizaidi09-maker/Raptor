package com.raptor.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer

/** One shared player, so playback can continue in the background / popup. */
object PlayerHolder {
    var player: ExoPlayer? = null; private set
    var title = ""
    var uri: Uri? = null
    var abA = -1L; var abB = -1L

    fun prefs(ctx: Context) = ctx.getSharedPreferences("raptor_player", Context.MODE_PRIVATE)
    /** Like the user's Video Player app: keep playing alongside Chrome/YouTube audio (no audio focus). */
    fun mixWithOthers(ctx: Context) = prefs(ctx).getBoolean("mix", false)

    @OptIn(UnstableApi::class)
    fun get(ctx: Context): ExoPlayer {
        player?.let { return it }
        val rf = DefaultRenderersFactory(ctx.applicationContext)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)   // FFmpeg audio (AC3/DTS/…) when the phone can't
            .setEnableDecoderFallback(true)
        val p = ExoPlayer.Builder(ctx.applicationContext, rf).setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build()
        applyAudio(ctx, p)
        player = p
        return p
    }

    fun applyAudio(ctx: Context, p: ExoPlayer) {
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), !mixWithOthers(ctx))
    }

    fun play(ctx: Context, u: Uri, name: String, subtitles: List<MediaItem.SubtitleConfiguration> = emptyList()) {
        val p = get(ctx)
        uri = u; title = name; abA = -1; abB = -1
        val pos = prefs(ctx).getLong("pos:$u", 0)
        p.setMediaItem(MediaItem.Builder().setUri(u).setSubtitleConfigurations(subtitles).build(), if (pos > 5000) pos - 2000 else 0)
        p.prepare(); p.playWhenReady = true
    }

    fun savePos(ctx: Context) { val p = player ?: return; uri?.let { prefs(ctx).edit().putLong("pos:$it", p.currentPosition).apply() } }

    fun release(ctx: Context) { savePos(ctx); player?.release(); player = null }
}

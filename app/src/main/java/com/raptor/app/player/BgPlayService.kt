package com.raptor.app.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.raptor.app.R

object BgPlay { @Volatile var running = false }

/** Keeps the video's sound playing with the screen off / app closed (media notification with controls). */
class BgPlayService : Service() {
    private var session: MediaSession? = null
    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(UnstableApi::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "detach" && PlayerHolder.player == null) { stopSelf(); return START_NOT_STICKY }
        val p = PlayerHolder.player ?: run { stopSelf(); return START_NOT_STICKY }
        if (intent?.action == "stop") { p.pause(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        if (intent?.action == "detach") { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return START_NOT_STICKY }
        BgPlay.running = true
        if (session == null) session = MediaSession.Builder(this, p).setId("raptor").build()
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("raptor_play", "Background play", NotificationManager.IMPORTANCE_LOW))
        val n = NotificationCompat.Builder(this, "raptor_play").setSmallIcon(R.drawable.ic_stat).setContentTitle(PlayerHolder.title).setContentText("Raptor · background play")
            .setStyle(MediaStyleNotificationHelper.MediaStyle(session!!)).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(11, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(11, n)
        return START_STICKY
    }

    override fun onDestroy() { BgPlay.running = false; session?.release(); session = null; super.onDestroy() }
}

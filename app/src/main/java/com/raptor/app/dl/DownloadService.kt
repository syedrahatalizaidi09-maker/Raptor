package com.raptor.app.dl

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.raptor.app.MainActivity
import com.raptor.app.R
import com.raptor.app.torrent.Torrents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Keeps downloads and torrents running in the background (screen off, app closed). */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var wake: PowerManager.WakeLock? = null
    private var wifi: android.net.wifi.WifiManager.WifiLock? = null

    companion object {
        private const val CH = "raptor_dl"; private const val ID = 7
        @Volatile var running = false
        fun update(ctx: Context) {
            val need = Downloads.active() > 0 || Torrents.activeCount() > 0
            if (need && !running) {
                val i = Intent(ctx, DownloadService::class.java)
                try { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) } catch (_: Exception) { }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CH, "Downloads chal rahe hain", NotificationManager.IMPORTANCE_LOW))
        val n = note("Raptor download kar raha hai…")
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, n)
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Raptor:dl").apply { setReferenceCounted(false); acquire() }
        @Suppress("DEPRECATION")
        wifi = (applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager).createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Raptor:wifi").apply { setReferenceCounted(false); acquire() }
        scope.launch {
            var idle = 0
            while (isActive) {
                val n1 = Downloads.active(); val t = Torrents.activeCount()
                if (n1 + t == 0) { if (++idle > 5) break } else idle = 0
                val sp = Downloads.totalSpeed.value + Torrents.totalSpeed()
                getSystemService(NotificationManager::class.java).notify(ID, note("⬇ $n1 downloads${if (t > 0) " · $t torrents" else ""} · ${Notify.human(sp)}/s"))
                delay(1000)
            }
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        running = false; scope.cancel()
        try { wake?.release() } catch (_: Exception) { }; try { wifi?.release() } catch (_: Exception) { }
        super.onDestroy()
    }

    private fun note(text: String) = NotificationCompat.Builder(this, CH).setSmallIcon(R.drawable.ic_stat).setContentTitle("Raptor").setContentText(text)
        .setOngoing(true).setOnlyAlertOnce(true)
        .setContentIntent(PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java).putExtra("tab", 1).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .build()
}

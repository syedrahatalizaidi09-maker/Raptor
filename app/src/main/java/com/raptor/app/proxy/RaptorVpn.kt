package com.raptor.app.proxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.raptor.app.MainActivity
import com.raptor.app.R
import com.raptor.app.proxy.sstp.SstpClient
import com.raptor.app.proxy.sstp.SstpConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicInteger

/**
 * RX9 built into Raptor: an encrypted SSTP tunnel (VPN Gate servers) that carries ONLY Raptor's own
 * traffic (browser, downloads, torrents, speed test). Other apps on the phone are not affected.
 */
class RaptorVpn : VpnService() {
    enum class Phase { OFF, FINDING, CONNECTING, ON, ERROR }
    data class State(val phase: Phase = Phase.OFF, val country: String = Countries.AUTO, val message: String = "",
                     val server: String = "", val ping: Long = 0, val bytes: Long = 0, val since: Long = 0)

    companion object {
        val state = MutableStateFlow(State())
        const val ACTION_CONNECT = "raptor.proxy.CONNECT"
        const val ACTION_DISCONNECT = "raptor.proxy.DISCONNECT"
        const val ACTION_NEXT = "raptor.proxy.NEXT"
        private const val CH = "raptor_proxy"
        private const val ID = 9
        private const val MTU = 1400

        fun prefs(ctx: Context) = ctx.getSharedPreferences("raptor_proxy", Context.MODE_PRIVATE)
        fun country(ctx: Context): String = prefs(ctx).getString("country", Countries.AUTO) ?: Countries.AUTO
        fun setCountry(ctx: Context, cc: String) = prefs(ctx).edit().putString("country", cc).apply()

        fun send(ctx: Context, action: String) {
            val i = Intent(ctx, RaptorVpn::class.java).setAction(action)
            if (action == ACTION_CONNECT && Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
        val isOn get() = state.value.phase == Phase.ON
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val gen = AtomicInteger(0)
    private var job: Job? = null
    private var stats: Job? = null
    @Volatile private var tun: ParcelFileDescriptor? = null
    @Volatile private var client: SstpClient? = null
    private var list: List<VgCandidate> = emptyList()
    private var index = 0

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> { stop(null); return START_NOT_STICKY }
            ACTION_NEXT -> { next(); return START_STICKY }
            else -> { foreground("RX9 proxy shuru ho raha hai…"); connect() }
        }
        return START_STICKY
    }

    override fun onRevoke() { stop("Proxy band kar diya gaya") }
    override fun onDestroy() { teardown(); super.onDestroy() }

    private fun connect() {
        teardown()
        val g = gen.incrementAndGet()
        val cc = country(this)
        job = scope.launch {
            state.value = State(Phase.FINDING, cc, "Servers dhoond rahi hun…")
            val found = VpnGate.findWorking(cc, cacheDir) { t, total, ok ->
                state.value = state.value.copy(message = if (total == 0) "Server list aa rahi hai…" else "Servers check: $t/$total · $ok online")
            }
            if (!isActive || g != gen.get()) return@launch
            if (found.isEmpty()) { stop(if (VpnGate.load(cacheDir).isEmpty()) "Server list nahi aayi — internet check karein" else "${Countries.nameOf(cc)} mein abhi koi server nahi mila — Auto ya doosra mulk chunein"); return@launch }
            list = found
            if (!startFrom(0, g) && g == gen.get()) stop("Servers ne connection nahi diya — doosra mulk try karein")
        }
    }

    private fun startFrom(from: Int, g: Int): Boolean {
        for (i in from until list.size) {
            if (g != gen.get()) return false
            val c = list[i]
            state.value = state.value.copy(phase = Phase.CONNECTING, message = "Server ${i + 1}/${list.size} se jur rahi hun…")
            val cl = SstpClient(c.server.ip, c.port, protect = { s -> protect(s) })
            try {
                cl.open(8_000)
                val cfg = cl.negotiate(25_000)
                val ok = synchronized(lock) { g == gen.get() && tunnel(cfg, cl) }
                if (!ok) { cl.close(); return false }
                index = i
                state.value = State(Phase.ON, c.server.cc, "Connected", "${Countries.flagOf(c.server.cc)} ${Countries.nameOf(c.server.cc)}", c.latencyMs, 0, System.currentTimeMillis())
                foreground("RX9 ON · ${Countries.flagOf(c.server.cc)} ${Countries.nameOf(c.server.cc)} (sirf Raptor)")
                startStats()
                return true
            } catch (e: Exception) { cl.close() }
        }
        return false
    }

    private fun tunnel(cfg: SstpConfig, cl: SstpClient): Boolean {
        val b = Builder().setSession("Raptor · RX9").setMtu(MTU)
            .addAddress(InetAddress.getByAddress(cfg.ip), 32).addRoute("0.0.0.0", 0)
        for (d in cfg.dns.ifEmpty { listOf(byteArrayOf(8, 8, 8, 8), byteArrayOf(1, 1, 1, 1)) }) b.addDnsServer(InetAddress.getByAddress(d))
        try { b.addAddress("fd00:7::1", 128); b.addRoute("::", 0) } catch (_: Exception) { }
        b.setBlocking(true)
        try { b.addAllowedApplication(packageName) } catch (_: Exception) { return false }   // ONLY Raptor
        b.setConfigureIntent(open())
        val fd = try { b.establish() } catch (e: Exception) { null } ?: return false
        tun = fd; client = cl
        cl.startPump(FileInputStream(fd.fileDescriptor), FileOutputStream(fd.fileDescriptor)) { _ -> lost(cl) }
        return true
    }

    private fun lost(cl: SstpClient) {
        if (client !== cl) return
        val g = gen.get()
        scope.launch {
            state.value = state.value.copy(phase = Phase.CONNECTING, message = "Connection toota — doosra server…")
            synchronized(lock) { if (client === cl) { client = null; closeTun() } else return@launch }
            if (!startFrom(index + 1, g) && !startFrom(0, g) && g == gen.get()) stop("Saare servers ruk gaye — dobara connect karein")
        }
    }

    private fun next() {
        if (list.isEmpty()) { connect(); return }
        val g = gen.get()
        scope.launch {
            synchronized(lock) { val o = client; client = null; o?.close(); closeTun() }
            val from = if (index + 1 < list.size) index + 1 else 0
            if (!startFrom(from, g) && !startFrom(0, g) && g == gen.get()) stop("Koi server nahi mila")
        }
    }

    private fun startStats() {
        stats?.cancel()
        stats = scope.launch { while (isActive) { client?.let { c -> state.value = state.value.copy(bytes = c.rxBytes.get() + c.txBytes.get()) }; delay(1000) } }
    }

    private fun closeTun() { try { tun?.close() } catch (_: Exception) { }; tun = null }

    private fun teardown() {
        gen.incrementAndGet(); job?.cancel(); stats?.cancel()
        synchronized(lock) { val c = client; client = null; c?.close(); closeTun() }
    }

    private fun stop(error: String?) {
        teardown()
        state.value = if (error != null) State(Phase.ERROR, country(this), error) else State()
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf()
    }

    private fun open() = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
    private fun act(a: String, c: Int) = PendingIntent.getService(this, c, Intent(this, RaptorVpn::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun foreground(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "RX9 proxy", NotificationManager.IMPORTANCE_LOW))
        val n: Notification = NotificationCompat.Builder(this, CH).setSmallIcon(R.drawable.ic_stat).setContentTitle("Raptor").setContentText(text)
            .setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open())
            .addAction(0, "Band karo", act(ACTION_DISCONNECT, 1)).addAction(0, "Agla server", act(ACTION_NEXT, 2)).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(ID, n)
    }
}

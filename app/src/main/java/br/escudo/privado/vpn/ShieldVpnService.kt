package br.escudo.privado.vpn

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.ParcelFileDescriptor
import android.os.Process
import android.service.quicksettings.TileService
import android.system.OsConstants
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs
import br.escudo.privado.tiles.FilterTileService
import br.escudo.privado.tiles.PanicTileService
import br.escudo.privado.widget.EscudoWidget
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * VPN local (nada sai do aparelho por ela) com três modos:
 *  - FILTER: só DNS passa pelo app. Domínios de telemetria e apps no firewall recebem "não existe";
 *    o resto é resolvido por DNS-over-HTTPS (criptografado).
 *  - BLOCK_APPS: firewall estrito — todo o tráfego dos apps escolhidos é descartado.
 *  - BLOCK_ALL: todo o tráfego é descartado (kill switch / botão de pânico).
 *
 * O Android só permite UMA VPN ativa por vez.
 */
class ShieldVpnService : VpnService() {

    enum class Mode { OFF, FILTER, BLOCK_APPS, BLOCK_ALL }

    companion object {
        const val ACTION_FILTER = "br.escudo.privado.FILTER"
        const val ACTION_BLOCK = "br.escudo.privado.BLOCK"
        const val ACTION_BLOCK_APPS = "br.escudo.privado.BLOCK_APPS"
        const val ACTION_TOGGLE_PANIC = "br.escudo.privado.TOGGLE_PANIC"
        const val ACTION_STOP = "br.escudo.privado.STOP"

        private const val TUN_ADDR = "10.111.222.2"
        private const val VIRTUAL_DNS = "10.111.222.1"
        private val UDP_UPSTREAMS = listOf("9.9.9.9", "149.112.112.112", "1.1.1.1")

        @Volatile
        var mode: Mode = Mode.OFF
            private set

        val blocked = AtomicLong()
        val allowed = AtomicLong()
        val firewalled = AtomicLong()
        val dropped = AtomicLong()
        /** "tempo|app|domínio" */
        val recentBlocked = ConcurrentLinkedDeque<String>()

        @Volatile private var reloadRequested = false
        fun reloadLists() { reloadRequested = true }

        fun start(ctx: Context, m: Mode) {
            val action = when (m) {
                Mode.BLOCK_ALL -> ACTION_BLOCK
                Mode.BLOCK_APPS -> ACTION_BLOCK_APPS
                else -> ACTION_FILTER
            }
            ContextCompat.startForegroundService(ctx, Intent(ctx, ShieldVpnService::class.java).setAction(action))
        }

        fun stop(ctx: Context) {
            Prefs(ctx).shieldMode = Mode.OFF.name
            try {
                ctx.startService(Intent(ctx, ShieldVpnService::class.java).setAction(ACTION_STOP))
            } catch (_: Exception) {
            }
        }

        fun refreshUi(ctx: Context) {
            EscudoWidget.refresh(ctx)
            try {
                TileService.requestListeningState(ctx, ComponentName(ctx, PanicTileService::class.java))
                TileService.requestListeningState(ctx, ComponentName(ctx, FilterTileService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    @Volatile private var running = false
    private var tun: ParcelFileDescriptor? = null
    private var worker: Thread? = null
    private var pool: ExecutorService? = null
    private val uidCache = ConcurrentHashMap<Int, String>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopAll("Escudo de rede desligado"); return START_NOT_STICKY }
            ACTION_BLOCK -> launch(Mode.BLOCK_ALL)
            ACTION_BLOCK_APPS -> launch(Mode.BLOCK_APPS)
            ACTION_TOGGLE_PANIC -> {
                if (mode == Mode.BLOCK_ALL) {
                    foreground("Liberando...")
                    if (Prefs(this).appLock) {
                        // Com bloqueio do app ativo, liberar exige abrir o app e se autenticar.
                        Notifs.alert(this, 2003, "Bloqueio mantido", "Abra o Escudo Privado e confirme sua identidade para liberar a internet.")
                        return START_STICKY
                    }
                    stopAll("Bloqueio total desligado pelo widget")
                    return START_NOT_STICKY
                } else {
                    launch(Mode.BLOCK_ALL)
                    if (Prefs(this).panicLocksScreen) br.escudo.privado.security.AdminReceiver.lockNow(this)
                }
            }
            else -> launch(Mode.FILTER) // inclui reinício pelo sistema / VPN sempre ativa
        }
        return START_STICKY
    }

    private fun foreground(text: String) {
        ServiceCompat.startForeground(
            this, Notifs.ID_VPN, Notifs.ongoing(this, "Escudo de rede", text),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
    }

    private fun stopAll(msg: String) {
        shutdown()
        Prefs(this).shieldMode = Mode.OFF.name
        EventLog.add(this, EventLog.NET, msg)
        TelemetryStats.save(this)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
        refreshUi(this)
    }

    private fun launch(m: Mode) {
        foreground(when (m) {
            Mode.FILTER -> "Filtro de telemetria e DNS criptografado ativos"
            Mode.BLOCK_APPS -> "Firewall: apps selecionados sem internet"
            else -> "TODA a internet está bloqueada"
        })
        shutdown()

        val prefs = Prefs(this)
        // Torna o Escudo o dono da VPN só agora, num início deliberado (usuário, kill switch ou boot).
        // Se a autorização foi retirada pelo usuário, prepare() devolve um Intent e não dá para seguir.
        if (prepare(this) != null) {
            prefs.vpnConsented = false
            EventLog.add(this, EventLog.NET, "Escudo de rede não iniciado: autorização de VPN retirada — autorize de novo no app")
            Notifs.alert(this, 2004, "Autorize a VPN local", "Abra o Escudo Privado > Rede e toque em \"Autorizar VPN local\".")
            mode = Mode.OFF
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            refreshUi(this)
            return
        }
        prefs.vpnConsented = true
        val b = Builder().setSession("Escudo Privado").setBlocking(true)
        b.addAddress(TUN_ADDR, 32)
        when (m) {
            Mode.FILTER -> {
                b.setMtu(4500)
                b.addDnsServer(VIRTUAL_DNS)
                b.addRoute(VIRTUAL_DNS, 32)
                try { b.addDisallowedApplication(packageName) } catch (_: Exception) {}
            }
            Mode.BLOCK_APPS -> {
                val apps = prefs.firewallApps
                var added = 0
                apps.forEach { try { b.addAllowedApplication(it); added++ } catch (_: Exception) {} }
                if (added == 0) {
                    EventLog.add(this, EventLog.NET, "Firewall estrito: nenhum app selecionado")
                    stopAll("Firewall não iniciado")
                    return
                }
                b.setMtu(1500)
                b.addRoute("0.0.0.0", 0)
                b.addAddress("fd00:e5c0::2", 128)
                b.addRoute("::", 0)
            }
            else -> {
                b.setMtu(1500)
                b.addRoute("0.0.0.0", 0)
                b.addAddress("fd00:e5c0::2", 128)
                b.addRoute("::", 0)
            }
        }
        b.setConfigureIntent(Notifs.openApp(this))

        val pfd = try { b.establish() } catch (_: Exception) { null }
        if (pfd == null) {
            EventLog.add(this, EventLog.NET, "Não foi possível ativar o escudo (permissão de VPN negada ou VPN sempre-ativa de outro app)")
            mode = Mode.OFF
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            refreshUi(this)
            return
        }
        tun = pfd
        mode = m
        prefs.shieldMode = m.name
        running = true
        worker = Thread({ if (m == Mode.FILTER) filterLoop(pfd) else blockLoop(pfd) }, "escudo-vpn").also { it.start() }
        EventLog.add(this, EventLog.NET, when (m) {
            Mode.FILTER -> "Filtro de telemetria ativado (DNS ${if (prefs.useDoh) "criptografado" else "comum"})"
            Mode.BLOCK_APPS -> "Firewall estrito ativado para ${prefs.firewallApps.size} apps"
            else -> "Bloqueio total de internet ativado"
        })
        refreshUi(this)
    }

    private fun blockLoop(pfd: ParcelFileDescriptor) {
        val input = FileInputStream(pfd.fileDescriptor)
        val buf = ByteArray(32767)
        try {
            while (running) if (input.read(buf) > 0) dropped.incrementAndGet()
        } catch (_: Exception) {
        }
    }

    private fun filterLoop(pfd: ParcelFileDescriptor) {
        val input = FileInputStream(pfd.fileDescriptor)
        val output = FileOutputStream(pfd.fileDescriptor)
        val prefs = Prefs(this)
        var list = Blocklist.load(this)
        var firewall = prefs.firewallApps
        var doh = prefs.useDoh
        val exec = Executors.newFixedThreadPool(12).also { pool = it }
        val buf = ByteArray(32767)
        try {
            while (running) {
                val n = input.read(buf)
                if (n <= 0) continue
                if (reloadRequested) {
                    reloadRequested = false
                    list = Blocklist.load(this); firewall = prefs.firewallApps; doh = prefs.useDoh
                }
                val q = Dns.parseQuery(buf, n) ?: continue
                val l = list; val fw = firewall; val useDoh = doh
                exec.execute { handle(q, output, l, fw, useDoh) }
            }
        } catch (_: Exception) {
        } finally {
            exec.shutdownNow()
        }
    }

    private fun handle(q: Dns.Query, out: FileOutputStream, list: Set<String>, fw: Set<String>, useDoh: Boolean) {
        val app = ownerApp(q)
        val isFw = app != null && app in fw
        if (isFw || Blocklist.isBlocked(q.domain, list)) {
            if (isFw) firewalled.incrementAndGet() else blocked.incrementAndGet()
            val who = app ?: "sistema/desconhecido"
            recentBlocked.addFirst("${System.currentTimeMillis()}|$who|${q.domain}${if (isFw) " (firewall)" else ""}")
            while (recentBlocked.size > 300) recentBlocked.pollLast()
            if (!isFw) TelemetryStats.record(this, who, q.domain)
            write(out, Dns.wrapResponse(q, Dns.nxdomain(q.payload)))
            return
        }
        allowed.incrementAndGet()
        val resp = (if (useDoh) Doh.query(q.payload) else null) ?: udpQuery(q.payload)
        if (resp != null) write(out, Dns.wrapResponse(q, resp))
    }

    private fun write(out: FileOutputStream, packet: ByteArray) {
        try { synchronized(out) { out.write(packet) } } catch (_: Exception) {}
    }

    /** Descobre qual app fez a consulta DNS (Android 10+, só disponível para o app de VPN ativo). */
    private fun ownerApp(q: Dns.Query): String? = try {
        val cm = getSystemService(ConnectivityManager::class.java)
        val uid = cm.getConnectionOwnerUid(
            OsConstants.IPPROTO_UDP,
            InetSocketAddress(InetAddress.getByAddress(q.srcIp), q.srcPort),
            InetSocketAddress(InetAddress.getByAddress(q.dstIp), 53)
        )
        if (uid == Process.INVALID_UID || uid < 0) null
        else uidCache.getOrPut(uid) { packageManager.getPackagesForUid(uid)?.firstOrNull() ?: "uid:$uid" }
    } catch (_: Exception) {
        null
    }

    private fun udpQuery(payload: ByteArray): ByteArray? {
        for (server in UDP_UPSTREAMS) {
            try {
                DatagramSocket().use { s ->
                    protect(s)
                    s.soTimeout = 4000
                    s.send(DatagramPacket(payload, payload.size, InetAddress.getByName(server), 53))
                    val rb = ByteArray(4096)
                    val rp = DatagramPacket(rb, rb.size)
                    s.receive(rp)
                    return rb.copyOf(rp.length)
                }
            } catch (_: Exception) {
                if (!running) return null
            }
        }
        return null
    }

    private fun shutdown() {
        running = false
        mode = Mode.OFF
        pool?.shutdownNow(); pool = null
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        worker?.interrupt(); worker = null
    }

    override fun onRevoke() {
        // Outro app de VPN assumiu (ex.: sua VPN comercial reconectou) ou o usuário desligou.
        stopAll("Escudo de rede substituído/desligado pelo sistema")
    }

    override fun onDestroy() {
        shutdown()
        refreshUi(this)
        super.onDestroy()
    }
}

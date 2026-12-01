package br.escudo.privado.golpe

import android.Manifest
import android.annotation.SuppressLint
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.PowerManager
import androidx.core.content.ContextCompat
import br.escudo.privado.data.EventLog
import br.escudo.privado.security.AdminReceiver
import br.escudo.privado.wellbeing.UsageHelper

/**
 * Motor das proteções antigolpe que rodam em segundo plano. Criado pelo serviço de proteção
 * contínua do app hospedeiro, que chama [start]/[stop] e repassa instalações em [onPackageAdded].
 *
 *  1. Banco Seguro: ao abrir app de banco, confere acessibilidade, sobreposição, espelhamento e acesso remoto.
 *  2. Central falsa: durante uma LIGAÇÃO, alerta ao abrir banco, instalador ou app de acesso remoto,
 *     ao instalar um app ou ao começar a espelhar a tela.
 *  3/11. Vigia do sistema (acessibilidade, administradores, perfis, certificados).
 *  7. Bloqueio automático ao desconectar um dispositivo Bluetooth de confiança.
 *  8. Rastreadores Bluetooth (varredura periódica).
 *  9. Alerta de rede 2G.
 */
class GolpeMonitor(private val ctx: Context, private val h: Handler) {

    private val gs = GolpeSettings(ctx)
    private var lastFg: String? = null
    private var lastEventTime = System.currentTimeMillis() - 10_000
    private var lastAlertKey = ""
    private var lastAlertAt = 0L
    private var wasShared = false
    private var ticks = 0L
    private var running = false
    private val cell = CellWatch(ctx)

    fun start() {
        if (running) return
        running = true
        h.post(fast)
        h.postDelayed(slow, 20_000)
        cell.start(h)
        registerBt()
        try { SystemWatch.check(ctx) } catch (_: Exception) {}
    }

    fun stop() {
        running = false
        h.removeCallbacks(fast); h.removeCallbacks(slow)
        cell.stop()
        try { ctx.unregisterReceiver(btReceiver) } catch (_: Exception) {}
    }

    // ---------- 1 e 2: app em primeiro plano (a cada 2 s com a tela ligada) ----------
    private val fast = object : Runnable {
        override fun run() {
            if (!running) return
            val screenOn = ctx.getSystemService(PowerManager::class.java).isInteractive
            if (screenOn) try { checkForeground() } catch (_: Exception) {}
            h.postDelayed(this, if (screenOn) 2000L else 10_000L)
        }
    }

    private fun foregroundChange(): String? {
        if (!UsageHelper.hasAccess(ctx)) return null
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val ev = usm.queryEvents(lastEventTime - 1000, now)
        val e = UsageEvents.Event()
        var newest: String? = null
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED && e.timeStamp >= lastEventTime - 1000) newest = e.packageName
        }
        lastEventTime = now
        return newest
    }

    private fun checkForeground() {
        val inCall = ScreenRisk.inCall(ctx)
        // Espelhamento de tela começando durante uma ligação
        val shared = ScreenRisk.screenShared(ctx)
        if (shared && !wasShared && inCall && gs.callGuard)
            alert("share", "Você está compartilhando a tela numa ligação!",
                listOf("Golpistas pedem para \"compartilhar a tela\" para ver seus códigos e senhas.",
                    "Pare o compartilhamento e desligue a ligação."), null)
        wasShared = shared

        val fg = foregroundChange() ?: return
        if (fg == lastFg) return
        lastFg = fg
        if (fg == ctx.packageName) return

        if (inCall && gs.callGuard) when {
            Banks.isSensitive(fg) -> {
                val r = ScreenRisk.check(ctx, includeOverlays = false)
                alert("call_bank_$fg", "Ligação + app do ${Banks.name(fg)}: cuidado!",
                    r.reasons() + "Se alguém ao telefone está te guiando no app do banco, é GOLPE.", fg, r.accessibility.map { it.pkg })
                return
            }
            Banks.isRemoteAccess(fg) -> {
                alert("call_remote_$fg", "Acesso remoto durante uma ligação!",
                    listOf("Você abriu o ${Banks.name(fg)} enquanto está numa ligação.",
                        "Com ele, o golpista vê e controla seu celular, inclusive o app do banco.",
                        "Banco nenhum pede para instalar ou abrir esse tipo de app."), fg)
                return
            }
            Banks.isInstaller(fg) -> {
                alert("call_install", "Instalando app durante uma ligação?",
                    listOf("Pedir para instalar um app \"de segurança\" ou \"de suporte\" pelo telefone é o golpe mais comum.",
                        "Cancele a instalação e desligue."), fg)
                return
            }
        }

        if (Banks.isSensitive(fg) && gs.bankGuard) {
            val r = ScreenRisk.check(ctx)
            val serious = r.accessibility.isNotEmpty() || r.screenShared || (r.inCall && r.remoteAccess.isNotEmpty())
            if (serious) alert("bank_$fg", "Banco Seguro: risco ao abrir o ${Banks.name(fg)}",
                r.reasons(), fg, r.accessibility.map { it.pkg })
            else EventLog.add(ctx, EventLog.SCAM, "Banco Seguro: ${Banks.name(fg)} aberto sem riscos" +
                if (r.overlays.isNotEmpty()) " (${r.overlays.size} app(s) podem sobrepor a tela)" else "", fg)
        }
    }

    /** Evita repetir o mesmo alerta em sequência (5 min). */
    private fun alert(key: String, title: String, reasons: List<String>, pkg: String?, acc: List<String> = emptyList()) {
        val now = System.currentTimeMillis()
        if (key == lastAlertKey && now - lastAlertAt < 5 * 60_000) return
        lastAlertKey = key; lastAlertAt = now
        ScamAlertActivity.show(ctx, title, reasons, pkg, acc)
    }

    /** Chamado pelo serviço quando um app é instalado. */
    fun onPackageAdded(pkg: String) {
        if (!gs.callGuard) return
        if (ScreenRisk.inCall(ctx) || Banks.isRemoteAccess(pkg))
            alert("install_$pkg", if (ScreenRisk.inCall(ctx)) "App instalado durante uma ligação!" else "App de acesso remoto instalado",
                listOf("\"${UsageHelper.label(ctx, pkg)}\" acabou de ser instalado.",
                    if (Banks.isRemoteAccess(pkg)) "Esse app permite que outra pessoa controle seu celular."
                    else "Se alguém ao telefone pediu para instalar, é golpe.",
                    "Desinstale se você não tem certeza."), pkg)
    }

    // ---------- tarefas lentas (1 min) ----------
    private val slow = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                SystemWatch.check(ctx)
                if (gs.trackerScan && ticks % 5 == 0L) TrackerScan.backgroundScan(ctx, h)
            } catch (_: Exception) {}
            ticks++
            h.postDelayed(this, 60_000)
        }
    }

    // ---------- 7: bloqueio ao perder o Bluetooth de confiança ----------
    private val btReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(c: Context, i: Intent) {
            if (!gs.lockOnBt) return
            val dev: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
                i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            val addr = dev?.address ?: return
            if (addr !in gs.trustedBt) return
            val name = try { dev.name } catch (_: SecurityException) { null } ?: addr
            EventLog.add(c, EventLog.LOCK, "Dispositivo de confiança desconectado ($name): tela travada")
            AdminReceiver.lockNow(c)
        }
    }

    private fun registerBt() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        ContextCompat.registerReceiver(ctx, btReceiver, IntentFilter(BluetoothDevice.ACTION_ACL_DISCONNECTED), null, h,
            ContextCompat.RECEIVER_EXPORTED)
    }
}

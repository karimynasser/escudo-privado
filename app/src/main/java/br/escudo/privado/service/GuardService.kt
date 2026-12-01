package br.escudo.privado.service

import android.Manifest
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraManager
import android.location.GnssStatus
import android.location.LocationManager
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.net.wifi.WifiInfo
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.provider.Settings
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs
import br.escudo.privado.security.PermissionAudit
import br.escudo.privado.security.Scanner
import br.escudo.privado.ui.TimeUpActivity
import br.escudo.privado.vpn.ListUpdateWorker
import br.escudo.privado.vpn.ShieldVpnService
import br.escudo.privado.vpn.VpnChecker
import br.escudo.privado.wellbeing.FocusMode
import br.escudo.privado.wellbeing.UsageHelper
import br.escudo.privado.widget.EscudoWidget
import kotlinx.coroutines.runBlocking

/**
 * Proteção contínua em segundo plano:
 *  - vigia a VPN (kill switch + verificação automática de vazamento);
 *  - registra uso de câmera, microfone e GPS, com duração e o app que estava na tela;
 *  - antivírus em tempo real para apps instalados/atualizados;
 *  - alerta em Wi-Fi aberto ou não confiável;
 *  - detecta mudanças de permissões;
 *  - aplica limites de uso e modos Foco/Hora de dormir.
 */
class GuardService : Service() {

    companion object {
        @Volatile var running = false
            private set

        fun start(ctx: Context) {
            Prefs(ctx).monitorEnabled = true
            ContextCompat.startForegroundService(ctx, Intent(ctx, GuardService::class.java))
            ScanWorker.schedule(ctx)
            ReportWorker.schedule(ctx)
            ListUpdateWorker.schedule(ctx)
            br.escudo.privado.update.UpdateChecker.schedule(ctx)
        }

        fun stop(ctx: Context) {
            Prefs(ctx).monitorEnabled = false
            ctx.stopService(Intent(ctx, GuardService::class.java))
            ScanWorker.cancel(ctx)
        }

        private const val TICK_MS = 15_000L
        private const val LIMIT_EVERY = 4          // 1 min
        private const val PERM_EVERY = 120         // 30 min
        private const val VPN_CHECK_EVERY = 120    // 30 min
    }

    private lateinit var thread: HandlerThread
    private lateinit var h: Handler
    private lateinit var prefs: Prefs
    private var externalVpnUp = false
    private var ticks = 0L

    // Sessões em andamento: chave -> (início, app em primeiro plano)
    private val camSessions = HashMap<String, Pair<Long, String?>>()
    private var micSession: Pair<Long, String?>? = null
    private var gpsSession: Pair<Long, String?>? = null
    private val wifiSeen = HashSet<String>()
    private var golpe: br.escudo.privado.golpe.GolpeMonitor? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        ServiceCompat.startForeground(
            this, Notifs.ID_GUARD,
            Notifs.ongoing(this, "Escudo Privado ativo", "Vigiando VPN, câmera, microfone, GPS, Wi-Fi e apps"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        )
        thread = HandlerThread("escudo-guard").also { it.start() }
        h = Handler(thread.looper)
        running = true

        externalVpnUp = VpnChecker.isExternalVpnActive(this)

        val cm = getSystemService(ConnectivityManager::class.java)
        cm.registerNetworkCallback(
            NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build(),
            vpnCallback, h
        )
        cm.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
            wifiCallback, h
        )

        getSystemService(CameraManager::class.java).registerAvailabilityCallback(camCallback, h)
        getSystemService(AudioManager::class.java).registerAudioRecordingCallback(micCallback, h)
        registerGnss()

        val f = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, pkgReceiver, f, null, h, ContextCompat.RECEIVER_EXPORTED)

        h.post(tick)
        golpe = br.escudo.privado.golpe.GolpeMonitor(this, h).also { it.start() }
        EventLog.add(this, EventLog.AV, "Proteção contínua iniciada")
        EscudoWidget.refresh(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        running = false
        val cm = getSystemService(ConnectivityManager::class.java)
        try { cm.unregisterNetworkCallback(vpnCallback) } catch (_: Exception) {}
        try { cm.unregisterNetworkCallback(wifiCallback) } catch (_: Exception) {}
        try { getSystemService(CameraManager::class.java).unregisterAvailabilityCallback(camCallback) } catch (_: Exception) {}
        try { getSystemService(AudioManager::class.java).unregisterAudioRecordingCallback(micCallback) } catch (_: Exception) {}
        try { getSystemService(LocationManager::class.java).unregisterGnssStatusCallback(gnssCallback) } catch (_: Exception) {}
        try { unregisterReceiver(pkgReceiver) } catch (_: Exception) {}
        golpe?.stop()
        h.removeCallbacksAndMessages(null)
        thread.quitSafely()
        EventLog.add(this, EventLog.AV, "Proteção contínua parada")
        EscudoWidget.refresh(this)
        super.onDestroy()
    }

    private fun fgApp(): String? = try { UsageHelper.foregroundApp(this) } catch (_: Exception) { null }
    private fun label(pkg: String?) = pkg?.let { UsageHelper.label(this, it) }
    private fun who(pkg: String?) = label(pkg)?.let { " — app em primeiro plano: $it" } ?: " — SEM app visível (2º plano ou tela apagada)"

    // ---------- VPN / kill switch ----------
    private val vpnCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (ShieldVpnService.mode == ShieldVpnService.Mode.OFF && !externalVpnUp) {
                externalVpnUp = true
                EventLog.add(this@GuardService, EventLog.VPN, "VPN conectada")
                if (prefs.autoVpnCheck) h.postDelayed({ autoVpnCheck() }, 5000)
            }
            EscudoWidget.refresh(this@GuardService)
        }

        override fun onLost(network: Network) {
            // Espera a VPN tentar reconectar (troca Wi-Fi↔4G) antes de considerar que caiu.
            h.postDelayed({ onVpnLost() }, 4000)
        }
    }

    private fun onVpnLost() {
        EscudoWidget.refresh(this)
        if (VpnChecker.isVpnActive(this)) return
        if (!externalVpnUp) return
        // Se o próprio Escudo assumiu a VPN (usuário ligou o filtro/pânico), não é queda.
        if (ShieldVpnService.mode != ShieldVpnService.Mode.OFF) { externalVpnUp = false; return }
        externalVpnUp = false
        EventLog.add(this, EventLog.VPN, "A VPN CAIU")
        if (prefs.killSwitch) {
            // Usa a autorização salva — NUNCA VpnService.prepare() aqui (derrubaria outra VPN).
            if (prefs.vpnConsented) {
                ShieldVpnService.start(this, ShieldVpnService.Mode.BLOCK_ALL)
                EventLog.add(this, EventLog.VPN, "Kill switch: internet bloqueada até a VPN voltar")
                Notifs.alert(this, 2001, "VPN caiu — internet BLOQUEADA",
                    "Nenhum dado saiu sem proteção. Reconecte sua VPN (ela substitui o bloqueio automaticamente) ou libere no app.")
            } else {
                Notifs.alert(this, 2001, "VPN caiu!", "Abra o Escudo Privado e autorize a VPN local uma vez para o kill switch funcionar.")
            }
        } else {
            Notifs.alert(this, 2001, "VPN caiu!", "Seu tráfego está passando sem VPN.")
        }
    }

    private fun autoVpnCheck() {
        if (!VpnChecker.isExternalVpnActive(this)) return
        val s = runBlocking { VpnChecker.fullCheck(this@GuardService) }
        if (s.leak) {
            EventLog.add(this, EventLog.VPN, "VAZAMENTO detectado na verificação automática (IP ${s.publicIp})")
            Notifs.alert(this, 2002, "Vazamento na VPN!", "O IP visto pela internet (${s.publicIp}) é o seu IP real ou o tráfego está fora da VPN.")
        }
    }

    // ---------- Wi-Fi ----------
    private val wifiCallback = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val info = caps.transportInfo as? WifiInfo ?: return
            val key = network.toString()
            if (!wifiSeen.add(key)) return
            val ssid = info.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
            val sec = info.currentSecurityType
            val open = sec == WifiInfo.SECURITY_TYPE_OPEN || sec == WifiInfo.SECURITY_TYPE_WEP
            val trusted = ssid != null && ssid in prefs.trustedWifi
            val name = ssid ?: "(nome oculto — permita a localização para ver)"
            EventLog.add(this@GuardService, EventLog.WIFI, "Conectado a $name (${secName(sec)})")
            // Verificações de segurança da rede (rede clonada + DNS sequestrado), sem bloquear o callback.
            h.postDelayed({ checkNetworkSecurity(network, ssid, sec) }, 3000)
            if (!prefs.wifiAlerts || trusted) return
            val vpn = VpnChecker.isExternalVpnActive(this@GuardService)
            if (open) {
                EventLog.add(this@GuardService, EventLog.WIFI, "ALERTA: Wi-Fi aberto/inseguro: $name")
                Notifs.alert(this@GuardService, 2201, "Wi-Fi inseguro: $name",
                    if (vpn) "Rede sem senha/criptografia fraca. Sua VPN está ativa, mantenha-a ligada."
                    else "Rede sem senha ou com criptografia fraca. LIGUE SUA VPN antes de usar.")
            } else if (!vpn && ssid != null) {
                EventLog.add(this@GuardService, EventLog.WIFI, "ALERTA: rede não confiável sem VPN: $name")
                Notifs.alert(this@GuardService, 2202, "Rede não confiável: $name",
                    "Você não marcou esta rede como confiável e não há VPN ativa. Ligue a VPN ou marque a rede como confiável no app.")
            }
        }

        override fun onLost(network: Network) {
            wifiSeen.remove(network.toString())
        }
    }

    /** 0 = aberta/WEP, 1 = OWE, 2 = WPA2/EAP, 3 = WPA3 */
    private fun secRank(t: Int) = when (t) {
        WifiInfo.SECURITY_TYPE_OPEN, WifiInfo.SECURITY_TYPE_WEP -> 0
        WifiInfo.SECURITY_TYPE_OWE -> 1
        WifiInfo.SECURITY_TYPE_SAE, WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE,
        WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE_192_BIT -> 3
        else -> 2
    }

    private fun checkNetworkSecurity(network: Network, ssid: String?, sec: Int) {
        if (!prefs.wifiAlerts) return
        val ctx = this
        // 1) Rede clonada (evil twin): mesma rede confiável com segurança menor ou outro roteador.
        if (ssid != null && ssid in prefs.trustedWifi) {
            val gw = try {
                getSystemService(ConnectivityManager::class.java).getLinkProperties(network)
                    ?.routes?.firstOrNull { it.isDefaultRoute }?.gateway?.hostAddress
            } catch (_: Exception) { null } ?: ""
            val key = "wifi_profile_$ssid"
            val old = prefs.getString(key)
            if (old == null) prefs.putString(key, "$sec|$gw")
            else {
                val oSec = old.substringBefore('|').toIntOrNull() ?: sec
                val oGw = old.substringAfter('|')
                when {
                    secRank(sec) < secRank(oSec) -> {
                        EventLog.add(ctx, EventLog.WIFI, "ALERTA: possível rede CLONADA \"$ssid\": segurança caiu de ${secName(oSec)} para ${secName(sec)}")
                        Notifs.alert(ctx, 2203, "Possível rede clonada: $ssid",
                            "Sua rede confiável apareceu com segurança MENOR (${secName(sec)}). Pode ser um ataque \"evil twin\". Desconecte e ligue a VPN.")
                    }
                    gw.isNotEmpty() && oGw.isNotEmpty() && gw != oGw -> {
                        EventLog.add(ctx, EventLog.WIFI, "ALERTA: \"$ssid\" com roteador diferente ($oGw → $gw)")
                        Notifs.alert(ctx, 2204, "Roteador diferente em $ssid",
                            "O endereço do roteador mudou ($oGw → $gw). Se você não trocou o roteador, pode ser uma rede clonada.")
                    }
                    else -> prefs.putString(key, "$sec|$gw")
                }
            }
        }
        // 2) DNS sequestrado.
        try {
            val r = br.escudo.privado.security.DnsHijack.run()
            if (r.hijacked || r.suspicious) {
                val msg = r.details.take(3).joinToString("; ")
                EventLog.add(ctx, EventLog.WIFI, "ALERTA: DNS ${if (r.hijacked) "SEQUESTRADO" else "suspeito"} em ${ssid ?: "rede atual"}: $msg")
                Notifs.alert(ctx, 2205, if (r.hijacked) "DNS sequestrado nesta rede!" else "DNS suspeito nesta rede",
                    "Esta rede pode estar redirecionando sites (inclusive bancos) para páginas falsas. Ligue a VPN ou o DNS privado. $msg")
            }
        } catch (_: Exception) {
        }
    }

    private fun secName(t: Int) = when (t) {
        WifiInfo.SECURITY_TYPE_OPEN -> "ABERTA"
        WifiInfo.SECURITY_TYPE_WEP -> "WEP (fraca)"
        WifiInfo.SECURITY_TYPE_PSK -> "WPA2"
        WifiInfo.SECURITY_TYPE_SAE -> "WPA3"
        WifiInfo.SECURITY_TYPE_OWE -> "OWE (aberta criptografada)"
        WifiInfo.SECURITY_TYPE_EAP, WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE,
        WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE_192_BIT -> "Corporativa (EAP)"
        else -> "segurança desconhecida"
    }

    // ---------- Câmera, microfone e GPS ----------
    private val camCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) {
            if (camSessions.isNotEmpty()) { camSessions[cameraId] = camSessions.values.first(); return }
            val app = fgApp()
            camSessions[cameraId] = System.currentTimeMillis() to app
            EventLog.add(this@GuardService, EventLog.CAM, "Câmera em uso${who(app)}", app)
            if (app == null) Notifs.alert(this@GuardService, 2101, "Câmera em uso",
                "A câmera foi aberta sem nenhum app visível na tela.")
        }

        override fun onCameraAvailable(cameraId: String) {
            val s = camSessions.remove(cameraId) ?: return
            if (camSessions.isNotEmpty()) return
            val dur = System.currentTimeMillis() - s.first
            EventLog.add(this@GuardService, EventLog.CAM, "Câmera liberada após ${dur / 1000}s${who(s.second)}", s.second, dur.coerceAtLeast(1))
        }
    }

    private val micCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            val active = !configs.isNullOrEmpty()
            val s = micSession
            if (active && s == null) {
                val app = fgApp()
                micSession = System.currentTimeMillis() to app
                EventLog.add(this@GuardService, EventLog.MIC, "Microfone em uso${who(app)}", app)
                if (app == null) Notifs.alert(this@GuardService, 2102, "Microfone em uso",
                    "O microfone foi ativado sem nenhum app visível na tela.")
            } else if (!active && s != null) {
                micSession = null
                val dur = System.currentTimeMillis() - s.first
                EventLog.add(this@GuardService, EventLog.MIC, "Microfone liberado após ${dur / 1000}s${who(s.second)}", s.second, dur.coerceAtLeast(1))
            }
        }
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onStarted() {
            if (gpsSession != null) return
            val app = fgApp()
            gpsSession = System.currentTimeMillis() to app
            EventLog.add(this@GuardService, EventLog.GPS, "GPS ligado${who(app)}", app)
        }

        override fun onStopped() {
            val s = gpsSession ?: return
            gpsSession = null
            val dur = System.currentTimeMillis() - s.first
            EventLog.add(this@GuardService, EventLog.GPS, "GPS desligado após ${dur / 1000}s${who(s.second)}", s.second, dur.coerceAtLeast(1))
        }
    }

    private fun registerGnss() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return
        try {
            getSystemService(LocationManager::class.java).registerGnssStatusCallback({ r: Runnable -> h.post(r) }, gnssCallback)
        } catch (_: SecurityException) {
        }
    }

    // ---------- Antivírus em tempo real ----------
    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val pkg = i.data?.schemeSpecificPart ?: return
            if (i.action == Intent.ACTION_PACKAGE_FULLY_REMOVED) {
                EventLog.add(c, EventLog.AV, "App removido: $pkg", pkg); return
            }
            if (i.action == Intent.ACTION_PACKAGE_ADDED && i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            if (i.action == Intent.ACTION_PACKAGE_ADDED) golpe?.onPackageAdded(pkg)
            val verb = if (i.action == Intent.ACTION_PACKAGE_REPLACED) "atualizado" else "instalado"
            val f = Scanner.scanPackage(c, pkg)
            val label = f?.label ?: UsageHelper.label(c, pkg)
            if (f == null || f.score < 3) {
                EventLog.add(c, EventLog.AV, "App $verb verificado, sem riscos: $label", pkg)
            } else {
                EventLog.add(c, EventLog.AV, "RISCO ${f.level} em app $verb: $label — ${f.reasons.joinToString("; ")}", pkg)
                Notifs.alert(c, 3000 + (pkg.hashCode() and 0xFFF), "Risco ${f.level}: $label", f.reasons.joinToString("\n"))
            }
            PermissionAudit.diffAndLog(c)
        }
    }

    // ---------- Tarefas periódicas ----------
    private val tick = object : Runnable {
        override fun run() {
            try {
                val fg = fgApp()
                checkFocus(fg)
                if (ticks % LIMIT_EVERY == 0L) {
                    checkLimits(fg)
                    br.escudo.privado.security.DeviceWatch.checkChanges(this@GuardService) // chip e apps padrão
                }
                if (ticks % PERM_EVERY == 0L) PermissionAudit.diffAndLog(this@GuardService)
                if (ticks > 0 && ticks % VPN_CHECK_EVERY == 0L && prefs.autoVpnCheck) autoVpnCheck()
                if (gpsSession == null && ticks % 8 == 0L) registerGnss() // caso a permissão tenha sido concedida depois
            } catch (_: Exception) {
            }
            ticks++
            h.postDelayed(this, TICK_MS)
        }
    }

    private fun showBlock(pkg: String, title: String, text: String, kind: String) {
        if (!Settings.canDrawOverlays(this)) return
        startActivity(
            Intent(this, TimeUpActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(TimeUpActivity.EXTRA_PKG, pkg)
                .putExtra(TimeUpActivity.EXTRA_TITLE, title)
                .putExtra(TimeUpActivity.EXTRA_TEXT, text)
                .putExtra(TimeUpActivity.EXTRA_KIND, kind)
        )
    }

    private fun checkFocus(fg: String?) {
        if (fg == null || fg == packageName) return
        val modes = FocusMode.listFromJson(prefs.focusJson)
        val active = modes.firstOrNull { it.isActiveNow() && fg in it.apps } ?: return
        if (System.currentTimeMillis() < prefs.getLong("focus_snooze_$fg")) return
        val label = UsageHelper.label(this, fg)
        if (prefs.getLong("focus_logged_$fg") < System.currentTimeMillis() - 600_000) {
            prefs.putLong("focus_logged_$fg", System.currentTimeMillis())
            EventLog.add(this, EventLog.TIME, "Modo \"${active.name}\": $label bloqueado", fg)
        }
        showBlock(fg, active.name, "$label está bloqueado agora (${active.timeText}).", TimeUpActivity.KIND_FOCUS)
    }

    private fun checkLimits(fg: String?) {
        val limits = prefs.limits
        if (limits.isEmpty() || !UsageHelper.hasAccess(this)) return
        val usage = UsageHelper.today(this).perApp
        val day = UsageHelper.dayKey()
        for ((pkg, min) in limits) {
            val used = usage[pkg] ?: 0L
            if (used < min * 60_000L) continue
            val label = UsageHelper.label(this, pkg)
            if (!prefs.dayFlag("notified_$pkg", day)) {
                prefs.setDayFlag("notified_$pkg", day)
                EventLog.add(this, EventLog.TIME, "Limite diário atingido: $label (${min}min)", pkg)
                Notifs.alert(this, 4000 + (pkg.hashCode() and 0xFFF), "Tempo esgotado: $label",
                    "Você usou ${UsageHelper.fmt(used)} hoje (limite ${min}min).")
            }
            if (fg == pkg && !prefs.dayFlag("ignored_$pkg", day)) {
                showBlock(pkg, "Tempo esgotado", "Você atingiu o limite diário de $min min em $label.", TimeUpActivity.KIND_LIMIT)
            }
        }
    }
}

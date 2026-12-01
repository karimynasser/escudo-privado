package br.escudo.privado

import android.app.Application
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs
import br.escudo.privado.golpe.GolpeHooks
import br.escudo.privado.security.AdminShell
import br.escudo.privado.vpn.ShieldVpnService

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifs.createChannels(this)
        GolpeHooks.appName = "Escudo Privado"
        // Pânico silencioso do Escudo: corta a internet pela VPN local (bloqueio total).
        GolpeHooks.cutInternet = { c ->
            if (Prefs(c).vpnConsented) { ShieldVpnService.start(c, ShieldVpnService.Mode.BLOCK_ALL); true }
            else AdminShell.ready(c) && AdminShell.exec("cmd connectivity airplane-mode enable").ok
        }
    }
}

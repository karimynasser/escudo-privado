package br.escudo.privado.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import br.escudo.privado.data.Prefs
import br.escudo.privado.vpn.ShieldVpnService
import br.escudo.privado.widget.EscudoWidget

/** Religa a proteção depois de reiniciar o celular ou atualizar o app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val p = Prefs(c)
        if (p.monitorEnabled) {
            try { GuardService.start(c) } catch (_: Exception) {}
        }
        // Filtro e firewall estrito são restaurados; o bloqueio total não (para não deixar o aparelho sem internet).
        val mode = p.shieldMode
        // Não chama VpnService.prepare() aqui: isso derrubaria uma VPN comercial já conectada.
        if (p.vpnConsented && !br.escudo.privado.vpn.VpnChecker.isVpnActive(c)) {
            try {
                when (mode) {
                    ShieldVpnService.Mode.FILTER.name -> ShieldVpnService.start(c, ShieldVpnService.Mode.FILTER)
                    ShieldVpnService.Mode.BLOCK_APPS.name -> ShieldVpnService.start(c, ShieldVpnService.Mode.BLOCK_APPS)
                }
            } catch (_: Exception) {
            }
        }
        EscudoWidget.refresh(c)
    }
}

package br.escudo.privado.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import br.escudo.privado.data.Prefs
import br.escudo.privado.ui.MainActivity
import br.escudo.privado.vpn.ShieldVpnService

/** Base: abre o app quando a ação exige autorização (VPN não autorizada ou bloqueio biométrico). */
abstract class BaseTile : TileService() {
    protected abstract val activeMode: ShieldVpnService.Mode
    protected abstract val title: String

    override fun onStartListening() = update()

    override fun onClick() {
        val on = ShieldVpnService.mode == activeMode
        when {
            on && Prefs(this).appLock -> openApp()                // desligar proteção exige autenticação
            on -> ShieldVpnService.stop(this)
            !Prefs(this).vpnConsented -> openApp()               // falta autorizar a VPN local
            else -> try {
                ShieldVpnService.start(this, activeMode)
                if (activeMode == ShieldVpnService.Mode.BLOCK_ALL && Prefs(this).panicLocksScreen)
                    br.escudo.privado.security.AdminReceiver.lockNow(this)
            } catch (_: Exception) { openApp() }
        }
        Handler(Looper.getMainLooper()).postDelayed({ update() }, 900)
    }

    private fun update() {
        val t = qsTile ?: return
        t.state = if (ShieldVpnService.mode == activeMode) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = title
        t.updateTile()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openApp() {
        val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(i)
        }
    }
}

class PanicTileService : BaseTile() {
    override val activeMode = ShieldVpnService.Mode.BLOCK_ALL
    override val title = "Pânico"
}

class FilterTileService : BaseTile() {
    override val activeMode = ShieldVpnService.Mode.FILTER
    override val title = "Antitelemetria"
}

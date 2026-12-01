package br.escudo.privado.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import br.escudo.privado.R
import br.escudo.privado.service.GuardService
import br.escudo.privado.ui.MainActivity
import br.escudo.privado.vpn.ShieldVpnService
import br.escudo.privado.vpn.VpnChecker

/** Widget da tela inicial: status da proteção + botão de pânico. */
class EscudoWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { mgr.updateAppWidget(it, views(ctx)) }
    }

    companion object {
        fun refresh(ctx: Context) {
            try {
                val mgr = AppWidgetManager.getInstance(ctx)
                val ids = mgr.getAppWidgetIds(ComponentName(ctx, EscudoWidget::class.java))
                if (ids.isNotEmpty()) ids.forEach { mgr.updateAppWidget(it, views(ctx)) }
            } catch (_: Exception) {
            }
        }

        private fun views(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_escudo)
            val mode = ShieldVpnService.mode
            val status = when (mode) {
                ShieldVpnService.Mode.BLOCK_ALL -> "SEM INTERNET (pânico)"
                ShieldVpnService.Mode.BLOCK_APPS -> "Firewall estrito ativo"
                ShieldVpnService.Mode.FILTER -> "Antitelemetria ativa"
                else -> if (VpnChecker.isVpnActive(ctx)) "VPN ativa" else "Sem VPN"
            } + if (GuardService.running) " • monitorando" else ""
            v.setTextViewText(R.id.widget_status, status)
            v.setTextViewText(R.id.widget_panic, if (mode == ShieldVpnService.Mode.BLOCK_ALL) "LIBERAR" else "PÂNICO")

            val panic = PendingIntent.getForegroundService(
                ctx, 11,
                Intent(ctx, ShieldVpnService::class.java).setAction(ShieldVpnService.ACTION_TOGGLE_PANIC),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.widget_panic, panic)
            val open = PendingIntent.getActivity(
                ctx, 12, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            v.setOnClickPendingIntent(R.id.widget_root, open)
            return v
        }
    }
}

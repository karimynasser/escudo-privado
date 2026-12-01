package br.escudo.privado.golpe

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.telephony.CellSignalStrength
import android.telephony.CellSignalStrengthCdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs

/**
 * Alerta quando o celular cai para a rede 2G. No 2G a operadora não se autentica para o celular,
 * então uma "falsa antena" (IMSI catcher / ERB falsa) pode interceptar SMS e chamadas — no Brasil
 * ERBs falsas já foram usadas para disparar SMS de golpe em massa.
 * Funciona sem permissão de telefone: usa só a intensidade do sinal (que informa a tecnologia).
 */
class CellWatch(private val ctx: Context) {
    private var cb: TelephonyCallback? = null
    @Volatile var on2g = false; private set

    companion object {
        /** Pura: só há sinal de tecnologias 2G (GSM/CDMA) e nenhuma 3G/4G/5G. */
        fun is2gOnly(kinds: List<String>): Boolean =
            kinds.isNotEmpty() && kinds.all { it == "GSM" || it == "CDMA" }

        fun kinds(s: SignalStrength): List<String> = s.cellSignalStrengths.map { css: CellSignalStrength ->
            when (css) {
                is CellSignalStrengthGsm -> "GSM"
                is CellSignalStrengthCdma -> "CDMA"
                else -> css.javaClass.simpleName.removePrefix("CellSignalStrength").uppercase()
            }
        }

        /** Tela de "Modo de rede" (Samsung) ou configurações de rede móvel. */
        fun settingsIntents() = arrayOf(
            Intent("android.settings.NETWORK_OPERATOR_SETTINGS"),
            Intent(android.provider.Settings.ACTION_DATA_ROAMING_SETTINGS),
            Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS),
        )
    }

    fun start(h: Handler) {
        val tm = ctx.getSystemService(TelephonyManager::class.java) ?: return
        val c = object : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener {
            override fun onSignalStrengthsChanged(s: SignalStrength) {
                val two = is2gOnly(kinds(s))
                if (two && !on2g) onEnter2g()
                if (!two && on2g) EventLog.add(ctx, EventLog.NET, "Rede móvel saiu do 2G")
                on2g = two
            }
        }
        try { tm.registerTelephonyCallback({ r -> h.post(r) }, c); cb = c } catch (_: Exception) {}
    }

    fun stop() {
        val c = cb ?: return
        try { ctx.getSystemService(TelephonyManager::class.java)?.unregisterTelephonyCallback(c) } catch (_: Exception) {}
        cb = null
    }

    private fun onEnter2g() {
        val gs = GolpeSettings(ctx)
        EventLog.add(ctx, EventLog.NET, "ALERTA: celular conectado à rede 2G (sem autenticação da antena)")
        if (!gs.cellAlerts) return
        val now = System.currentTimeMillis()
        if (now - gs.long("last_2g_alert") < 30 * 60_000) return
        gs.putLong("last_2g_alert", now)
        Notifs.alert(ctx, 2960, "Celular em rede 2G",
            "No 2G uma antena falsa pode interceptar SMS e ligações. Evite receber códigos por SMS agora. " +
                "Se você tem sinal 4G/5G na região, desative o 2G em Conexões > Redes móveis.")
    }
}

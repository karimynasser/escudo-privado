package br.escudo.privado.golpe

import android.content.Context
import br.escudo.privado.data.EventLog
import br.escudo.privado.security.AdminReceiver

/**
 * Bloqueio automático por gatilho (chip removido, erros de desbloqueio).
 * O gatilho de Bluetooth fica no [GolpeMonitor].
 */
object AutoLock {
    /** Chamado quando o chip é removido ou trocado. */
    fun onSimRemoved(c: Context) {
        if (!GolpeSettings(c).lockOnSim) return
        EventLog.add(c, EventLog.LOCK, "Chip removido: tela travada automaticamente")
        AdminReceiver.lockNow(c)
    }

    /**
     * Chamado a cada tentativa errada de desbloqueio; [n] = tentativas seguidas.
     * Ao atingir o limite, ativa o modo viagem: mesmo que o ladrão descubra o PIN depois,
     * os apps de banco continuam suspensos.
     */
    fun onFailedUnlock(c: Context, n: Int) {
        val gs = GolpeSettings(c)
        val limit = gs.lockAfterFails
        if (limit <= 0 || n.toLong() != limit || gs.travelActive) return
        val r = TravelMode.enable(c)
        EventLog.add(c, EventLog.LOCK, "$n tentativas erradas de desbloqueio: modo viagem ${if (r.ok) "ATIVADO" else "não ativado (${r.message})"}")
    }
}

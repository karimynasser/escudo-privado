package br.escudo.privado.golpe

import android.content.Context
import br.escudo.privado.data.EventLog
import br.escudo.privado.security.AdminReceiver
import br.escudo.privado.security.AdminShell

/**
 * Modo viagem / fronteira / "saidinha": com um toque, deixa o celular mais difícil de explorar
 * se for tomado de você:
 *  - SUSPENDE os apps escolhidos (bancos, e-mail...): ficam cinzas e não abrem até você desligar o modo;
 *  - esconde o conteúdo das notificações na tela de bloqueio (códigos de SMS não aparecem);
 *  - trava a tela.
 * Precisa do Shizuku para suspender apps e mudar a tela de bloqueio.
 */
object TravelMode {
    private val SAFE = Regex("^[A-Za-z0-9._]+$")

    data class Outcome(val ok: Boolean, val message: String)

    fun enable(c: Context): Outcome {
        val gs = GolpeSettings(c)
        if (!AdminShell.ready(c)) return Outcome(false, "Ative o Shizuku (aba Admin) para usar o modo viagem.")
        val apps = gs.travelApps.filter { SAFE.matches(it) && it != c.packageName }
        val prev = AdminShell.exec("settings get secure lock_screen_allow_private_notifications").text.trim()
        gs.putStr("travel_prev_notif", if (prev == "0" || prev == "1") prev else "1")
        AdminShell.exec("settings put secure lock_screen_allow_private_notifications 0")
        val failed = apps.filter { !AdminShell.exec("pm suspend --user 0 $it").ok }
        gs.travelActive = true
        EventLog.add(c, EventLog.LOCK, "Modo viagem ATIVADO: ${apps.size - failed.size} app(s) suspenso(s)")
        AdminReceiver.lockNow(c)
        return Outcome(failed.isEmpty(), if (failed.isEmpty()) "Modo viagem ativo." else "Não foi possível suspender: ${failed.joinToString()}")
    }

    fun disable(c: Context): Outcome {
        val gs = GolpeSettings(c)
        if (!AdminShell.ready(c)) return Outcome(false, "Inicie o Shizuku para desligar o modo viagem (os apps continuam suspensos até lá).")
        gs.travelApps.filter { SAFE.matches(it) }.forEach { AdminShell.exec("pm unsuspend --user 0 $it") }
        val prev = gs.str("travel_prev_notif") ?: "1"
        AdminShell.exec("settings put secure lock_screen_allow_private_notifications $prev")
        gs.travelActive = false
        EventLog.add(c, EventLog.LOCK, "Modo viagem desativado")
        return Outcome(true, "Modo viagem desligado. Apps liberados.")
    }
}

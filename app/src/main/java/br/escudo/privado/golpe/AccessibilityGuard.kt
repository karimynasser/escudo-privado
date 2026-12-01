package br.escudo.privado.golpe

import android.content.Context
import android.provider.Settings
import br.escudo.privado.security.AdminShell

/** Desliga serviços de acessibilidade de apps específicos via Shizuku (mantém os demais). */
object AccessibilityGuard {

    /** Remove da lista os serviços cujo pacote está em [pkgs]. Pura e testável. */
    fun without(raw: String?, pkgs: Collection<String>): String =
        raw.orEmpty().split(':').filter { s -> s.isNotBlank() && s.substringBefore('/') !in pkgs }.joinToString(":")

    fun disable(c: Context, pkgs: Collection<String>): Boolean {
        if (!AdminShell.ready(c)) return false
        val raw = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val rest = without(raw, pkgs)
        if (!Regex("^[A-Za-z0-9._/:$]*$").matches(rest)) return false
        val cmd = if (rest.isEmpty()) "settings delete secure enabled_accessibility_services"
        else "settings put secure enabled_accessibility_services '$rest'"
        val ok = AdminShell.exec(cmd).ok
        if (ok) br.escudo.privado.data.EventLog.add(c, br.escudo.privado.data.EventLog.SCAM,
            "Acessibilidade desligada pelo usuário: ${pkgs.joinToString()}")
        return ok
    }
}

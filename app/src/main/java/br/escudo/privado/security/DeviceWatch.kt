package br.escudo.privado.security

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.view.inputmethod.InputMethodManager
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs

/** Teclados, apps padrão (SMS/telefone/assistente/tela inicial) e chip (SIM). */
object DeviceWatch {

    private val TRUSTED_KEYBOARD_PREFIXES = listOf("com.samsung.", "com.sec.", "com.google.android.")

    data class Keyboard(val pkg: String, val label: String, val trusted: Boolean)

    fun keyboards(c: Context): List<Keyboard> {
        val imm = c.getSystemService(InputMethodManager::class.java)
        val pm = c.packageManager
        return imm.enabledInputMethodList.map { im ->
            val pkg = im.packageName
            val sys = try { pm.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 } catch (_: Exception) { false }
            Keyboard(pkg, im.loadLabel(pm).toString(), sys || TRUSTED_KEYBOARD_PREFIXES.any { pkg.startsWith(it) })
        }.distinctBy { it.pkg }
    }

    fun isThirdPartyKeyboard(c: Context, pkg: String) = keyboards(c).any { it.pkg == pkg && !it.trusted }

    /** Mapa função -> pacote do app padrão. */
    fun defaults(c: Context): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        try { Telephony.Sms.getDefaultSmsPackage(c)?.let { m["SMS"] = it } } catch (_: Exception) {}
        try { c.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { m["Telefone"] = it } } catch (_: Exception) {}
        try {
            Settings.Secure.getString(c.contentResolver, "assistant")?.takeIf { it.isNotBlank() }
                ?.let { m["Assistente"] = it.substringBefore('/') }
        } catch (_: Exception) {}
        try {
            c.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName?.takeIf { it != "android" }?.let { m["Tela inicial"] = it }
        } catch (_: Exception) {}
        return m
    }

    fun simSnapshot(c: Context): String {
        val tm = c.getSystemService(TelephonyManager::class.java) ?: return ""
        val state = when (tm.simState) {
            TelephonyManager.SIM_STATE_ABSENT -> "ausente"
            TelephonyManager.SIM_STATE_READY -> "pronto"
            TelephonyManager.SIM_STATE_PIN_REQUIRED, TelephonyManager.SIM_STATE_PUK_REQUIRED -> "bloqueado"
            else -> "outro"
        }
        val op = tm.simOperator ?: ""
        val name = tm.simOperatorName ?: ""
        return "$state|$op|$name|${tm.simCountryIso ?: ""}"
    }

    private fun label(c: Context, pkg: String) = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    /** Compara com o último estado salvo e alerta mudanças. Chamado periodicamente pela proteção contínua. */
    fun checkChanges(c: Context) {
        val p = Prefs(c)
        // Chip
        val sim = simSnapshot(c)
        val oldSim = p.getString("sim_snapshot")
        if (oldSim != null && oldSim != sim && p.simAlerts) {
            val (oState, oOp) = oldSim.split('|').let { it.getOrElse(0) { "" } to it.getOrElse(2) { "" } }
            val (nState, nOp) = sim.split('|').let { it.getOrElse(0) { "" } to it.getOrElse(2) { "" } }
            val msg = when {
                nState == "ausente" -> "Chip REMOVIDO"
                oState == "ausente" -> "Chip inserido: $nOp"
                oOp != nOp -> "Chip TROCADO: $oOp → $nOp"
                else -> "Estado do chip mudou: $oState → $nState"
            }
            EventLog.add(c, EventLog.SIM, msg)
            if (nState == "ausente" || oOp != nOp) br.escudo.privado.golpe.AutoLock.onSimRemoved(c)
            Notifs.alert(c, 2301, "Alerta de chip: $msg",
                "Se não foi você, seu número pode estar sendo clonado ou o aparelho foi roubado. Ligue para a operadora.")
        }
        p.putString("sim_snapshot", sim)

        // Apps padrão
        val now = defaults(c)
        val old = p.getString("defaults_snapshot")?.split(';')?.mapNotNull {
            val kv = it.split('='); if (kv.size == 2) kv[0] to kv[1] else null
        }?.toMap()
        if (old != null) now.forEach { (role, pkg) ->
            val before = old[role]
            if (before != null && before != pkg) {
                val msg = "App padrão de $role mudou: ${label(c, before)} → ${label(c, pkg)}"
                EventLog.add(c, EventLog.PERM, msg, pkg)
                Notifs.alert(c, 2302 + role.hashCode() % 50, "App padrão alterado", "$msg. Se não foi você, isso pode ser usado para interceptar códigos e chamadas.")
            }
        }
        p.putString("defaults_snapshot", now.entries.joinToString(";") { "${it.key}=${it.value}" })
    }
}

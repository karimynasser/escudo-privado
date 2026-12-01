package br.escudo.privado.security

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.UserHandle
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs

/**
 * Administrador do dispositivo: registra tentativas de desbloqueio erradas e permite
 * travar a tela na hora (botão de pânico). O Android NÃO permite que um administrador comum
 * remova permissões de outros apps — para isso o app usa o Shizuku (ver [AdminShell]).
 */
class AdminReceiver : DeviceAdminReceiver() {

    companion object {
        fun component(c: Context) = ComponentName(c, AdminReceiver::class.java)

        fun isActive(c: Context): Boolean =
            c.getSystemService(DevicePolicyManager::class.java).isAdminActive(component(c))

        fun activationIntent(c: Context): Intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, component(c))
            .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Permite ao Escudo Privado registrar tentativas erradas de desbloqueio (alerta de intruso) e travar a tela imediatamente no botão de pânico.")

        /** Trava a tela agora. Retorna false se o administrador não estiver ativo. */
        fun lockNow(c: Context): Boolean = try {
            if (isActive(c)) { c.getSystemService(DevicePolicyManager::class.java).lockNow(); true } else false
        } catch (_: Exception) { false }

        fun deactivate(c: Context) {
            try { c.getSystemService(DevicePolicyManager::class.java).removeActiveAdmin(component(c)) } catch (_: Exception) {}
        }
    }

    override fun onEnabled(context: Context, intent: Intent) {
        EventLog.add(context, EventLog.LOCK, "Administrador do dispositivo ATIVADO para o Escudo")
    }

    override fun onDisabled(context: Context, intent: Intent) {
        EventLog.add(context, EventLog.LOCK, "Administrador do dispositivo DESATIVADO")
        Notifs.alert(context, 2401, "Administrador do Escudo desativado",
            "Se não foi você, alguém pode estar tentando desligar suas proteções.")
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence =
        "Ao desativar, o Escudo deixa de registrar tentativas erradas de desbloqueio e de travar a tela no pânico."

    override fun onPasswordFailed(context: Context, intent: Intent, user: UserHandle) {
        val dpm = context.getSystemService(DevicePolicyManager::class.java)
        val n = try { dpm.currentFailedPasswordAttempts } catch (_: Exception) { -1 }
        val p = Prefs(context)
        p.putLong("unlock_fail_streak", n.toLong())
        EventLog.add(context, EventLog.LOCK, "Tentativa de desbloqueio ERRADA" + if (n > 0) " ($n seguidas)" else "")
        if (n > 0) br.escudo.privado.golpe.AutoLock.onFailedUnlock(context, n)
        if (n >= 3) Notifs.alert(context, 2402, "Alerta de intruso: $n tentativas erradas",
            "Alguém errou o PIN/senha $n vezes seguidas no seu aparelho.")
    }

    override fun onPasswordSucceeded(context: Context, intent: Intent, user: UserHandle) {
        val p = Prefs(context)
        val fails = p.getLong("unlock_fail_streak")
        if (fails > 0) {
            EventLog.add(context, EventLog.LOCK, "Desbloqueado após $fails tentativa(s) errada(s)")
            if (fails >= 3) Notifs.alert(context, 2403, "Desbloqueio após $fails erros",
                "O aparelho foi desbloqueado depois de $fails tentativas erradas. Foi você?")
        }
        p.putLong("unlock_fail_streak", 0)
    }
}

package br.escudo.privado.golpe

import android.content.Context
import br.escudo.privado.data.SecureStore

/** Configurações das proteções antigolpe (criptografadas, como o resto). */
class GolpeSettings(ctx: Context) {
    private val c = ctx.applicationContext
    private fun b(k: String, d: Boolean) = SecureStore.bool(c, "g_$k", d)
    private fun sb(k: String, v: Boolean) = SecureStore.put(c, "g_$k", v)

    var bankGuard get() = b("bank", true); set(v) = sb("bank", v)
    var callGuard get() = b("call", true); set(v) = sb("call", v)
    var systemWatch get() = b("sysw", true); set(v) = sb("sysw", v)
    var trackerScan get() = b("trk", false); set(v) = sb("trk", v)
    var cellAlerts get() = b("cell", true); set(v) = sb("cell", v)
    var lockOnSim get() = b("lock_sim", false); set(v) = sb("lock_sim", v)
    var lockOnBt get() = b("lock_bt", false); set(v) = sb("lock_bt", v)
    var duressLocks get() = b("duress_lock", true); set(v) = sb("duress_lock", v)
    var monthlyReport get() = b("monthly", true); set(v) = sb("monthly", v)
    var travelActive get() = b("travel", false); set(v) = sb("travel", v)

    var trustedBt: Set<String> get() = SecureStore.set(c, "g_bt_trusted") ?: emptySet(); set(v) = SecureStore.put(c, "g_bt_trusted", v)
    var travelApps: Set<String> get() = SecureStore.set(c, "g_travel_apps") ?: emptySet(); set(v) = SecureStore.put(c, "g_travel_apps", v)

    /** Bloquear a tela após N tentativas erradas de desbloqueio (0 = desligado). */
    var lockAfterFails: Long get() = SecureStore.long(c, "g_fail_n", 0L); set(v) = SecureStore.put(c, "g_fail_n", v)
    var lastMonthly: Long get() = SecureStore.long(c, "g_last_monthly", 0L); set(v) = SecureStore.put(c, "g_last_monthly", v)

    fun str(k: String): String? = SecureStore.string(c, "g_$k")
    fun putStr(k: String, v: String?) = SecureStore.put(c, "g_$k", v)
    fun long(k: String): Long = SecureStore.long(c, "g_l_$k", 0L)
    fun putLong(k: String, v: Long) = SecureStore.put(c, "g_l_$k", v)
}

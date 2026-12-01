package br.escudo.privado.data

import android.content.Context

/** Configurações do app — guardadas criptografadas pelo [SecureStore]. */
class Prefs(ctx: Context) {
    private val c: Context = ctx.applicationContext

    private fun bool(k: String, d: Boolean) = SecureStore.bool(c, k, d)
    private fun setBool(k: String, v: Boolean) = SecureStore.put(c, k, v)
    private fun set(k: String): Set<String> = SecureStore.set(c, k) ?: emptySet()
    private fun setSet(k: String, v: Set<String>) = SecureStore.put(c, k, v)
    private fun str(k: String, d: String) = SecureStore.string(c, k) ?: d
    private fun setStr(k: String, v: String?) = SecureStore.put(c, k, v)
    private fun lng(k: String) = SecureStore.long(c, k, 0L)
    private fun setLng(k: String, v: Long) = SecureStore.put(c, k, v)

    var monitorEnabled: Boolean get() = bool("monitor", false); set(v) = setBool("monitor", v)
    var killSwitch: Boolean get() = bool("kill_switch", true); set(v) = setBool("kill_switch", v)
    var onboarded: Boolean get() = bool("onboarded", false); set(v) = setBool("onboarded", v)
    var appLock: Boolean get() = bool("app_lock", false); set(v) = setBool("app_lock", v)
    var useDoh: Boolean get() = bool("doh", true); set(v) = setBool("doh", v)
    var autoVpnCheck: Boolean get() = bool("auto_vpn_check", true); set(v) = setBool("auto_vpn_check", v)
    var wifiAlerts: Boolean get() = bool("wifi_alerts", true); set(v) = setBool("wifi_alerts", v)
    var weeklyReport: Boolean get() = bool("weekly_report", true); set(v) = setBool("weekly_report", v)
    var allowScreenshots: Boolean get() = bool("allow_screenshots", false); set(v) = setBool("allow_screenshots", v)
    var linkGuard: Boolean get() = bool("link_guard", true); set(v) = setBool("link_guard", v)
    var simAlerts: Boolean get() = bool("sim_alerts", true); set(v) = setBool("sim_alerts", v)
    var panicLocksScreen: Boolean get() = bool("panic_lock", true); set(v) = setBool("panic_lock", v)
    var autoUpdateCheck: Boolean get() = bool("auto_update", true); set(v) = setBool("auto_update", v)

    /**
     * O usuário já autorizou a VPN local? Guardado aqui para NUNCA chamar VpnService.prepare()
     * só para verificar: essa chamada derruba a VPN comercial que estiver ativa.
     */
    var vpnConsented: Boolean get() = bool("vpn_consented", false); set(v) = setBool("vpn_consented", v)

    var shieldMode: String get() = str("shield_mode", "OFF"); set(v) = setStr("shield_mode", v)
    var baselineIp: String? get() = SecureStore.string(c, "baseline_ip"); set(v) = setStr("baseline_ip", v)

    var disabledCategories: Set<String> get() = set("bl_disabled"); set(v) = setSet("bl_disabled", v)
    var customDomains: Set<String> get() = set("bl_custom"); set(v) = setSet("bl_custom", v)
    var customHashes: Set<String> get() = set("hash_custom"); set(v) = setSet("hash_custom", v)
    var remoteLists: Set<String> get() = set("remote_lists"); set(v) = setSet("remote_lists", v)
    var firewallApps: Set<String> get() = set("firewall_apps"); set(v) = setSet("firewall_apps", v)
    var trustedWifi: Set<String> get() = set("trusted_wifi"); set(v) = setSet("trusted_wifi", v)
    var antitheftDone: Set<String> get() = set("antitheft_done"); set(v) = setSet("antitheft_done", v)

    var hashListUrl: String get() = str("hash_url", ""); set(v) = setStr("hash_url", v)
    var updateRepo: String get() = str("update_repo", "karimynasser/escudo-privado"); set(v) = setStr("update_repo", v)
    var listsUpdated: Long get() = lng("lists_updated"); set(v) = setLng("lists_updated", v)
    var lastScanJson: String? get() = SecureStore.string(c, "last_scan"); set(v) = setStr("last_scan", v)
    var focusJson: String get() = str("focus", "[]"); set(v) = setStr("focus", v)
    var lastWeekly: Long get() = lng("last_weekly"); set(v) = setLng("last_weekly", v)
    var permSnapshot: Set<String>? get() = SecureStore.set(c, "perm_snapshot"); set(v) = SecureStore.put(c, "perm_snapshot", v)

    /** Limites diários: pacote -> minutos. */
    var limits: Map<String, Int>
        get() = str("limits", "").split(';').mapNotNull { e ->
            val p = e.split('=')
            if (p.size == 2) p[1].toIntOrNull()?.let { p[0] to it } else null
        }.toMap()
        set(v) = setStr("limits", v.entries.joinToString(";") { "${it.key}=${it.value}" })

    fun setLimit(pkg: String, minutes: Int?) {
        val m = limits.toMutableMap()
        if (minutes == null || minutes <= 0) m.remove(pkg) else m[pkg] = minutes
        limits = m
    }

    fun dayFlag(key: String, day: String): Boolean = SecureStore.string(c, "flag_$key") == day
    fun setDayFlag(key: String, day: String) = setStr("flag_$key", day)

    fun getLong(key: String): Long = lng("l_$key")
    fun putLong(key: String, v: Long) = setLng("l_$key", v)
    fun getString(key: String): String? = SecureStore.string(c, "s_$key")
    fun putString(key: String, v: String?) = setStr("s_$key", v)
}

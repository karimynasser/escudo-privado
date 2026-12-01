package br.escudo.privado.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import br.escudo.privado.data.Net
import br.escudo.privado.data.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Valida se a VPN está realmente protegendo o tráfego. */
object VpnChecker {

    data class Status(
        val vpnActive: Boolean,
        val defaultViaVpn: Boolean,
        val isOwnShield: Boolean,
        val underlying: String,
        val dnsServers: List<String>,
        val privateDnsActive: Boolean,
        val privateDnsServer: String?,
        val publicIp: String? = null,
        val country: String? = null,
        val org: String? = null,
        val ipError: String? = null,
        val baselineIp: String? = null,
    ) {
        val leak: Boolean
            get() = (vpnActive && !isOwnShield && publicIp != null && publicIp == baselineIp) ||
                (vpnActive && !isOwnShield && !defaultViaVpn)

        val protectedOk: Boolean get() = vpnActive && !isOwnShield && defaultViaVpn && !leak
    }

    @Suppress("DEPRECATION")
    fun isVpnActive(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        return cm.allNetworks.any {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }
    }

    fun isExternalVpnActive(ctx: Context) =
        isVpnActive(ctx) && ShieldVpnService.mode == ShieldVpnService.Mode.OFF

    @Suppress("DEPRECATION")
    fun localStatus(ctx: Context): Status {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val vpn = isVpnActive(ctx)
        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        val lp = active?.let { cm.getLinkProperties(it) }
        val defaultVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

        var underlying = "Sem conexão"
        for (n in cm.allNetworks) {
            val c = cm.getNetworkCapabilities(n) ?: continue
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            underlying = when {
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Dados móveis"
                c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                else -> "Outra"
            }
            break
        }
        return Status(
            vpnActive = vpn,
            defaultViaVpn = defaultVpn,
            isOwnShield = ShieldVpnService.mode != ShieldVpnService.Mode.OFF,
            underlying = underlying,
            dnsServers = lp?.dnsServers?.map { it.hostAddress ?: "?" } ?: emptyList(),
            privateDnsActive = lp?.isPrivateDnsActive == true,
            privateDnsServer = lp?.privateDnsServerName,
            baselineIp = Prefs(ctx).baselineIp,
        )
    }

    suspend fun fullCheck(ctx: Context): Status = withContext(Dispatchers.IO) {
        val s = localStatus(ctx)
        try {
            val j = JSONObject(Net.get("https://ipapi.co/json/", 8000))
            s.copy(
                publicIp = j.optString("ip").ifBlank { null },
                country = j.optString("country_name").ifBlank { null },
                org = j.optString("org").ifBlank { null },
            )
        } catch (e: Exception) {
            try {
                val j = JSONObject(Net.get("https://api.ipify.org?format=json", 8000))
                s.copy(publicIp = j.optString("ip").ifBlank { null })
            } catch (e2: Exception) {
                s.copy(ipError = "Sem acesso à internet (${e2.javaClass.simpleName})")
            }
        }
    }
}

package br.escudo.privado.vpn

import br.escudo.privado.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.InetAddress

/**
 * Teste de vazamento de DNS (serviço público bash.ws): consulta subdomínios únicos e
 * pergunta ao serviço quais servidores DNS os resolveram. Se aparecer o DNS da sua
 * operadora com a VPN ligada, há vazamento.
 */
object LeakTest {
    data class Server(val ip: String, val country: String, val asn: String)
    data class Result(
        val ips: List<Server> = emptyList(),
        val dns: List<Server> = emptyList(),
        val conclusion: String? = null,
        val error: String? = null,
    ) {
        val leaking: Boolean get() = conclusion?.contains("leak", true) == true &&
            conclusion.contains("not", true).not()
    }

    suspend fun run(): Result = withContext(Dispatchers.IO) {
        try {
            val id = Net.get("https://bash.ws/id").trim()
            if (id.isEmpty() || id.length > 64) return@withContext Result(error = "Resposta inválida do serviço")
            for (i in 1..10) {
                try { InetAddress.getByName("$i.$id.bash.ws") } catch (_: Exception) {}
            }
            val arr = JSONArray(Net.get("https://bash.ws/dnsleak/test/$id?json", 15_000))
            val ips = mutableListOf<Server>()
            val dns = mutableListOf<Server>()
            var conclusion: String? = null
            for (k in 0 until arr.length()) {
                val o = arr.getJSONObject(k)
                val s = Server(o.optString("ip"), o.optString("country_name"), o.optString("asn"))
                when (o.optString("type")) {
                    "ip" -> ips += s
                    "dns" -> dns += s
                    "conclusion" -> conclusion = o.optString("ip")
                }
            }
            Result(ips, dns, conclusion)
        } catch (e: Exception) {
            Result(error = "Falha no teste: ${e.javaClass.simpleName}")
        }
    }
}

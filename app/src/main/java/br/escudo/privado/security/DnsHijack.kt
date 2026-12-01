package br.escudo.privado.security

import br.escudo.privado.data.Net
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.util.UUID

/**
 * Detecta DNS sequestrado (roteador/Wi-Fi malicioso ou golpe de "DNS changer"):
 *  1. sites importantes respondendo com IP privado/local;
 *  2. domínio inexistente que "existe" (redirecionamento de erros);
 *  3. nenhum IP em comum com o DNS criptografado (Cloudflare) para vários sites.
 */
object DnsHijack {
    val TARGETS = listOf("www.google.com", "www.nubank.com.br", "www.itau.com.br", "www.bb.com.br", "web.whatsapp.com", "www.gov.br")

    data class Result(val hijacked: Boolean, val suspicious: Boolean, val details: List<String>)

    fun isPrivate(ip: String): Boolean {
        val p = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return false
        return p[0] == 10 || p[0] == 127 || p[0] == 0 ||
            (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168) || (p[0] == 100 && p[1] in 64..127)
    }

    private fun system(host: String): List<String> = try {
        InetAddress.getAllByName(host).filterIsInstance<Inet4Address>().mapNotNull { it.hostAddress }
    } catch (_: Exception) { emptyList() }

    private fun doh(host: String): List<String> = try {
        // API JSON do Google Public DNS (via HTTPS: não pode ser adulterada pela rede local)
        val j = JSONObject(Net.get("https://dns.google/resolve?name=$host&type=A", 8000))
        val a = j.optJSONArray("Answer")
        if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it) }
            .filter { it.optInt("type") == 1 }.map { it.optString("data") }
    } catch (_: Exception) { emptyList() }

    /** Rodar fora da thread principal. O Escudo fica fora do filtro VPN local, então usa o DNS da rede. */
    fun run(): Result {
        val details = mutableListOf<String>()
        var hijacked = false
        var mismatches = 0
        var compared = 0
        for (h in TARGETS) {
            val s = system(h)
            if (s.any { isPrivate(it) }) {
                hijacked = true; details += "$h → ${s.joinToString()} (IP local! redirecionamento)"
                continue
            }
            val d = doh(h)
            if (s.isNotEmpty() && d.isNotEmpty()) {
                compared++
                if (s.intersect(d.toSet()).isEmpty()) { mismatches++; details += "$h: rede ${s.first()} ≠ seguro ${d.first()}" }
            }
        }
        val fake = "escudo-${UUID.randomUUID().toString().take(12)}.example.com"
        val f = system(fake)
        if (f.isNotEmpty()) { hijacked = true; details += "Domínio inexistente respondeu ${f.first()} (o DNS da rede inventa respostas)" }
        // CDNs dão IPs diferentes por região; só é suspeito se quase todos divergirem.
        val suspicious = !hijacked && compared >= 3 && mismatches >= compared - 1 && mismatches >= 3
        if (!hijacked && !suspicious) details += "Respostas do DNS da rede coerentes ($compared sites comparados)"
        return Result(hijacked, suspicious, details)
    }
}

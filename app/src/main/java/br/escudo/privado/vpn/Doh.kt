package br.escudo.privado.vpn

import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** DNS-over-HTTPS (RFC 8484): a operadora/Wi-Fi não vê quais sites você consulta. */
object Doh {
    val ENDPOINTS = listOf(
        "https://dns.quad9.net/dns-query",
        "https://cloudflare-dns.com/dns-query",
    )

    @Volatile private var preferred = 0

    fun query(payload: ByteArray): ByteArray? {
        for (n in ENDPOINTS.indices) {
            val idx = (preferred + n) % ENDPOINTS.size
            try {
                val c = URL(ENDPOINTS[idx]).openConnection() as HttpsURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 5000
                c.readTimeout = 5000
                c.setRequestProperty("Content-Type", "application/dns-message")
                c.setRequestProperty("Accept", "application/dns-message")
                c.outputStream.use { it.write(payload) }
                if (c.responseCode == 200) {
                    val r = c.inputStream.use { it.readBytes() }
                    preferred = idx
                    return r
                }
                c.disconnect()
            } catch (_: Exception) {
            }
        }
        return null
    }
}

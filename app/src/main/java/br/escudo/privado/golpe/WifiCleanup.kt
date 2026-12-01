package br.escudo.privado.golpe

import android.content.Context
import br.escudo.privado.data.EventLog
import br.escudo.privado.security.AdminShell

/**
 * Redes Wi-Fi SALVAS. O celular se conecta sozinho a redes abertas já usadas (aeroporto, shopping):
 * um golpista pode criar uma rede com o MESMO nome e capturar o tráfego. O Android não deixa apps
 * comuns listarem as redes salvas — por isso usa o Shizuku.
 */
object WifiCleanup {
    data class Saved(val id: String, val ssid: String, val security: String) {
        val open get() = security.lowercase().let { it == "open" || it.contains("wep") || it == "none" || it.isBlank() }
    }

    /** Pura: interpreta a saída de "cmd wifi list-networks". */
    fun parse(out: String): List<Saved> = out.lines().drop(1).mapNotNull { line ->
        val t = line.trim()
        if (t.isEmpty() || !t[0].isDigit()) return@mapNotNull null
        val parts = t.split(Regex("\\s{2,}"))
        if (parts.size < 2) return@mapNotNull null
        val id = parts[0].trim()
        val sec = if (parts.size >= 3) parts.last().trim() else ""
        val ssid = (if (parts.size >= 3) parts.subList(1, parts.size - 1) else parts.subList(1, parts.size)).joinToString("  ").trim()
        Saved(id, ssid, sec)
    }

    fun list(c: Context): List<Saved>? {
        if (!AdminShell.ready(c)) return null
        val o = AdminShell.exec("cmd wifi list-networks")
        return if (o.ok) parse(o.text) else null
    }

    fun forget(c: Context, s: Saved): Boolean {
        if (!Regex("^\\d+$").matches(s.id)) return false
        val ok = AdminShell.exec("cmd wifi forget-network ${s.id}").ok
        if (ok) EventLog.add(c, EventLog.WIFI, "Rede salva esquecida: ${s.ssid} (${s.security})")
        return ok
    }
}

package br.escudo.privado.data

import android.content.Context
import java.io.File
import java.io.RandomAccessFile

/**
 * Registro local CRIPTOGRAFADO e À PROVA DE ADULTERAÇÃO de eventos.
 * Cada linha: "E:" + AES-GCM(tempo \t categoria \t pacote \t duração \t mensagem) + "|" + HMAC.
 * O HMAC de cada linha inclui o HMAC da linha anterior (encadeamento): apagar, trocar a ordem ou
 * alterar qualquer linha quebra a corrente. O fim da corrente fica guardado à parte (criptografado),
 * então apagar as últimas linhas também é detectado.
 */
object EventLog {
    data class Entry(
        val time: Long,
        val category: String,
        val message: String,
        val pkg: String? = null,
        val durationMs: Long = 0L,
    )

    const val VPN = "VPN"
    const val AV = "Antivírus"
    const val PERM = "Permissões"
    const val CAM = "Câmera"
    const val MIC = "Microfone"
    const val GPS = "GPS"
    const val TIME = "Bem-estar"
    const val NET = "Rede"
    const val WIFI = "Wi-Fi"
    const val SIM = "Chip"
    const val SCAM = "Golpes"
    const val LOCK = "Desbloqueio"

    private const val FILE = "eventos.log"
    private const val HEAD = "eventos.head"
    private const val MAX_BYTES = 3_000_000L
    private const val KEEP_LINES = 8000

    private var lastMac: String? = null

    private fun clean(s: String) = s.replace('\n', ' ').replace('\t', ' ')

    private fun lastLine(f: File): String? {
        if (!f.exists() || f.length() == 0L) return null
        RandomAccessFile(f, "r").use { r ->
            val n = minOf(8192L, r.length())
            r.seek(r.length() - n)
            val b = ByteArray(n.toInt()); r.readFully(b)
            return String(b).trimEnd('\n').substringAfterLast('\n')
        }
    }

    private fun macOf(line: String): String = if (line.startsWith("E:") && line.contains('|')) line.substringAfterLast('|') else ""

    private fun writeHead(ctx: Context, mac: String) {
        try { File(ctx.filesDir, HEAD).writeText(Crypto.encrypt(ctx, mac)) } catch (_: Exception) {}
    }

    @Synchronized
    fun add(ctx: Context, category: String, message: String, pkg: String? = null, durationMs: Long = 0L) {
        val f = File(ctx.filesDir, FILE)
        val plain = "${System.currentTimeMillis()}\t${clean(category)}\t${pkg ?: ""}\t$durationMs\t${clean(message)}"
        val line = try {
            val prev = lastMac ?: lastLine(f)?.let(::macOf) ?: ""
            val cipher = Crypto.encrypt(ctx, plain)
            val mac = Crypto.mac(ctx, prev + cipher)
            lastMac = mac
            writeHead(ctx, mac)
            "E:$cipher|$mac"
        } catch (_: Exception) { plain }
        f.appendText(line + "\n")
        if (f.length() > MAX_BYTES) {
            val all = f.readLines()
            val keep = all.takeLast(KEEP_LINES)
            val anchor = all.getOrNull(all.size - keep.size - 1)?.let(::macOf) ?: ""
            f.writeText((listOf("A:$anchor") + keep.filter { !it.startsWith("A:") }).joinToString("\n", postfix = "\n"))
        }
    }

    private fun parse(ctx: Context, raw: String): Entry? {
        if (raw.startsWith("A:")) return null
        val line = if (raw.startsWith("E:")) Crypto.decrypt(ctx, raw.substring(2).substringBefore('|')) ?: return null else raw
        val p = line.split('\t')
        return when {
            p.size >= 5 -> p[0].toLongOrNull()?.let {
                Entry(it, p[1], p.subList(4, p.size).joinToString(" "), p[2].ifBlank { null }, p[3].toLongOrNull() ?: 0L)
            }
            p.size == 3 -> p[0].toLongOrNull()?.let { Entry(it, p[1], p[2]) } // formato antigo (v1)
            else -> null
        }
    }

    /** Eventos mais recentes primeiro. */
    @Synchronized
    fun read(ctx: Context, limit: Int = 1500, since: Long = 0L): List<Entry> {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return emptyList()
        return f.readLines().takeLast(limit).mapNotNull { parse(ctx, it) }
            .filter { it.time >= since }.reversed()
    }

    data class Integrity(val checked: Int, val broken: Int, val truncated: Boolean) {
        val ok get() = broken == 0 && !truncated
    }

    /** Pura: confere a corrente com a função de HMAC dada. */
    fun verifyLines(lines: List<String>, head: String?, mac: (String) -> String): Integrity {
        var prev = ""
        var checked = 0; var broken = 0; var last = ""
        for (l in lines) {
            when {
                l.startsWith("A:") -> prev = l.substring(2)
                l.startsWith("E:") && l.contains('|') -> {
                    val cipher = l.substring(2).substringBeforeLast('|')
                    val m = l.substringAfterLast('|')
                    checked++
                    if (mac(prev + cipher) != m) broken++
                    prev = m; last = m
                }
                l.isNotBlank() -> prev = "" // linha antiga sem corrente: recomeça
            }
        }
        val truncated = head != null && checked > 0 && head != last
        return Integrity(checked, broken, truncated)
    }

    @Synchronized
    fun verify(ctx: Context): Integrity {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return Integrity(0, 0, false)
        val head = try { File(ctx.filesDir, HEAD).takeIf { it.exists() }?.readText()?.let { Crypto.decrypt(ctx, it) } } catch (_: Exception) { null }
        return verifyLines(f.readLines(), head) { Crypto.mac(ctx, it) }
    }

    @Synchronized
    fun clear(ctx: Context) {
        File(ctx.filesDir, FILE).delete()
        File(ctx.filesDir, HEAD).delete()
        lastMac = null
    }
}

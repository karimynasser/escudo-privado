package br.escudo.privado.data

import android.content.Context
import java.io.File

/**
 * Registro local CRIPTOGRAFADO de eventos (VPN, antivírus, permissões, câmera, microfone, GPS...).
 * Cada linha: "E:" + AES-GCM(tempo \t categoria \t pacote \t duração \t mensagem).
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
    private const val MAX_BYTES = 3_000_000L
    private const val KEEP_LINES = 8000

    private fun clean(s: String) = s.replace('\n', ' ').replace('\t', ' ')

    @Synchronized
    fun add(ctx: Context, category: String, message: String, pkg: String? = null, durationMs: Long = 0L) {
        val f = File(ctx.filesDir, FILE)
        val plain = "${System.currentTimeMillis()}\t${clean(category)}\t${pkg ?: ""}\t$durationMs\t${clean(message)}"
        val line = try { "E:" + Crypto.encrypt(ctx, plain) } catch (_: Exception) { plain }
        f.appendText(line + "\n")
        if (f.length() > MAX_BYTES) {
            val lines = f.readLines().takeLast(KEEP_LINES)
            f.writeText(lines.joinToString("\n", postfix = "\n"))
        }
    }

    private fun parse(ctx: Context, raw: String): Entry? {
        val line = if (raw.startsWith("E:")) Crypto.decrypt(ctx, raw.substring(2)) ?: return null else raw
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

    @Synchronized
    fun clear(ctx: Context) {
        File(ctx.filesDir, FILE).delete()
    }
}

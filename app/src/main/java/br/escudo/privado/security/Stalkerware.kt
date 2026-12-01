package br.escudo.privado.security

import android.content.Context
import android.content.pm.PackageManager
import br.escudo.privado.data.Net
import java.io.File
import java.security.MessageDigest

/**
 * Indicadores públicos de stalkerware da Coalition Against Stalkerware / Echap
 * (github.com/AssoEchap/stalkerware-indicators): pacotes, certificados e domínios de apps espiões.
 */
object Stalkerware {
    const val URL = "https://raw.githubusercontent.com/AssoEchap/stalkerware-indicators/master/ioc.yaml"
    private const val FILE = "stalkerware_ioc.txt"

    data class Ioc(
        val packages: Map<String, String>,      // pacote -> nome do stalkerware
        val certs: Map<String, String>,         // SHA-1 (hex maiúsculo) -> nome
        val domains: Map<String, String>,       // domínio -> nome
    ) {
        val isEmpty get() = packages.isEmpty() && certs.isEmpty()
    }

    /** Parser tolerante do ioc.yaml (sem biblioteca YAML). */
    fun parseYaml(text: String): Ioc {
        val pk = HashMap<String, String>(); val ce = HashMap<String, String>(); val dm = HashMap<String, String>()
        var name = "?"
        var section = ""
        for (raw in text.lineSequence()) {
            val line = raw.substringBefore(" #").trimEnd()
            if (line.isBlank() || line.trimStart().startsWith("#")) continue
            val t = line.trim()
            when {
                line.startsWith("- name:") -> { name = t.removePrefix("- name:").trim().trim('"', '\''); section = "" }
                t.endsWith(":") && !t.startsWith("-") -> section = t.removeSuffix(":")
                t.startsWith("- ") -> {
                    val v = t.removePrefix("- ").trim().trim('"', '\'')
                    when (section) {
                        "packages" -> pk[v] = name
                        "certificates" -> ce[v.uppercase().replace(":", "")] = name
                        "domains", "websites" -> if (v.contains('.') && !v.contains('/')) dm[v.lowercase()] = name
                    }
                }
                t.contains(":") -> {
                    // chave: valor na mesma linha (ex.: "type: stalkerware") encerra listas
                    if (!t.startsWith("-")) section = t.substringBefore(":")
                }
            }
        }
        return Ioc(pk, ce, dm)
    }

    fun update(c: Context): Int {
        val ioc = parseYaml(Net.get(URL, 30_000))
        val sb = StringBuilder()
        ioc.packages.forEach { (k, v) -> sb.append("P\t").append(k).append('\t').append(v).append('\n') }
        ioc.certs.forEach { (k, v) -> sb.append("C\t").append(k).append('\t').append(v).append('\n') }
        ioc.domains.forEach { (k, v) -> sb.append("D\t").append(k).append('\t').append(v).append('\n') }
        File(c.filesDir, FILE).writeText(sb.toString())
        cache = null
        return ioc.packages.size
    }

    @Volatile private var cache: Ioc? = null

    fun load(c: Context): Ioc {
        cache?.let { return it }
        val f = File(c.filesDir, FILE)
        val pk = HashMap<String, String>(); val ce = HashMap<String, String>(); val dm = HashMap<String, String>()
        if (f.exists()) f.forEachLine { l ->
            val p = l.split('\t')
            if (p.size == 3) when (p[0]) { "P" -> pk[p[1]] = p[2]; "C" -> ce[p[1]] = p[2]; "D" -> dm[p[1]] = p[2] }
        }
        return Ioc(pk, ce, dm).also { cache = it }
    }

    fun lastUpdate(c: Context): Long = File(c.filesDir, FILE).let { if (it.exists()) it.lastModified() else 0L }

    fun certSha1(c: Context, pkg: String): List<String> = try {
        val pi = c.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        val si = pi.signingInfo
        val sigs = if (si == null) emptyList() else if (si.hasMultipleSigners()) si.apkContentsSigners.toList() else si.signingCertificateHistory.toList()
        sigs.map { s -> MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02X".format(it) } }
    } catch (_: Exception) { emptyList() }

    /** Nome do stalkerware se o app bater com algum indicador. */
    fun match(c: Context, pkg: String, ioc: Ioc = load(c)): String? {
        ioc.packages[pkg]?.let { return it }
        if (ioc.certs.isEmpty()) return null
        return certSha1(c, pkg).firstNotNullOfOrNull { ioc.certs[it] }
    }
}

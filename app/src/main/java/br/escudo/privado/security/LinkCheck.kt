package br.escudo.privado.security

import android.content.Context
import br.escudo.privado.data.Net
import java.io.File
import java.net.IDN
import java.net.URI

/**
 * Análise de links (phishing/malware), feita no aparelho:
 *  - listas públicas de ameaças (phishing, malware, stalkerware);
 *  - heurísticas de golpe: domínio que imita banco/governo, punycode, IP no lugar do domínio,
 *    encurtadores, TLDs muito usados em golpes, "@" na URL.
 */
object LinkCheck {

    enum class Verdict { SAFE, UNKNOWN, SUSPICIOUS, DANGEROUS }
    data class Result(val url: String, val host: String, val verdict: Verdict, val reasons: List<String>)

    /** Listas de ameaças (atualizadas semanalmente). */
    val THREAT_LISTS = linkedMapOf(
        "phishing_army" to "https://phishing.army/download/phishing_army_blocklist.txt",
        "hagezi_tif" to "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/tif.mini.txt",
    )

    /** Marca -> domínios oficiais (o domínio do link precisa terminar com um deles). */
    private val BRANDS: Map<String, List<String>> = mapOf(
        "nubank" to listOf("nubank.com.br", "nu.com.br"),
        "itau" to listOf("itau.com.br"),
        "bradesco" to listOf("bradesco.com.br"),
        "santander" to listOf("santander.com.br"),
        "caixa" to listOf("caixa.gov.br"),
        "bancodobrasil" to listOf("bb.com.br"),
        "picpay" to listOf("picpay.com"),
        "mercadopago" to listOf("mercadopago.com.br", "mercadopago.com"),
        "mercadolivre" to listOf("mercadolivre.com.br"),
        "govbr" to listOf("gov.br"),
        "receitafederal" to listOf("gov.br"),
        "detran" to listOf("gov.br"),
        "correios" to listOf("correios.com.br"),
        "serasa" to listOf("serasa.com.br"),
        "whatsapp" to listOf("whatsapp.com", "whatsapp.net", "wa.me"),
        "instagram" to listOf("instagram.com"),
        "netflix" to listOf("netflix.com"),
        "apple" to listOf("apple.com", "icloud.com"),
        "paypal" to listOf("paypal.com"),
        "amazon" to listOf("amazon.com.br", "amazon.com"),
        "shopee" to listOf("shopee.com.br"),
        "magalu" to listOf("magazineluiza.com.br", "magalu.com"),
        "bancointer" to listOf("bancointer.com.br", "inter.co"),
    )

    private val SHORTENERS = setOf(
        "bit.ly", "tinyurl.com", "cutt.ly", "is.gd", "t.co", "rb.gy", "encurtador.com.br", "shorturl.at",
        "ow.ly", "goo.gl", "tiny.cc", "s.id", "v.gd", "bit.do", "rebrand.ly",
    )
    private val RISKY_TLDS = setOf("top", "xyz", "click", "icu", "buzz", "cfd", "sbs", "rest", "monster", "zip", "mov", "cyou", "lol", "quest")

    val URL_REGEX = Regex("""(?i)\b((?:https?://|www\.)[^\s<>"']+|[a-z0-9][a-z0-9-]{1,62}(?:\.[a-z0-9-]{2,63})*\.(?:com|net|org|br|top|xyz|click|icu|info|io|me|site|online|shop|app|link|ly|live|vip|cc|co)(?:/[^\s<>"']*)?)""")

    fun extractUrls(text: String): List<String> = URL_REGEX.findAll(text).map { it.value.trimEnd('.', ',', ')', '!', '?') }.distinct().toList()

    fun hostOf(url: String): String? = try {
        val u = if (url.contains("://")) url else "http://$url"
        URI(u).host?.lowercase()?.trimEnd('.')
    } catch (_: Exception) { null }

    private fun isIp(host: String) = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(host) || host.contains(':')

    private fun inList(host: String, set: Set<String>): Boolean {
        var d = host
        while (true) {
            if (d in set) return true
            val i = d.indexOf('.')
            if (i < 0) return false
            d = d.substring(i + 1)
        }
    }

    /** Análise sem rede (testável). */
    fun analyze(url: String, threats: Set<String>): Result {
        val host = hostOf(url) ?: return Result(url, "", Verdict.UNKNOWN, listOf("Endereço inválido"))
        val reasons = mutableListOf<String>()
        var score = 0
        if (inList(host, threats)) { score += 10; reasons += "Domínio está em lista pública de phishing/malware" }
        if (host.startsWith("xn--") || host.contains(".xn--")) {
            score += 4; reasons += "Domínio com caracteres disfarçados (punycode: ${try { IDN.toUnicode(host) } catch (_: Exception) { host }})"
        }
        if (isIp(host)) { score += 4; reasons += "Usa número IP no lugar de um nome de site" }
        if (url.substringAfter("://").substringBefore('/').contains('@')) { score += 4; reasons += "URL com \"@\" (esconde o destino real)" }
        val flat = host.replace("-", "").replace(".", "")
        BRANDS.forEach { (brand, official) ->
            if (flat.contains(brand) && official.none { host == it || host.endsWith(".$it") }) {
                score += 5; reasons += "Menciona \"$brand\" mas NÃO é um domínio oficial (${official.first()})"
            }
        }
        val tld = host.substringAfterLast('.')
        if (tld in RISKY_TLDS) { score += 2; reasons += "Terminação .$tld é muito usada em golpes" }
        if (host in SHORTENERS) { score += 1; reasons += "Link encurtado — o destino real está escondido" }
        if (host.count { it == '-' } >= 3) { score += 1; reasons += "Muitos hífens no domínio" }
        if (url.startsWith("http://", true)) { score += 1; reasons += "Sem criptografia (http)" }
        val v = when {
            score >= 6 -> Verdict.DANGEROUS
            score >= 2 -> Verdict.SUSPICIOUS
            score == 0 && threats.isNotEmpty() -> Verdict.SAFE
            else -> Verdict.UNKNOWN
        }
        return Result(url, host, v, reasons)
    }

    // ---- listas de ameaças ----
    @Volatile private var cache: Set<String>? = null

    private fun file(c: Context, name: String) = File(File(c.filesDir, "ameacas").apply { mkdirs() }, "$name.txt")

    fun threats(c: Context): Set<String> {
        cache?.let { return it }
        val s = HashSet<String>()
        THREAT_LISTS.keys.forEach { k -> file(c, k).takeIf { it.exists() }?.forEachLine { if (it.isNotBlank()) s.add(it) } }
        s.addAll(Stalkerware.load(c).domains.keys)
        return s.also { cache = it }
    }

    fun update(c: Context): String {
        val out = mutableListOf<String>()
        THREAT_LISTS.forEach { (k, url) ->
            try {
                val d = br.escudo.privado.vpn.Blocklist.parseList(Net.get(url, 30_000))
                file(c, k).writeText(d.joinToString("\n"))
                out += "$k: ${d.size}"
            } catch (e: Exception) { out += "$k: falhou" }
        }
        cache = null
        return out.joinToString("; ")
    }

    fun check(c: Context, url: String) = analyze(url, threats(c))
}

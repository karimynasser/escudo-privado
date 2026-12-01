package br.escudo.privado.vpn

import android.content.Context
import br.escudo.privado.data.Prefs
import java.io.File

/**
 * Domínios de telemetria, anúncios e rastreamento bloqueados pelo filtro DNS.
 * Bloquear um domínio bloqueia também todos os subdomínios.
 */
object Blocklist {
    val CATEGORIES: Map<String, List<String>> = linkedMapOf(
        "Google: anúncios e telemetria" to listOf(
            "app-measurement.com", "google-analytics.com", "analytics.google.com",
            "ssl.google-analytics.com", "googletagmanager.com", "doubleclick.net",
            "googleadservices.com", "googlesyndication.com", "adservice.google.com",
            "firebaselogging-pa.googleapis.com", "firebaselogging.googleapis.com",
            "crashlyticsreports-pa.googleapis.com", "firebase-settings.crashlytics.com",
            "settings.crashlytics.com", "e.crashlytics.com",
        ),
        "Samsung: anúncios e telemetria" to listOf(
            "samsungads.com", "samsungadhub.com", "samsung-com.112.2o7.net",
            "dc.di.atlas.samsung.com", "analytics.samsungknox.com", "smetrics.samsung.com",
            "nmetrics.samsung.com", "samsungacr.com",
        ),
        "SDKs de rastreamento e anúncios" to listOf(
            "appsflyer.com", "appsflyersdk.com", "adjust.com", "adjust.io", "an.facebook.com",
            "mixpanel.com", "amplitude.com", "api.segment.io", "scorecardresearch.com", "flurry.com",
            "applovin.com", "applvn.com", "unityads.unity3d.com", "inmobi.com", "chartboost.com",
            "vungle.com", "ironsrc.mobi", "moatads.com", "criteo.com", "taboola.com", "outbrain.com",
        ),
        "Xiaomi/Huawei/TikTok (apps de terceiros)" to listOf(
            "tracking.miui.com", "data.mistat.xiaomi.com", "metrics.data.hicloud.com",
            "mon.tiktokv.com", "log.tiktokv.com", "log-va.tiktokv.com",
        ),
    )

    /** Listas públicas atualizadas automaticamente (formato: um domínio por linha). */
    val REMOTE: Map<String, String> = linkedMapOf(
        "HaGeZi Light (anúncios e rastreadores)" to
            "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/light.txt",
        "HaGeZi Samsung (telemetria nativa)" to
            "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/native.samsung.txt",
        "HaGeZi Ameaças (malware/phishing)" to
            "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/domains/tif.mini.txt",
    )

    fun remoteFile(ctx: Context, name: String) =
        File(File(ctx.filesDir, "listas").apply { mkdirs() }, name.hashCode().toUInt().toString() + ".txt")

    /** Extrai domínios de listas em formato "dominio" ou "0.0.0.0 dominio". */
    fun parseList(text: String): List<String> = text.lineSequence()
        .map { it.substringBefore('#').trim() }
        .filter { it.isNotEmpty() && !it.startsWith("!") && !it.startsWith("[") }
        .map { line ->
            val parts = line.split(Regex("\\s+"))
            (if (parts.size >= 2) parts[1] else parts[0]).lowercase().trimEnd('.')
                .removePrefix("||").removeSuffix("^").removePrefix("*.")
        }
        .filter { it.contains('.') && it != "localhost" }
        .toList()

    fun load(ctx: Context): Set<String> {
        val p = Prefs(ctx)
        val disabled = p.disabledCategories
        val set = HashSet<String>()
        CATEGORIES.forEach { (cat, list) -> if (cat !in disabled) set.addAll(list) }
        set.addAll(p.customDomains.map { it.trim().lowercase().trimEnd('.') }.filter { it.isNotEmpty() })
        p.remoteLists.forEach { name ->
            val f = remoteFile(ctx, name)
            if (f.exists()) f.forEachLine { l -> if (l.isNotBlank()) set.add(l.trim()) }
        }
        return set
    }

    fun isBlocked(domain: String, set: Set<String>): Boolean {
        var d = domain.trimEnd('.')
        while (true) {
            if (d in set) return true
            val i = d.indexOf('.')
            if (i < 0) return false
            d = d.substring(i + 1)
        }
    }
}

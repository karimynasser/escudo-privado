package br.escudo.privado.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/**
 * Detecta SDKs de rastreamento embutidos em cada app (método semelhante ao Exodus Privacy):
 * lê a tabela de strings dos arquivos classes*.dex do APK e procura nomes de pacotes conhecidos.
 */
object Trackers {

    /** nome do rastreador -> prefixos de classe (formato "com/empresa/") */
    val SIGNATURES: Map<String, List<String>> = linkedMapOf(
        "Google Firebase Analytics" to listOf("com/google/firebase/analytics/"),
        "Google Analytics" to listOf("com/google/android/gms/analytics/"),
        "Google AdMob" to listOf("com/google/android/gms/ads/"),
        "Google Tag Manager" to listOf("com/google/android/gms/tagmanager/"),
        "Google Crashlytics" to listOf("com/google/firebase/crashlytics/", "com/crashlytics/"),
        "Facebook Analytics" to listOf("com/facebook/appevents/"),
        "Facebook Ads" to listOf("com/facebook/ads/"),
        "Facebook Login/Share" to listOf("com/facebook/login/", "com/facebook/share/"),
        "AppsFlyer" to listOf("com/appsflyer/"),
        "Adjust" to listOf("com/adjust/sdk/"),
        "Branch" to listOf("io/branch/"),
        "Mixpanel" to listOf("com/mixpanel/"),
        "Amplitude" to listOf("com/amplitude/"),
        "Segment" to listOf("com/segment/analytics/"),
        "OneSignal" to listOf("com/onesignal/"),
        "Flurry" to listOf("com/flurry/"),
        "AppLovin" to listOf("com/applovin/"),
        "Unity Ads" to listOf("com/unity3d/ads/", "com/unity3d/services/"),
        "ironSource" to listOf("com/ironsource/"),
        "InMobi" to listOf("com/inmobi/"),
        "Vungle/Liftoff" to listOf("com/vungle/"),
        "Chartboost" to listOf("com/chartboost/"),
        "MoPub" to listOf("com/mopub/"),
        "Pangle/ByteDance" to listOf("com/bytedance/sdk/"),
        "Huawei Analytics" to listOf("com/huawei/hms/analytics/"),
        "Yandex Metrica" to listOf("com/yandex/metrica/"),
        "Microsoft App Center" to listOf("com/microsoft/appcenter/"),
        "Kochava" to listOf("com/kochava/"),
        "comScore" to listOf("com/comscore/"),
        "Criteo" to listOf("com/criteo/"),
        "Tapjoy" to listOf("com/tapjoy/"),
        "Sentry" to listOf("io/sentry/"),
        "Bugsnag" to listOf("com/bugsnag/"),
        "New Relic" to listOf("com/newrelic/"),
        "CleverTap" to listOf("com/clevertap/"),
        "Braze" to listOf("com/braze/", "com/appboy/"),
        "Smartlook/Hotjar" to listOf("com/smartlook/", "com/hotjar/"),
        "UXCam" to listOf("com/uxcam/"),
    )

    private val SIG_BYTES: List<Pair<String, ByteArray>> =
        SIGNATURES.flatMap { (n, l) -> l.map { n to it.toByteArray(Charsets.US_ASCII) } }

    data class AppTrackers(val pkg: String, val label: String, val trackers: List<String>)

    private fun le32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8) or
            ((b[o + 2].toInt() and 0xFF) shl 16) or ((b[o + 3].toInt() and 0xFF) shl 24)

    private fun matchAt(b: ByteArray, p: Int, sig: ByteArray): Boolean {
        if (p + sig.size > b.size) return false
        for (i in sig.indices) if (b[p + i] != sig[i]) return false
        return true
    }

    /** Analisa um arquivo .dex e adiciona os rastreadores encontrados em [found]. */
    fun scanDex(b: ByteArray, found: MutableSet<String>) {
        if (b.size < 0x70 || b[0] != 'd'.code.toByte() || b[1] != 'e'.code.toByte() || b[2] != 'x'.code.toByte()) return
        val count = le32(b, 0x38)
        val off = le32(b, 0x3C)
        if (count <= 0 || off <= 0 || off.toLong() + count.toLong() * 4 > b.size) return
        for (i in 0 until count) {
            var p = le32(b, off + i * 4)
            if (p <= 0 || p >= b.size) continue
            while (p < b.size && (b[p].toInt() and 0x80) != 0) p++ // pula tamanho (uleb128)
            p++
            if (p >= b.size || b[p] != 'L'.code.toByte()) continue
            for ((name, sig) in SIG_BYTES) {
                if (name !in found && matchAt(b, p + 1, sig)) found += name
            }
        }
    }

    fun scanApk(path: String): List<String> {
        val found = LinkedHashSet<String>()
        ZipFile(path).use { z ->
            val dexes = z.entries().asSequence().filter { it.name.matches(Regex("classes\\d*\\.dex")) }.toList()
            for (e in dexes) {
                if (e.size > 120_000_000) continue
                val bytes = z.getInputStream(e).use { it.readBytes() }
                scanDex(bytes, found)
            }
        }
        return found.toList()
    }

    private fun cacheFile(c: Context) = File(c.filesDir, "rastreadores.json")

    /** Analisa apps instalados (usa cache por versão do app). */
    @Suppress("DEPRECATION")
    fun scanAll(c: Context, includeSystem: Boolean, progress: (Int, Int) -> Unit): List<AppTrackers> {
        val pm = c.packageManager
        val cache = try { JSONObject(cacheFile(c).readText()) } catch (_: Exception) { JSONObject() }
        val apps = pm.getInstalledPackages(0).filter { pi ->
            val ai = pi.applicationInfo ?: return@filter false
            includeSystem || (ai.flags and ApplicationInfo.FLAG_SYSTEM == 0)
        }
        val out = ArrayList<AppTrackers>()
        apps.forEachIndexed { i, pi ->
            progress(i + 1, apps.size)
            val ai = pi.applicationInfo ?: return@forEachIndexed
            val key = "${pi.packageName}@${pi.longVersionCode}"
            val list: List<String> = if (cache.has(key)) {
                val a = cache.getJSONArray(key); (0 until a.length()).map { a.getString(it) }
            } else {
                val l = try { scanApk(ai.sourceDir) } catch (_: Exception) { emptyList() }
                cache.put(key, JSONArray(l)); l
            }
            out += AppTrackers(pi.packageName, pm.getApplicationLabel(ai).toString(), list)
        }
        cacheFile(c).writeText(cache.toString())
        return out.sortedByDescending { it.trackers.size }
    }

    fun scanOne(c: Context, pkg: String): List<String> = try {
        scanApk(c.packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA).sourceDir)
    } catch (_: Exception) { emptyList() }
}

package br.escudo.privado.security

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import br.escudo.privado.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Antivírus heurístico local. Analisa cada app instalado procurando sinais típicos de
 * malware Android (stalkerware, trojans bancários, adware):
 * instalação fora das lojas, acessibilidade, administrador do dispositivo, leitura de SMS,
 * ícone oculto, etc. Também compara o hash SHA-256 do APK com uma lista negra.
 */
object Scanner {

    data class Finding(
        val pkg: String,
        val label: String,
        val score: Int,
        val reasons: List<String>,
    ) {
        val level: String
            get() = when {
                score >= 6 -> "ALTO"
                score >= 3 -> "MÉDIO"
                else -> "BAIXO"
            }
    }

    data class Result(val time: Long, val scanned: Int, val findings: List<Finding>) {
        val high get() = findings.count { it.score >= 6 }
        val medium get() = findings.count { it.score in 3..5 }
    }

    private val TRUSTED_INSTALLERS = setOf(
        "com.android.vending",                 // Google Play
        "com.sec.android.app.samsungapps",     // Galaxy Store
        "com.google.android.feedback",
    )

    private class Ctx(
        val accessibility: Set<String>,
        val admins: Set<String>,
        val listeners: Set<String>,
        val hashes: Set<String>,
        val ioc: Stalkerware.Ioc,
        val badKeyboards: Set<String>,
    )

    private fun buildCtx(c: Context): Ctx {
        val am = c.getSystemService(AccessibilityManager::class.java)
        val acc = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .mapNotNull { it.resolveInfo?.serviceInfo?.packageName }.toSet()
        val dpm = c.getSystemService(DevicePolicyManager::class.java)
        val admins = dpm.activeAdmins?.map { it.packageName }?.toSet() ?: emptySet()
        val listeners = NotificationManagerCompat.getEnabledListenerPackages(c)
        val hashes = HashSet<String>()
        try {
            c.assets.open("malware_sha256.txt").bufferedReader().useLines { lines ->
                lines.map { it.trim().lowercase() }
                    .filter { it.length == 64 && !it.startsWith("#") }
                    .forEach { hashes.add(it) }
            }
        } catch (_: Exception) {
        }
        hashes.addAll(Prefs(c).customHashes.map { it.lowercase() })
        try {
            File(c.filesDir, "hashes_online.txt").takeIf { it.exists() }?.forEachLine { l ->
                if (l.length == 64) hashes.add(l)
            }
        } catch (_: Exception) {
        }
        val kb = try { DeviceWatch.keyboards(c).filter { !it.trusted }.map { it.pkg }.toSet() } catch (_: Exception) { emptySet() }
        return Ctx(acc, admins, listeners, hashes, Stalkerware.load(c), kb)
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { s ->
            val b = ByteArray(65536)
            while (true) {
                val n = s.read(b)
                if (n < 0) break
                md.update(b, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun installer(pm: PackageManager, pkg: String): String? = try {
        pm.getInstallSourceInfo(pkg).installingPackageName
    } catch (_: Exception) {
        null
    }

    private fun granted(pi: PackageInfo, perm: String): Boolean {
        val req = pi.requestedPermissions ?: return false
        val flags = pi.requestedPermissionsFlags ?: return false
        val i = req.indexOf(perm)
        return i >= 0 && (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
    }

    private fun requested(pi: PackageInfo, perm: String) = pi.requestedPermissions?.contains(perm) == true

    private fun analyze(c: Context, pm: PackageManager, pi: PackageInfo, x: Ctx, deep: Boolean): Finding? {
        val ai = pi.applicationInfo ?: return null
        val pkg = pi.packageName
        if (pkg == c.packageName) return null
        if (ai.flags and ApplicationInfo.FLAG_SYSTEM != 0) return null

        val reasons = mutableListOf<String>()
        var score = 0
        fun add(points: Int, why: String) { score += points; reasons += why }

        val inst = installer(pm, pkg)
        val sideloaded = inst == null || inst !in TRUSTED_INSTALLERS
        val label0 = pm.getApplicationLabel(ai).toString()
        Stalkerware.match(c, pkg, x.ioc)?.let { add(12, "STALKERWARE CONHECIDO: \"$it\" (app espião — lista da Coalition Against Stalkerware)") }
        FakeApps.impersonates(label0, pkg)?.let {
            if (sideloaded) add(8, "APP FALSO: usa o nome \"$it\" mas não é o app oficial")
            else add(3, "Usa o nome \"$it\" mas não é o app oficial — confira o desenvolvedor")
        }
        if (pkg in x.badKeyboards) add(if (sideloaded) 3 else 1, "Teclado de terceiros ativo (pode registrar tudo o que você digita)")
        if (sideloaded) add(2, "Instalado fora da Play Store/Galaxy Store (${inst ?: "origem desconhecida"})")
        if (pkg in x.accessibility) add(3, "Serviço de ACESSIBILIDADE ativo (pode ler a tela e tocar por você)")
        if (pkg in x.admins) add(3, "É ADMINISTRADOR do dispositivo (dificulta desinstalar)")
        if (pkg in x.listeners) add(2, "Lê TODAS as notificações (inclui códigos 2FA)")
        if (granted(pi, Manifest.permission.READ_SMS) || granted(pi, Manifest.permission.RECEIVE_SMS))
            add(2, "Pode ler SMS")
        if (requested(pi, Manifest.permission.REQUEST_INSTALL_PACKAGES)) add(1, "Pode instalar outros apps")
        if (requested(pi, Manifest.permission.SYSTEM_ALERT_WINDOW)) add(1, "Pode desenhar sobre outros apps (overlay)")
        if (granted(pi, Manifest.permission.RECORD_AUDIO) && granted(pi, Manifest.permission.ACCESS_BACKGROUND_LOCATION))
            add(2, "Microfone + localização em segundo plano")
        if (requested(pi, Manifest.permission.BIND_DEVICE_ADMIN)) add(1, "Declara componente de administração")
        if (pm.getLaunchIntentForPackage(pkg) == null) add(2, "Sem ícone na tela inicial (app oculto)")
        if (ai.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) add(1, "Compilação de depuração (debuggable)")
        if (ai.targetSdkVersion < 26) add(1, "Feito para Android antigo (targetSdk ${ai.targetSdkVersion}), contorna proteções")

        if ((deep || sideloaded) && x.hashes.isNotEmpty()) {
            try {
                val h = sha256(File(ai.sourceDir))
                if (h in x.hashes) add(10, "HASH CONHECIDO DE MALWARE ($h)")
            } catch (_: Exception) {
            }
        }
        if (score == 0) return null
        val label = pm.getApplicationLabel(ai).toString()
        return Finding(pkg, label, score, reasons)
    }

    @Suppress("DEPRECATION")
    private fun pkgInfo(pm: PackageManager, pkg: String): PackageInfo? = try {
        pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
    } catch (_: Exception) {
        null
    }

    fun scanPackage(c: Context, pkg: String): Finding? {
        val pm = c.packageManager
        val pi = pkgInfo(pm, pkg) ?: return null
        return analyze(c, pm, pi, buildCtx(c), deep = true)
    }

    @Suppress("DEPRECATION")
    fun scanAll(c: Context, deep: Boolean, progress: (Int, Int) -> Unit = { _, _ -> }): Result {
        val pm = c.packageManager
        val x = buildCtx(c)
        val all = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        val out = ArrayList<Finding>()
        all.forEachIndexed { i, pi ->
            progress(i + 1, all.size)
            analyze(c, pm, pi, x, deep)?.let { out += it }
        }
        val r = Result(System.currentTimeMillis(), all.size, out.sortedByDescending { it.score })
        save(c, r)
        return r
    }

    fun save(c: Context, r: Result) {
        val arr = JSONArray()
        r.findings.forEach { f ->
            arr.put(JSONObject().put("pkg", f.pkg).put("label", f.label).put("score", f.score)
                .put("reasons", JSONArray(f.reasons)))
        }
        Prefs(c).lastScanJson = JSONObject().put("time", r.time).put("scanned", r.scanned)
            .put("findings", arr).toString()
    }

    fun load(c: Context): Result? {
        val s = Prefs(c).lastScanJson ?: return null
        return try {
            val j = JSONObject(s)
            val arr = j.getJSONArray("findings")
            val list = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val ra = o.getJSONArray("reasons")
                Finding(o.getString("pkg"), o.getString("label"), o.getInt("score"),
                    (0 until ra.length()).map { ra.getString(it) })
            }
            Result(j.getLong("time"), j.getInt("scanned"), list)
        } catch (_: Exception) {
            null
        }
    }
}

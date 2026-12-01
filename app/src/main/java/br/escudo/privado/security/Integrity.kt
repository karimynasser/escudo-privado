package br.escudo.privado.security

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import br.escudo.privado.BuildConfig
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate

/** Integridade do sistema: root, bootloader, SELinux, depuração, certificados e o próprio APK. */
object Integrity {

    data class Item(val title: String, val ok: Boolean?, val detail: String)

    private fun prop(name: String): String = try {
        val p = ProcessBuilder("getprop", name).redirectErrorStream(true).start()
        p.inputStream.bufferedReader().use { it.readText().trim() }.also { p.waitFor() }
    } catch (_: Exception) { "" }

    private val SU_PATHS = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/sbin/su", "/vendor/bin/su",
        "/data/local/su", "/data/local/bin/su", "/data/local/xbin/su", "/su/bin/su", "/debug_ramdisk/su",
    )
    private val ROOT_APPS = listOf(
        "com.topjohnwu.magisk", "io.github.vvb2060.magisk", "eu.chainfire.supersu",
        "com.koushikdutta.superuser", "com.noshufou.android.su", "me.weishu.kernelsu",
        "io.github.huskydg.magisk", "com.kingroot.kinguser",
    )

    private fun installed(pm: PackageManager, pkg: String) = try { pm.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    fun check(c: Context): List<Item> {
        val out = mutableListOf<Item>()
        val pm = c.packageManager

        val suFound = SU_PATHS.filter { File(it).exists() }
        val rootApps = ROOT_APPS.filter { installed(pm, it) }
        out += if (suFound.isEmpty() && rootApps.isEmpty()) Item("Root", true, "Nenhum sinal de root.")
        else Item("Root", false, "Sinais de root: ${(suFound + rootApps).joinToString()}. Um aparelho com root perde as proteções do Android.")

        val boot = prop("ro.boot.verifiedbootstate")
        val locked = prop("ro.boot.flash.locked")
        out += when {
            boot == "green" -> Item("Inicialização verificada", true, "Sistema original e bootloader bloqueado (green).")
            boot == "orange" || locked == "0" -> Item("Inicialização verificada", false, "Bootloader DESBLOQUEADO (orange): o sistema pode ser substituído.")
            boot == "yellow" || boot == "red" -> Item("Inicialização verificada", false, "Estado \"$boot\": sistema não verificado.")
            else -> Item("Inicialização verificada", null, "Não foi possível ler o estado.")
        }

        val warranty = prop("ro.boot.warranty_bit")
        if (warranty.isNotEmpty()) out += if (warranty == "0") Item("Knox (Samsung)", true, "Knox intacto.")
        else Item("Knox (Samsung)", false, "Knox violado (warranty bit = $warranty): o aparelho já rodou sistema não oficial.")

        out += if (Build.TAGS?.contains("test-keys") == true) Item("Assinatura do sistema", false, "Sistema assinado com chaves de teste (ROM modificada).")
        else Item("Assinatura do sistema", true, "Chaves oficiais (${Build.TAGS}).")

        val selinux = try { File("/sys/fs/selinux/enforce").readText().trim() } catch (_: Exception) { "" }
        out += when (selinux) {
            "1" -> Item("SELinux", true, "Modo enforcing.")
            "0" -> Item("SELinux", false, "SELinux em modo permissivo: isolamento entre apps enfraquecido.")
            else -> Item("SELinux", true, "Enforcing (leitura bloqueada pelo próprio SELinux, o que é normal).")
        }

        if (prop("ro.debuggable") == "1") out += Item("Build depurável", false, "ro.debuggable=1: build de desenvolvimento.")

        val adbWifi = try { Settings.Global.getInt(c.contentResolver, "adb_wifi_enabled", 0) == 1 } catch (_: Exception) { false }
        out += if (adbWifi) Item("Depuração por Wi-Fi", false, "LIGADA: qualquer um na mesma rede pode tentar parear. Desligue após usar o Shizuku.")
        else Item("Depuração por Wi-Fi", true, "Desligada.")

        val users = userCaCerts()
        out += if (users.isEmpty()) Item("Certificados de interceptação", true, "Nenhum certificado instalado pelo usuário.")
        else Item("Certificados de interceptação", false,
            "${users.size} certificado(s) do usuário: ${users.joinToString { it }}. Eles permitem ler seu tráfego HTTPS — remova se não reconhecer (Segurança > Outras configurações > Ver certificados de segurança > Usuário).")

        out += tamperItem(c)
        return out
    }

    /** Certificados de autoridade instalados pelo usuário (usados para interceptar HTTPS). */
    fun userCaCerts(): List<String> = try {
        val ks = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        ks.aliases().toList().filter { it.startsWith("user:") }.map { alias ->
            val cert = ks.getCertificate(alias) as? X509Certificate
            cert?.subjectX500Principal?.name?.split(',')?.firstOrNull { it.trim().startsWith("CN=") }
                ?.substringAfter("CN=") ?: alias
        }
    } catch (_: Exception) { emptyList() }

    fun ownSigningSha256(c: Context): String = try {
        val pi = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val cert = pi.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray() ?: ByteArray(0)
        MessageDigest.getInstance("SHA-256").digest(cert).joinToString("") { "%02x".format(it) }
    } catch (_: Exception) { "" }

    /** null = build de depuração (sem chave esperada). */
    fun isTampered(c: Context): Boolean? {
        val expected = BuildConfig.SIGNING_SHA256
        if (expected.isEmpty()) return null
        return !ownSigningSha256(c).equals(expected, ignoreCase = true)
    }

    private fun tamperItem(c: Context): Item = when (isTampered(c)) {
        null -> Item("Integridade do Escudo", null, "Versão de desenvolvimento (sem verificação de assinatura).")
        false -> Item("Integridade do Escudo", true, "APK original, assinado com a sua chave.")
        true -> Item("Integridade do Escudo", false, "ASSINATURA DIFERENTE: este APK do Escudo foi modificado! Reinstale a versão original.")
    }

    data class Installer(val pkg: String, val label: String, val allowed: Boolean?)

    /** Apps que podem instalar outros apps ("Instalar apps desconhecidos"). */
    @Suppress("DEPRECATION")
    fun installerApps(c: Context): List<Installer> {
        val pm = c.packageManager
        val ops = c.getSystemService(AppOpsManager::class.java)
        return pm.getInstalledPackages(PackageManager.GET_PERMISSIONS).mapNotNull { pi: PackageInfo ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            if (pi.packageName == c.packageName) return@mapNotNull null
            if (pi.requestedPermissions?.contains("android.permission.REQUEST_INSTALL_PACKAGES") != true) return@mapNotNull null
            if (ai.flags and ApplicationInfo.FLAG_SYSTEM != 0) return@mapNotNull null
            val allowed = try {
                ops.unsafeCheckOpNoThrow("android:request_install_packages", ai.uid, pi.packageName) == AppOpsManager.MODE_ALLOWED
            } catch (_: Exception) { null }
            Installer(pi.packageName, pm.getApplicationLabel(ai).toString(), allowed)
        }.sortedByDescending { it.allowed == true }
    }
}

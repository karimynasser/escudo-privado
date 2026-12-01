package br.escudo.privado.golpe

import android.app.AppOpsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.provider.Settings
import android.view.Display

/**
 * O que pode estar espionando ou controlando a tela agora:
 *  - apps com serviço de ACESSIBILIDADE ligado (lê a tela e toca por você — usado por quase todo vírus bancário);
 *  - apps que podem DESENHAR POR CIMA de outros (telas falsas de senha);
 *  - tela sendo ESPELHADA/transmitida para outro aparelho;
 *  - apps de ACESSO REMOTO instalados;
 *  - se há uma LIGAÇÃO em andamento (golpe da central falsa).
 */
object ScreenRisk {

    data class App(val pkg: String, val label: String)

    data class Report(
        val accessibility: List<App>,
        val overlays: List<App>,
        val remoteAccess: List<App>,
        val screenShared: Boolean,
        val inCall: Boolean,
    ) {
        val risky get() = accessibility.isNotEmpty() || screenShared || remoteAccess.isNotEmpty() || overlays.isNotEmpty()
        fun reasons(): List<String> = buildList {
            if (inCall) add("Você está numa LIGAÇÃO. Banco nenhum pede para instalar app, compartilhar a tela ou fazer Pix \"de teste\" por telefone.")
            if (screenShared) add("Sua tela está sendo ESPELHADA ou transmitida para outro aparelho.")
            accessibility.forEach { add("\"${it.label}\" pode LER sua tela e tocar por você (acessibilidade).") }
            remoteAccess.forEach { add("\"${it.label}\" é um app de ACESSO REMOTO: alguém pode controlar seu celular.") }
            overlays.take(5).forEach { add("\"${it.label}\" pode desenhar POR CIMA de outros apps (tela falsa de senha).") }
        }
    }

    private fun label(c: Context, pkg: String) = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    private fun isSystem(c: Context, pkg: String) = try {
        c.packageManager.getApplicationInfo(pkg, 0).flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    } catch (_: Exception) { false }

    /** Fabricantes cujos serviços de acessibilidade são do próprio sistema. */
    private val TRUSTED_PREFIXES = listOf("com.samsung.", "com.sec.", "com.google.android.", "com.android.")

    /** Pacotes com serviço de acessibilidade ligado (texto bruto de Settings.Secure). */
    fun parseAccessibility(raw: String?): List<String> =
        raw.orEmpty().split(':').mapNotNull { it.substringBefore('/').trim().takeIf(String::isNotEmpty) }.distinct()

    fun accessibilityApps(c: Context): List<App> {
        val raw = try { Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) } catch (_: Exception) { null }
        return parseAccessibility(raw)
            .filter { it != c.packageName && !isSystem(c, it) && TRUSTED_PREFIXES.none(it::startsWith) }
            .map { App(it, label(c, it)) }
    }

    @Suppress("DEPRECATION")
    fun overlayApps(c: Context): List<App> {
        val pm = c.packageManager
        val ops = c.getSystemService(AppOpsManager::class.java)
        return pm.getInstalledPackages(PackageManager.GET_PERMISSIONS).filter { pi ->
            val ai = pi.applicationInfo ?: return@filter false
            pi.packageName != c.packageName &&
                ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0 &&
                pi.requestedPermissions?.contains("android.permission.SYSTEM_ALERT_WINDOW") == true &&
                try {
                    ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, ai.uid, pi.packageName) == AppOpsManager.MODE_ALLOWED
                } catch (_: Exception) { false }
        }.map { App(it.packageName, label(c, it.packageName)) }
    }

    fun remoteAccessApps(c: Context): List<App> = Banks.REMOTE_ACCESS.keys.filter {
        try { c.packageManager.getPackageInfo(it, 0); true } catch (_: Exception) { false }
    }.map { App(it, Banks.name(it)) }

    /** Espelhamento (Smart View/Chromecast) ou tela transmitida: há uma tela de apresentação além da do celular. */
    fun screenShared(c: Context): Boolean = try {
        val dm = c.getSystemService(DisplayManager::class.java)
        dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).any { it.displayId != Display.DEFAULT_DISPLAY } ||
            dm.displays.any { it.displayId != Display.DEFAULT_DISPLAY && it.flags and Display.FLAG_PRESENTATION != 0 }
    } catch (_: Exception) { false }

    /** Ligação telefônica ou de app (WhatsApp, Telegram...) em andamento. Não precisa de permissão. */
    fun inCall(c: Context): Boolean = try {
        val m = c.getSystemService(AudioManager::class.java).mode
        m == AudioManager.MODE_IN_CALL || m == AudioManager.MODE_IN_COMMUNICATION ||
            (android.os.Build.VERSION.SDK_INT >= 33 && m == AudioManager.MODE_CALL_REDIRECT)
    } catch (_: Exception) { false }

    fun check(c: Context, includeOverlays: Boolean = true): Report = Report(
        accessibility = accessibilityApps(c),
        overlays = if (includeOverlays) overlayApps(c) else emptyList(),
        remoteAccess = remoteAccessApps(c),
        screenShared = screenShared(c),
        inCall = inCall(c),
    )
}

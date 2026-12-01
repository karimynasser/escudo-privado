package br.escudo.privado.security

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import br.escudo.privado.data.EventLog
import rikka.shizuku.Shizuku

/**
 * Ações administrativas SEM sair do app, via Shizuku (privilégio de "shell", sem root):
 * revogar permissões, bloquear instalação de apps, desativar/forçar parada de apps,
 * configurar o DNS privado e desligar a depuração por Wi-Fi.
 *
 * Por que Shizuku: o Android não deixa nenhum app comum (nem administrador do dispositivo)
 * mexer nas permissões de outros apps. O Shizuku é ativado pelo próprio usuário via
 * "Depuração por Wi-Fi" e dá ao Escudo os mesmos poderes de um comando ADB.
 */
object AdminShell {
    const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
    const val REQUEST_CODE = 4242

    private val SAFE = Regex("^[A-Za-z0-9._]+$")
    private val SAFE_HOST = Regex("^[A-Za-z0-9.-]+$")

    enum class State { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

    fun installed(c: Context) = try { c.packageManager.getPackageInfo(SHIZUKU_PKG, 0); true } catch (_: Exception) { false }

    fun state(c: Context): State = when {
        !installed(c) -> State.NOT_INSTALLED
        !(try { Shizuku.pingBinder() } catch (_: Throwable) { false }) -> State.NOT_RUNNING
        (try { Shizuku.checkSelfPermission() } catch (_: Throwable) { -1 }) != PackageManager.PERMISSION_GRANTED -> State.NO_PERMISSION
        else -> State.READY
    }

    fun ready(c: Context) = state(c) == State.READY

    fun requestPermission() {
        try { Shizuku.requestPermission(REQUEST_CODE) } catch (_: Throwable) {}
    }

    data class Out(val code: Int, val text: String) { val ok get() = code == 0 }

    /** Executa um comando como "shell" via Shizuku. Rodar fora da thread principal. */
    fun exec(cmd: String): Out = try {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        )
        m.isAccessible = true
        val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val out = p.inputStream.bufferedReader().use { it.readText() } + p.errorStream.bufferedReader().use { it.readText() }
        Out(p.waitFor(), out.trim())
    } catch (e: Throwable) {
        Out(-1, "Falha ao executar: ${e.cause?.message ?: e.message}")
    }

    private fun check(vararg v: String) = v.forEach { require(SAFE.matches(it)) { "valor inválido" } }

    private fun logged(c: Context, what: String, pkg: String?, o: Out): Out {
        EventLog.add(c, EventLog.PERM, (if (o.ok) "" else "FALHOU: ") + what + if (o.ok) "" else " (${o.text.take(120)})", pkg)
        return o
    }

    fun revoke(c: Context, pkg: String, perm: String): Out {
        check(pkg, perm)
        return logged(c, "Permissão removida pelo Escudo: $perm de ${label(c, pkg)}", pkg, exec("pm revoke $pkg $perm"))
    }

    /** Revoga todas as permissões concedidas de um grupo (ex.: "Câmera") para o app. */
    @Suppress("DEPRECATION")
    fun revokeGroup(c: Context, pkg: String, groupName: String): Out {
        val g = PermissionAudit.GROUPS.firstOrNull { it.name == groupName } ?: return Out(-1, "grupo desconhecido")
        val pi = c.packageManager.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS)
        val req = pi.requestedPermissions ?: return Out(0, "")
        val flags = pi.requestedPermissionsFlags ?: return Out(0, "")
        var last = Out(0, "")
        req.forEachIndexed { i, p ->
            if (p in g.perms && flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0) {
                check(pkg, p)
                val o = exec("pm revoke $pkg $p")
                if (!o.ok) last = o
            }
        }
        return logged(c, "Acesso a $groupName removido de ${label(c, pkg)}", pkg, last)
    }

    fun denyInstallUnknown(c: Context, pkg: String): Out {
        check(pkg)
        return logged(c, "${label(c, pkg)} não pode mais instalar apps", pkg, exec("appops set $pkg REQUEST_INSTALL_PACKAGES deny"))
    }

    fun forceStop(c: Context, pkg: String): Out {
        check(pkg)
        return logged(c, "${label(c, pkg)} foi forçado a parar", pkg, exec("am force-stop $pkg"))
    }

    fun disable(c: Context, pkg: String): Out {
        check(pkg)
        exec("am force-stop $pkg")
        return logged(c, "${label(c, pkg)} foi DESATIVADO (pode reativar na aba Segurança)", pkg, exec("pm disable-user --user 0 $pkg"))
    }

    fun enable(c: Context, pkg: String): Out {
        check(pkg)
        return logged(c, "${label(c, pkg)} foi reativado", pkg, exec("pm enable $pkg"))
    }

    fun blockBackground(c: Context, pkg: String): Out {
        check(pkg)
        return logged(c, "${label(c, pkg)} bloqueado em segundo plano", pkg, exec("appops set $pkg RUN_ANY_IN_BACKGROUND ignore"))
    }

    fun setPrivateDns(c: Context, host: String): Out {
        require(SAFE_HOST.matches(host))
        return logged(c, "DNS privado configurado: $host", null,
            exec("settings put global private_dns_specifier $host && settings put global private_dns_mode hostname"))
    }

    fun disableWifiAdb(c: Context): Out =
        logged(c, "Depuração por Wi-Fi desligada", null, exec("settings put global adb_wifi_enabled 0"))

    @Suppress("DEPRECATION")
    fun disabledApps(c: Context): List<String> =
        c.packageManager.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
            .filter { !it.enabled && it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM == 0 }
            .map { it.packageName }

    private fun label(c: Context, pkg: String) = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }
}

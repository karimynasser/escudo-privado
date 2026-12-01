package br.escudo.privado.golpe

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.UserManager
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import br.escudo.privado.security.AdminShell
import br.escudo.privado.security.Integrity

/**
 * Vigia mudanças que dão CONTROLE do celular a terceiros e avisa na hora:
 *  - app novo com ACESSIBILIDADE (lê a tela e toca por você);
 *  - novo ADMINISTRADOR do dispositivo;
 *  - PERFIL DE TRABALHO ou gerenciamento empresarial (MDM) criado;
 *  - novo CERTIFICADO de autoridade (permite ler seu HTTPS).
 */
object SystemWatch {

    data class Snapshot(val accessibility: Set<String>, val admins: Set<String>, val profiles: Int, val certs: Set<String>, val owners: String) {
        fun encode() = listOf(accessibility.sorted().joinToString(","), admins.sorted().joinToString(","), profiles.toString(),
            certs.sorted().joinToString(","), owners.replace('|', ' ')).joinToString("|")

        companion object {
            fun decode(s: String): Snapshot? {
                val p = s.split('|'); if (p.size < 5) return null
                fun set(x: String) = x.split(',').filter(String::isNotBlank).toSet()
                return Snapshot(set(p[0]), set(p[1]), p[2].toIntOrNull() ?: 1, set(p[3]), p[4])
            }
        }
    }

    data class Change(val title: String, val detail: String, val pkgs: List<String> = emptyList())

    private fun isSystem(c: Context, pkg: String) = try {
        c.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    } catch (_: Exception) { false }

    private fun label(c: Context, pkg: String) = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    fun take(c: Context): Snapshot {
        val acc = ScreenRisk.accessibilityApps(c).map { it.pkg }.toSet()
        val admins = try {
            c.getSystemService(DevicePolicyManager::class.java).activeAdmins?.map { it.packageName }
                ?.filter { it != c.packageName && !isSystem(c, it) }?.toSet()
        } catch (_: Exception) { null } ?: emptySet()
        val profiles = try { c.getSystemService(UserManager::class.java).userProfiles.size } catch (_: Exception) { 1 }
        val certs = Integrity.userCaCerts().toSet()
        val owners = if (AdminShell.ready(c)) AdminShell.exec("dpm list-owners").text.lines()
            .filter { it.contains("Owner", ignoreCase = true) || it.contains("admin", ignoreCase = true) }.joinToString(" ").take(300)
        else ""
        return Snapshot(acc, admins, profiles, certs, owners)
    }

    /** Pura: o que surgiu entre [old] e [now]. */
    fun diff(old: Snapshot, now: Snapshot, label: (String) -> String = { it }): List<Change> = buildList {
        (now.accessibility - old.accessibility).forEach {
            add(Change("App ganhou ACESSIBILIDADE: ${label(it)}",
                "Esse app agora pode ler tudo na tela (inclusive senhas e códigos) e tocar por você. É assim que funcionam os vírus bancários. Se não foi você, desligue já.", listOf(it)))
        }
        (now.admins - old.admins).forEach {
            add(Change("Novo administrador do dispositivo: ${label(it)}",
                "Administradores podem travar ou apagar o celular. Se você não ativou, remova em Configurações > Segurança > Apps de administração.", listOf(it)))
        }
        if (now.profiles > old.profiles) add(Change("Perfil de trabalho criado",
            "Um perfil gerenciado foi criado neste celular. Quem gerencia esse perfil pode instalar apps e ver dados dele."))
        (now.certs - old.certs).forEach {
            add(Change("Novo certificado instalado: $it",
                "Certificados do usuário permitem que terceiros leiam seu tráfego HTTPS (inclusive de bancos). Remova se não reconhecer."))
        }
        if (now.owners.isNotBlank() && now.owners != old.owners && old.owners.isNotBlank())
            add(Change("Gerenciamento do aparelho mudou", now.owners))
    }

    fun check(c: Context) {
        val gs = GolpeSettings(c)
        val now = take(c)
        val old = gs.str("sys_snapshot")?.let(Snapshot::decode)
        gs.putStr("sys_snapshot", now.encode())
        if (old == null || !gs.systemWatch) return
        diff(old, now) { label(c, it) }.forEach { ch ->
            EventLog.add(c, EventLog.SCAM, "${ch.title}. ${ch.detail}", ch.pkgs.firstOrNull())
            if (ch.pkgs.isNotEmpty() && ch.title.contains("ACESSIBILIDADE"))
                ScamAlertActivity.show(c, ch.title, listOf(ch.detail), ch.pkgs.first(), ch.pkgs)
            else Notifs.alert(c, 2950 + (ch.title.hashCode() and 0x3F), ch.title, ch.detail)
        }
    }
}

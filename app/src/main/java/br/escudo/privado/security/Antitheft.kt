package br.escudo.privado.security

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import br.escudo.privado.data.Intents

/** Checklist antirroubo para Samsung / Android 15. */
object Antitheft {

    data class Item(
        val id: String,
        val title: String,
        val how: String,
        val intents: List<Intent>,
        /** null = não dá para verificar automaticamente (o usuário marca como feito). */
        val auto: ((Context) -> Boolean)? = null,
    )

    private fun installed(c: Context, pkg: String) = try { c.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    val ITEMS = listOf(
        Item("lock", "Bloqueio de tela forte",
            "Use PIN de 6+ dígitos ou senha (padrão de desenho é fácil de espiar).",
            listOf(Intents.securitySettings()),
            { c -> c.getSystemService(KeyguardManager::class.java).isDeviceSecure }),
        Item("timeout", "Tela apaga em até 1 minuto",
            "Configurações > Tela > Tempo limite da tela: 30 s ou 1 min.",
            listOf(Intent(Settings.ACTION_DISPLAY_SETTINGS)),
            { c -> try { Settings.System.getInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT) <= 60_000 } catch (_: Exception) { false } }),
        Item("fmm", "Encontrar meu celular (Samsung) / Encontre meu dispositivo (Google)",
            "Segurança e privacidade > Proteção contra perda > Encontrar meu celular: ative Desbloqueio remoto e Enviar última localização.",
            listOf(Intents.securitySettings()),
            { c -> installed(c, "com.samsung.android.fmm") || installed(c, "com.google.android.apps.adm") }),
        Item("theft", "Proteção contra roubo (Android 15)",
            "Google > Todos os serviços > Proteção contra roubo: ative \"Bloqueio por detecção de roubo\", \"Bloqueio de dispositivo off-line\" e \"Bloqueio remoto\".",
            listOf(Intent("com.google.android.gms.settings.THEFT_PROTECTION_SETTINGS"), Intent(Settings.ACTION_SETTINGS))),
        Item("identity", "Verificação de identidade (One UI 7)",
            "Segurança e privacidade > Proteção contra perda > Verificação de identidade: exige biometria para mudar senhas e configurações sensíveis fora de locais confiáveis.",
            listOf(Intents.securitySettings())),
        Item("netlock", "Bloquear rede e segurança",
            "Segurança e privacidade > Proteção contra perda > Bloquear rede e segurança: impede desligar dados móveis ou ativar modo avião com a tela bloqueada.",
            listOf(Intents.securitySettings())),
        Item("simpin", "PIN do chip",
            "Segurança e privacidade > Outras configurações de segurança > Configurar bloqueio do SIM. Evita que usem seu chip em outro aparelho para receber códigos.",
            listOf(Intents.securitySettings())),
        Item("lockscreen", "Esconder conteúdo das notificações na tela bloqueada",
            "Notificações > Notificações na tela de bloqueio > Ocultar conteúdo. Impede ler códigos SMS sem desbloquear.",
            listOf(Intent(Settings.ACTION_SETTINGS))),
        Item("securefolder", "Pasta Segura",
            "Guarde apps de banco e documentos na Pasta Segura (Segurança e privacidade > Mais configurações de segurança > Pasta Segura).",
            listOf(Intents.securitySettings()),
            { c -> installed(c, "com.samsung.knox.securefolder") && c.packageManager.getLaunchIntentForPackage("com.samsung.knox.securefolder") != null }),
        Item("autoblocker", "Auto Blocker (Samsung)",
            "Segurança e privacidade > Auto Blocker: bloqueia apps de fontes desconhecidas e comandos via cabo USB. (Desligue só para instalar o Escudo e religue.)",
            listOf(Intents.securitySettings())),
    )
}

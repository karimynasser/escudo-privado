package br.escudo.privado.security

import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.location.LocationManager
import android.nfc.NfcAdapter
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import br.escudo.privado.data.Intents
import br.escudo.privado.vpn.VpnChecker
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Validação das opções de privacidade/segurança do aparelho. */
object PrivacyChecks {

    enum class Level { OK, WARN, BAD, INFO }

    data class Check(
        val title: String,
        val level: Level,
        val detail: String,
        val fix: List<Intent> = emptyList(),
    )

    private fun label(c: Context, pkg: String): String = try {
        val pm = c.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    private fun isSystem(c: Context, pkg: String): Boolean = try {
        c.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0
    } catch (_: Exception) { false }

    @SuppressLint("MissingPermission")
    fun run(c: Context): List<Check> {
        val out = mutableListOf<Check>()
        val cr = c.contentResolver

        // 1. Bloqueio de tela
        val km = c.getSystemService(KeyguardManager::class.java)
        out += if (km.isDeviceSecure)
            Check("Bloqueio de tela", Level.OK, "PIN/senha/padrão configurado.")
        else Check("Bloqueio de tela", Level.BAD, "Sem bloqueio seguro! Qualquer pessoa acessa seus dados.",
            listOf(Intents.securitySettings()))

        // 2. Criptografia
        val dpm = c.getSystemService(DevicePolicyManager::class.java)
        val enc = dpm.storageEncryptionStatus
        out += if (enc == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE ||
            enc == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER)
            Check("Criptografia do armazenamento", Level.OK, "Dados criptografados.")
        else Check("Criptografia do armazenamento", Level.WARN, "Criptografia não confirmada.",
            listOf(Intents.securitySettings()))

        // 3. Patch de segurança
        val patch = Build.VERSION.SECURITY_PATCH
        val days = try { ChronoUnit.DAYS.between(LocalDate.parse(patch), LocalDate.now()) } catch (_: Exception) { -1L }
        out += when {
            days < 0 -> Check("Atualização de segurança", Level.INFO, "Patch: $patch")
            days <= 90 -> Check("Atualização de segurança", Level.OK, "Patch de $patch ($days dias).")
            else -> Check("Atualização de segurança", Level.WARN,
                "Patch de $patch ($days dias). Procure atualizações em Configurações > Atualização de software.",
                listOf(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)))
        }

        // 4/5. Desenvolvedor e depuração USB
        val dev = Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        val adb = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1
        out += if (adb) Check("Depuração USB", Level.BAD,
            "Ativada: um computador conectado pode extrair dados. Desative quando não usar.",
            listOf(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)))
        else Check("Depuração USB", Level.OK, "Desativada.")
        out += if (dev) Check("Opções do desenvolvedor", Level.WARN, "Ativadas. Desative se não precisar.",
            listOf(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)))
        else Check("Opções do desenvolvedor", Level.OK, "Desativadas.")

        // 6. VPN e DNS privado
        val net = VpnChecker.localStatus(c)
        out += when {
            net.vpnActive && !net.isOwnShield -> Check("VPN", Level.OK, "VPN ativa.")
            net.isOwnShield -> Check("VPN", Level.WARN, "Só o escudo local está ativo (bloqueia telemetria mas NÃO esconde o IP).",
                listOf(Intents.vpnSettings()))
            else -> Check("VPN", Level.WARN, "Nenhuma VPN ativa. Seu IP e tráfego ficam visíveis para a rede.",
                listOf(Intents.vpnSettings()))
        }
        out += if (net.privateDnsActive)
            Check("DNS privado (criptografado)", Level.OK, "Ativo: ${net.privateDnsServer ?: "automático"}.")
        else Check("DNS privado (criptografado)", Level.WARN,
            "Desligado: a operadora/Wi-Fi vê os sites que você acessa. Configure dns.adguard-dns.com ou dns.quad9.net.",
            listOf(Intents.privateDns(), Intents.wireless()))

        // 7. Localização / Bluetooth / NFC
        val lm = c.getSystemService(LocationManager::class.java)
        out += if (lm.isLocationEnabled)
            Check("Localização", Level.INFO, "Ligada. Desligue quando não usar e revise quais apps têm acesso.",
                listOf(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)))
        else Check("Localização", Level.OK, "Desligada.")

        try {
            val bt = c.getSystemService(BluetoothManager::class.java)?.adapter
            if (bt != null) out += if (bt.isEnabled)
                Check("Bluetooth", Level.INFO, "Ligado. Desligue quando não usar (rastreamento por proximidade).",
                    listOf(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)))
            else Check("Bluetooth", Level.OK, "Desligado.")
        } catch (_: SecurityException) {
        }

        NfcAdapter.getDefaultAdapter(c)?.let { nfc ->
            out += if (nfc.isEnabled) Check("NFC", Level.INFO, "Ligado. Desligue se não usa pagamento por aproximação.",
                listOf(Intent(Settings.ACTION_NFC_SETTINGS)))
            else Check("NFC", Level.OK, "Desligado.")
        }

        // 8. Serviços de acessibilidade (porta de entrada nº 1 de malware Android)
        val am = c.getSystemService(AccessibilityManager::class.java)
        val acc = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .mapNotNull { it.resolveInfo?.serviceInfo?.packageName }.distinct()
            .filter { !isSystem(c, it) }
        out += if (acc.isEmpty()) Check("Acessibilidade", Level.OK, "Nenhum app de terceiros controla a tela.")
        else Check("Acessibilidade", Level.WARN,
            "Apps que podem ler a tela e agir por você: ${acc.joinToString { label(c, it) }}. Mantenha só os que reconhece.",
            listOf(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)))

        // 9. Acesso às notificações
        val listeners = NotificationManagerCompat.getEnabledListenerPackages(c).filter { !isSystem(c, it) && it != c.packageName }

        // Teclados de terceiros (podem registrar tudo o que é digitado)
        val kb = try { DeviceWatch.keyboards(c).filter { !it.trusted } } catch (_: Exception) { emptyList() }
        out += if (kb.isEmpty()) Check("Teclados", Level.OK, "Só teclados da Samsung/Google ativos.")
        else Check("Teclados", Level.WARN,
            "Teclados de terceiros ativos: ${kb.joinToString { it.label }}. Um teclado vê tudo o que você digita, inclusive senhas.",
            listOf(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)))

        // Apps padrão
        val defs = try { DeviceWatch.defaults(c) } catch (_: Exception) { emptyMap() }
        val oddDefaults = defs.filter { (_, p) -> !isSystem(c, p) && !p.startsWith("com.google.") && !p.startsWith("com.samsung.") }
        out += if (oddDefaults.isEmpty()) Check("Apps padrão", Level.OK,
            defs.entries.joinToString(" • ") { "${it.key}: ${label(c, it.value)}" }.ifBlank { "Padrões do sistema." })
        else Check("Apps padrão", Level.WARN,
            "Apps de terceiros como padrão: ${oddDefaults.entries.joinToString { "${it.key} = ${label(c, it.value)}" }}. Confirme se foi você que escolheu.",
            listOf(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)))
        out += if (listeners.isEmpty()) Check("Acesso às notificações", Level.OK, "Nenhum app de terceiros lê suas notificações.")
        else Check("Acesso às notificações", Level.WARN,
            "Leem todas as notificações (inclusive códigos): ${listeners.joinToString { label(c, it) }}.",
            listOf(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)))

        // 10. Administradores do dispositivo
        val admins = dpm.activeAdmins?.map { it.packageName }?.filter { !isSystem(c, it) && it != c.packageName } ?: emptyList()
        out += if (admins.isEmpty()) Check("Administradores do dispositivo", Level.OK, "Nenhum app de terceiros.")
        else Check("Administradores do dispositivo", Level.WARN, "Apps administradores: ${admins.joinToString { label(c, it) }}.",
            listOf(Intents.securitySettings()))

        // 11. Telemetria / anúncios (não legível por apps comuns — atalhos)
        out += Check("ID de publicidade (Google)", Level.INFO,
            "Exclua o ID de publicidade para dificultar o rastreamento entre apps.",
            listOf(Intents.adsSettings(), Intents.privacySettings()))
        out += Check("Diagnóstico e personalização (Samsung)", Level.INFO,
            "Em Segurança e privacidade > Mais configurações de privacidade: desligue \"Enviar dados de diagnóstico\", \"Serviço de personalização\" e marketing.",
            listOf(Intents.privacySettings()))
        out += Check("Painel de privacidade", Level.INFO,
            "Veja o histórico do sistema de uso de câmera, microfone e localização nas últimas 24h.",
            listOf(Intents.privacyDashboard(), Intents.privacySettings()))
        return out
    }
}

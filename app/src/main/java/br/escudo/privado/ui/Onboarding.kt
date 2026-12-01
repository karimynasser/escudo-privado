package br.escudo.privado.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.VpnService
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import br.escudo.privado.data.Intents
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import br.escudo.privado.security.AdminReceiver
import br.escudo.privado.security.AdminShell
import br.escudo.privado.service.GuardService
import br.escudo.privado.update.Updater
import br.escudo.privado.wellbeing.UsageHelper

/** Assistente de primeiro uso: configura tudo em ~2 minutos. */
@Composable
fun Onboarding(onFinish: () -> Unit) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val resume = rememberResumeTick()
    var step by remember { mutableIntStateOf(0) }
    var tick by remember { mutableIntStateOf(0) }

    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val loc = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val vpn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) { Prefs(ctx).vpnConsented = true; tick++ }
    }

    data class Step(val title: String, val text: String, val done: () -> Boolean, val action: String?, val run: () -> Unit, val optional: Boolean = false)

    val steps = remember {
        listOf(
            Step("Bem-vindo ao Escudo Privado",
                "Vamos configurar VPN, antivírus, bloqueio de telemetria, relatório de câmera/microfone e bem-estar digital. Tudo fica no seu aparelho — nada é enviado para servidores.",
                { true }, null, {}),
            Step("Notificações",
                "Para avisar quando a VPN cair, um app suspeito for instalado ou a câmera/microfone forem usados em segundo plano.",
                { Notifs.canNotify(ctx) }, "Permitir", { notif.launch(Manifest.permission.POST_NOTIFICATIONS) }),
            Step("Acesso aos dados de uso",
                "Necessário para o tempo de tela e para saber qual app estava aberto quando a câmera/microfone foram usados. Procure \"Escudo Privado\" e ative.",
                { UsageHelper.hasAccess(ctx) }, "Abrir configuração", { Intents.open(ctx, Intents.usageAccess()) }),
            Step("Não deixar a Samsung desligar o app",
                "O One UI coloca apps para \"dormir\" e isso desligaria a proteção. Permita rodar sem restrição de bateria. Depois, em Bateria > Limites de uso em 2º plano > Apps que nunca dormem, adicione o Escudo Privado.",
                { Intents.isBatteryExempt(ctx) }, "Permitir", {
                    Intents.open(ctx, Intents.batteryExemption(ctx.packageName), Intents.batteryList())
                }),
            Step("Autorizar a VPN local",
                "Usada pelo kill switch, pelo botão de pânico, pelo firewall e pelo filtro de telemetria. Nenhum tráfego sai do aparelho por ela.",
                { Prefs(ctx).vpnConsented }, "Autorizar", {
                    // Chamado só por toque do usuário. Se outra VPN estiver ativa, o Android
                    // pede confirmação e ela é desconectada.
                    val i = VpnService.prepare(ctx)
                    if (i != null) vpn.launch(i) else Prefs(ctx).vpnConsented = true
                }),
            Step("Localização (opcional)",
                "Permite ver o nome da rede Wi-Fi (alerta de redes inseguras) e registrar quando o GPS é ligado.",
                { ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED },
                "Permitir", { loc.launch(Manifest.permission.ACCESS_FINE_LOCATION) }, optional = true),
            Step("Tela de bloqueio (opcional)",
                "Permite mostrar a tela \"Tempo esgotado\" / modo Foco por cima de apps bloqueados.",
                { Settings.canDrawOverlays(ctx) }, "Permitir", { Intents.open(ctx, Intents.overlay(ctx.packageName)) }, optional = true),
            Step("Ligar a proteção contínua",
                "Antivírus em tempo real, kill switch, registro de câmera/microfone/GPS, alertas de Wi-Fi, limites e relatórios.",
                { GuardService.running }, "Ligar agora", { GuardService.start(ctx) }),
            Step("Antigolpe em mensagens (recomendado)",
                "Analisa os links que chegam por SMS, WhatsApp, Telegram e e-mail e avisa na hora se forem golpe. Na tela que abrir, ative \"Escudo Antigolpe\". O texto das mensagens não é guardado.",
                { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) },
                "Ativar", { Intents.open(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, optional = true),
            Step("Administrador do dispositivo (recomendado)",
                "Registra tentativas erradas de desbloqueio (alerta de intruso) e permite que o botão de pânico trave a tela. Não dá acesso aos seus dados.",
                { AdminReceiver.isActive(ctx) }, "Ativar", { Intents.open(ctx, AdminReceiver.activationIntent(ctx)) }, optional = true),
            Step("Modo administrador avançado (opcional)",
                "Com o app gratuito Shizuku, o Escudo remove permissões de apps, desativa apps suspeitos e configura o DNS privado sem você sair do app (sem root). " +
                    "Para iniciar: Opções do desenvolvedor > Depuração por Wi-Fi > no Shizuku, \"Parear\" e \"Iniciar\". Pode deixar para depois na aba Segurança > Admin.",
                { AdminShell.ready(ctx) }, "Configurar", {
                    when (AdminShell.state(ctx)) {
                        AdminShell.State.NOT_INSTALLED -> Intents.open(ctx,
                            Intents.url("market://details?id=${AdminShell.SHIZUKU_PKG}"),
                            Intents.url("https://play.google.com/store/apps/details?id=${AdminShell.SHIZUKU_PKG}"))
                        AdminShell.State.NOT_RUNNING -> Intents.open(ctx, ctx.packageManager.getLaunchIntentForPackage(AdminShell.SHIZUKU_PKG))
                        AdminShell.State.NO_PERMISSION -> AdminShell.requestPermission()
                        AdminShell.State.READY -> {}
                    }
                }, optional = true),
            Step("Atualizações automáticas",
                "O Escudo verifica 1x por dia se há versão nova no GitHub. Permita que ele instale as próprias atualizações: antes de instalar, ele confere se o arquivo foi assinado com a mesma chave.",
                { Updater.canInstall(ctx) }, "Permitir", { Intents.open(ctx, Updater.installPermissionIntent(ctx)) }, optional = true),
            Step("DNS privado (recomendado)",
                "Funciona junto com qualquer VPN e bloqueia rastreadores. Em Configurações > Conexões > Mais configurações de conexão > DNS privado, cole: dns.adguard-dns.com",
                { false }, "Copiar e abrir", {
                    clipboard.setText(AnnotatedString("dns.adguard-dns.com"))
                    Toast.makeText(ctx, "Copiado: dns.adguard-dns.com", Toast.LENGTH_SHORT).show()
                    Intents.open(ctx, Intents.privateDns(), Intents.wireless())
                }, optional = true),
        )
    }

    val s = steps[step]
    val done = remember(step, tick, resume) { s.done() }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp)) {
            LinearProgressIndicator(progress = { (step + 1f) / steps.size }, modifier = Modifier.fillMaxWidth())
            Text("Passo ${step + 1} de ${steps.size}", style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(top = 6.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                Text(s.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text(s.text, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(20.dp))
                if (s.action != null) {
                    if (done) Text("✓ Concluído", color = Green, fontWeight = FontWeight.Bold)
                    else Button(onClick = { s.run(); tick++ }) { Text(s.action) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) TextButton(onClick = { step-- }) { Text("Voltar") }
                Spacer(Modifier.weight(1f))
                if (step < steps.lastIndex) {
                    if (!done && s.action != null) TextButton(onClick = { step++ }) { Text("Pular") }
                    Button(onClick = { step++ }, enabled = done || s.action == null || s.optional) { Text("Próximo") }
                } else {
                    Button(onClick = onFinish) { Text("Concluir") }
                }
            }
        }
    }
}

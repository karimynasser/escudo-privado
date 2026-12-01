package br.escudo.privado.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import br.escudo.privado.BuildConfig
import br.escudo.privado.data.Intents
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs
import br.escudo.privado.security.AdminReceiver
import br.escudo.privado.security.PrivacyChecks
import br.escudo.privado.security.Scanner
import br.escudo.privado.service.GuardService
import br.escudo.privado.update.UpdateChecker
import br.escudo.privado.vpn.ShieldVpnService
import br.escudo.privado.vpn.VpnChecker
import br.escudo.privado.wellbeing.UsageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(onGo: (Tab) -> Unit, onRedoOnboarding: () -> Unit) {
    val ctx = LocalContext.current
    val auth = LocalAuth.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    val startVpn = rememberVpnStarter()
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    var guardOn by remember { mutableStateOf(GuardService.running) }
    var shield by remember { mutableStateOf(ShieldVpnService.mode) }
    var net by remember { mutableStateOf<VpnChecker.Status?>(null) }
    var scan by remember { mutableStateOf<Scanner.Result?>(null) }
    var checks by remember { mutableStateOf<List<PrivacyChecks.Check>>(emptyList()) }
    var today by remember { mutableStateOf<UsageHelper.DayStats?>(null) }
    var canNotify by remember { mutableStateOf(true) }
    var usageOk by remember { mutableStateOf(true) }
    var batteryOk by remember { mutableStateOf(true) }
    var appLock by remember { mutableStateOf(prefs.appLock) }
    var allowShots by remember { mutableStateOf(prefs.allowScreenshots) }
    var repo by remember { mutableStateOf(prefs.updateRepo) }
    var autoUpdate by remember { mutableStateOf(prefs.autoUpdateCheck) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var release by remember { mutableStateOf<UpdateChecker.Release?>(null) }

    LaunchedEffect(resume) {
        canNotify = Notifs.canNotify(ctx)
        usageOk = UsageHelper.hasAccess(ctx)
        batteryOk = Intents.isBatteryExempt(ctx)
        net = withContext(Dispatchers.IO) { VpnChecker.localStatus(ctx) }
        scan = withContext(Dispatchers.IO) { Scanner.load(ctx) }
        checks = withContext(Dispatchers.IO) { PrivacyChecks.run(ctx) }
        today = if (usageOk) withContext(Dispatchers.IO) { UsageHelper.today(ctx) } else null
    }
    LaunchedEffect(Unit) {
        while (true) {
            guardOn = GuardService.running
            shield = ShieldVpnService.mode
            delay(1000)
        }
    }

    val n = net
    val vpnOk = n != null && n.vpnActive && !n.isOwnShield
    val telemetryOk = shield == ShieldVpnService.Mode.FILTER || n?.privateDnsActive == true
    val sc = scan
    val avOk = sc != null && sc.high == 0
    val bad = checks.count { it.level == PrivacyChecks.Level.BAD }
    val warn = checks.count { it.level == PrivacyChecks.Level.WARN }
    val score = listOf(vpnOk, guardOn && batteryOk, telemetryOk, avOk, bad == 0).count { it }
    val primary = MaterialTheme.colorScheme.primary

    fun panic() {
        startVpn(ShieldVpnService.Mode.BLOCK_ALL)
        if (prefs.panicLocksScreen) AdminReceiver.lockNow(ctx)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        // ---------- Hero ----------
        item {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(primary.copy(alpha = 0.22f), MaterialTheme.colorScheme.background)))
                    .padding(top = 20.dp, bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Escudo Privado", style = MaterialTheme.typography.headlineMedium)
                        Text("${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL} • Android ${Build.VERSION.RELEASE}",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Tag("v${BuildConfig.VERSION_NAME}", primary)
                }
                Spacer(Modifier.height(16.dp))
                ScoreRing(score, 5)
                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        shield == ShieldVpnService.Mode.BLOCK_ALL -> "Internet BLOQUEADA (pânico)"
                        guardOn -> "Proteção contínua ativa"
                        else -> "Proteção contínua desligada"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (shield == ShieldVpnService.Mode.BLOCK_ALL) Red else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        // ---------- Ações rápidas ----------
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (shield == ShieldVpnService.Mode.BLOCK_ALL)
                        QuickAction(Icons.Filled.LockOpen, "Liberar internet", Green, true, Modifier.weight(1f)) {
                            auth("Liberar a internet") { ShieldVpnService.stop(ctx) }
                        }
                    else QuickAction(Icons.Filled.Block, "Pânico: cortar internet", Red, false, Modifier.weight(1f)) { panic() }
                    QuickAction(Icons.Filled.Shield, if (guardOn) "Proteção ligada" else "Ligar proteção", Green, guardOn, Modifier.weight(1f)) {
                        if (!guardOn) { GuardService.start(ctx); guardOn = true }
                        else auth("Desligar a proteção contínua") { GuardService.stop(ctx); guardOn = false }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickAction(Icons.Filled.VpnLock, "Testar VPN", primary, vpnOk, Modifier.weight(1f)) { onGo(Tab.NET) }
                    QuickAction(Icons.Filled.Security, "Verificar segurança", MaterialTheme.colorScheme.tertiary, false, Modifier.weight(1f)) { onGo(Tab.AV) }
                }
            }
        }
        // ---------- Status ----------
        item {
            Section("Situação", icon = Icons.Filled.Insights) {
                StatusLine(if (vpnOk) Green else Red, "VPN", if (vpnOk) "Ativa" else "Sem VPN externa ativa")
                StatusLine(if (guardOn && batteryOk) Green else if (guardOn) Amber else Red, "Proteção contínua",
                    when { !guardOn -> "Desligada"; !batteryOk -> "Ligada, mas a Samsung pode suspendê-la (bateria)"; else -> "Monitorando" })
                StatusLine(if (telemetryOk) Green else Amber, "Bloqueio de telemetria",
                    when {
                        shield == ShieldVpnService.Mode.FILTER -> "Filtro DNS local ativo"
                        n?.privateDnsActive == true -> "DNS privado: ${n.privateDnsServer ?: "automático"}"
                        else -> "Inativo"
                    })
                StatusLine(if (avOk) Green else if (sc == null) Amber else Red, "Antivírus",
                    sc?.let { "Última verificação ${fmtDateTime(it.time)} • ${it.high} alto, ${it.medium} médio" } ?: "Nunca verificado")
                StatusLine(if (bad == 0) (if (warn == 0) Green else Amber) else Red, "Configurações de privacidade",
                    "$bad críticos, $warn alertas")
            }
        }
        if (!canNotify || !usageOk || !batteryOk) item {
            Section("Pendências", icon = Icons.Filled.ErrorOutline, tint = Amber) {
                if (!canNotify) SetupRow("Permitir notificações (alertas)") { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
                if (!usageOk) SetupRow("Permitir acesso ao uso (bem-estar e relatório de câmera/microfone)") { Intents.open(ctx, Intents.usageAccess()) }
                if (!batteryOk) SetupRow("Impedir que a Samsung desligue a proteção (bateria)") {
                    Intents.open(ctx, Intents.batteryExemption(ctx.packageName), Intents.batteryList())
                }
            }
        }
        item {
            Section("Hoje", icon = Icons.Filled.Timelapse, tint = MaterialTheme.colorScheme.secondary) {
                val t = today
                if (t == null) Text("Conceda o acesso ao uso para ver o tempo de tela.")
                else {
                    Text(UsageHelper.fmt(t.total), style = MaterialTheme.typography.headlineSmall)
                    Text("de tela • ${t.unlocks} desbloqueios", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row {
                    TextButton(onClick = { onGo(Tab.WELL) }) { Text("Bem-estar") }
                    TextButton(onClick = { onGo(Tab.PRIV) }) { Text("Relatório de acessos") }
                }
            }
        }
        // ---------- Segurança do app ----------
        item {
            Section("Segurança do app", icon = Icons.Filled.Fingerprint) {
                SwitchRow("Bloquear com digital/rosto/PIN", appLock, "Exige autenticação para abrir o app e desligar proteções.") { on ->
                    if (on) { prefs.appLock = true; appLock = true }
                    else auth("Desativar o bloqueio do app") { prefs.appLock = false; appLock = false }
                }
                SwitchRow("Permitir prints do app", allowShots, "Desligado: ninguém consegue gravar ou fotografar as telas do Escudo (vale ao reabrir).") { on ->
                    if (on) auth("Permitir prints") { prefs.allowScreenshots = true; allowShots = true }
                    else { prefs.allowScreenshots = false; allowShots = false }
                }
                Text("Atalhos: blocos \"Pânico\" e \"Antitelemetria\" nas Configurações rápidas e widget na tela inicial.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onRedoOnboarding) { Text("Refazer o assistente de configuração") }
            }
        }
        // ---------- Atualizações ----------
        item {
            Section("Atualizações", icon = Icons.Filled.SystemUpdate) {
                Text("Versão instalada: ${BuildConfig.VERSION_NAME}. Publique novas versões como Release (com o APK anexado) num repositório seu do GitHub.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(repo, { repo = it.trim() }, label = { Text("Repositório (usuario/projeto)") }, singleLine = true,
                    isError = repo.isNotEmpty() && !UpdateChecker.isValidRepo(repo), modifier = Modifier.fillMaxWidth())
                SwitchRow("Verificar automaticamente (1x por dia)", autoUpdate) { autoUpdate = it; prefs.autoUpdateCheck = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = !checkingUpdate && UpdateChecker.isValidRepo(repo), onClick = {
                        prefs.updateRepo = repo
                        checkingUpdate = true
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { try { Result.success(UpdateChecker.check(ctx, false)) } catch (e: Exception) { Result.failure(e) } }
                            checkingUpdate = false
                            r.onSuccess { release = it; if (it == null) Toast.makeText(ctx, "Você já tem a versão mais recente", Toast.LENGTH_SHORT).show() }
                                .onFailure { Toast.makeText(ctx, "Não foi possível verificar: ${it.message}", Toast.LENGTH_LONG).show() }
                        }
                    }) { Text(if (checkingUpdate) "Verificando..." else "Verificar agora") }
                }
                release?.let { r ->
                    Spacer(Modifier.height(8.dp))
                    Text("Nova versão: ${r.version}", fontWeight = FontWeight.Bold, color = Green)
                    if (r.notes.isNotBlank()) Text(r.notes, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { Intents.open(ctx, Intents.url(r.apkUrl ?: r.pageUrl)) }) { Text("Baixar atualização") }
                    Text("O Android só aceita a atualização se ela tiver a mesma assinatura (sua chave) — APKs falsificados são recusados.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SetupRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Dot(Amber)
        Spacer(Modifier.width(10.dp))
        Text(text, Modifier.weight(1f))
        Text("Resolver", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    }
}

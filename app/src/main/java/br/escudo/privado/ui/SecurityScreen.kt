package br.escudo.privado.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.Tab as M3Tab
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Intents
import br.escudo.privado.data.Prefs
import br.escudo.privado.security.*
import br.escudo.privado.service.GuardService
import br.escudo.privado.vpn.ListUpdateWorker
import br.escudo.privado.wellbeing.UsageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SecurityScreen() {
    var sub by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Antivírus", "Banco seguro", "Golpes", "Coação e roubo", "Antirroubo", "Ferramentas", "Integridade", "Admin")
    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = sub, edgePadding = 8.dp, containerColor = MaterialTheme.colorScheme.background) {
            tabs.forEachIndexed { i, t -> M3Tab(selected = sub == i, onClick = { sub = i }, text = { Text(t) }) }
        }
        when (sub) {
            0 -> AntivirusTab()
            1 -> GolpeList { item { br.escudo.privado.golpe.BankGuardSection() }; item { br.escudo.privado.golpe.QrSection() }; item { br.escudo.privado.golpe.SystemWatchSection() } }
            2 -> ScamTab()
            3 -> GolpeList {
                item { br.escudo.privado.golpe.DuressSection() }; item { br.escudo.privado.golpe.TravelSection() }
                item { br.escudo.privado.golpe.AutoLockSection() }; item { br.escudo.privado.golpe.TrackerSection() }
            }
            4 -> AntitheftTab()
            5 -> GolpeList {
                item { br.escudo.privado.golpe.CellSection() }; item { br.escudo.privado.golpe.WifiCleanupSection() }
                item { br.escudo.privado.golpe.PasswordSection() }; item { br.escudo.privado.golpe.HygieneSection() }
                item { br.escudo.privado.golpe.MonthlyReportSection() }; item { br.escudo.privado.golpe.LogIntegritySection() }
            }
            6 -> IntegrityTab()
            else -> AdminTab()
        }
    }
}

@Composable
private fun GolpeList(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) =
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp), content = content)

/** Executa uma ação do Shizuku em segundo plano e mostra o resultado. */
@Composable
private fun rememberShell(): (String, () -> AdminShell.Out) -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember {
        { okMsg: String, action: () -> AdminShell.Out ->
            scope.launch {
                val o = withContext(Dispatchers.IO) { action() }
                Toast.makeText(ctx, if (o.ok) okMsg else "Falhou: ${o.text.take(120)}", Toast.LENGTH_LONG).show()
            }
            Unit
        }
    }
}

// ============================================================ Antivírus
@Composable
private fun AntivirusTab() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    val shell = rememberShell()

    var result by remember { mutableStateOf<Scanner.Result?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var guardOn by remember { mutableStateOf(GuardService.running) }
    var hashes by remember { mutableStateOf(prefs.customHashes) }
    var newHash by remember { mutableStateOf("") }
    var stalkerCount by remember { mutableIntStateOf(0) }
    var stalkerUpdated by remember { mutableLongStateOf(0L) }
    var updating by remember { mutableStateOf(false) }
    var installers by remember { mutableStateOf<List<Integrity.Installer>>(emptyList()) }
    var disabled by remember { mutableStateOf<List<String>>(emptyList()) }
    var shizuku by remember { mutableStateOf(AdminShell.State.NOT_INSTALLED) }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(resume, reload) {
        guardOn = GuardService.running
        shizuku = AdminShell.state(ctx)
        result = withContext(Dispatchers.IO) { Scanner.load(ctx) }
        stalkerCount = withContext(Dispatchers.IO) { Stalkerware.load(ctx).packages.size }
        stalkerUpdated = Stalkerware.lastUpdate(ctx)
        installers = withContext(Dispatchers.IO) { Integrity.installerApps(ctx) }
        disabled = withContext(Dispatchers.IO) { AdminShell.disabledApps(ctx) }
    }

    fun scan(deep: Boolean) {
        scanning = true; progress = 0f
        scope.launch {
            val r = withContext(Dispatchers.IO) { Scanner.scanAll(ctx, deep) { i, n -> progress = i.toFloat() / n } }
            EventLog.add(ctx, EventLog.AV, "Verificação ${if (deep) "profunda" else "rápida"}: ${r.scanned} apps, ${r.high} alto, ${r.medium} médio")
            result = r; scanning = false
        }
    }
    val ready = shizuku == AdminShell.State.READY

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Section("Antivírus", icon = Icons.Filled.BugReport) {
                StatusLine(if (guardOn) Green else Red, "Proteção em tempo real",
                    if (guardOn) "Cada app instalado/atualizado é analisado na hora" else "Desligada — ative a Proteção contínua")
                StatusLine(if (stalkerCount > 0) Green else Amber, "Base antiespionagem",
                    if (stalkerCount > 0) "$stalkerCount apps espiões conhecidos • atualizada ${fmtDateTime(stalkerUpdated)}"
                    else "Ainda não baixada — toque em Atualizar listas")
                val r = result
                StatusLine(Blue, "Última verificação",
                    r?.let { "${fmtDateTime(it.time)} • ${it.scanned} apps • ${it.high} alto, ${it.medium} médio" } ?: "nunca")
                if (!guardOn) TextButton(onClick = { GuardService.start(ctx); guardOn = true }) { Text("Ativar proteção contínua") }
                Spacer(Modifier.height(8.dp))
                if (scanning) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("Analisando... ${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scan(false) }) { Text("Verificar") }
                    OutlinedButton(onClick = { scan(true) }) { Text("Profunda") }
                    OutlinedButton(enabled = !updating, onClick = {
                        updating = true
                        scope.launch {
                            val s = withContext(Dispatchers.IO) { ListUpdateWorker.updateNow(ctx) }
                            updating = false; reload++
                            Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()
                        }
                    }) { Text(if (updating) "..." else "Listas") }
                }
            }
        }
        val findings = result?.findings.orEmpty()
        if (result != null && findings.none { it.score >= 3 }) item {
            Section("Resultado", icon = Icons.Filled.VerifiedUser, tint = Green) {
                Text("Nenhum app suspeito encontrado.", color = Green, fontWeight = FontWeight.Bold)
            }
        }
        items(findings, key = { it.pkg }) { f ->
            val col = when (f.level) { "ALTO" -> Red; "MÉDIO" -> Amber; else -> Blue }
            Section(f.label, icon = Icons.Filled.Warning, tint = col) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(f.pkg)
                    Spacer(Modifier.width(10.dp))
                    Text(f.pkg, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Tag("RISCO ${f.level}", col)
                }
                Spacer(Modifier.height(6.dp))
                f.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                Row {
                    TextButton(onClick = { Intents.open(ctx, Intents.uninstall(f.pkg)) }) { Text("Desinstalar", color = Red) }
                    if (ready) {
                        TextButton(onClick = { shell("App desativado") { AdminShell.disable(ctx, f.pkg) }; reload++ }) { Text("Desativar") }
                        TextButton(onClick = { shell("App parado") { AdminShell.forceStop(ctx, f.pkg) } }) { Text("Parar") }
                    } else TextButton(onClick = { Intents.open(ctx, Intents.appDetails(f.pkg)) }) { Text("Detalhes") }
                }
            }
        }
        if (installers.isNotEmpty()) item {
            Section("Apps que podem instalar outros apps", icon = Icons.Filled.InstallMobile, tint = Amber) {
                Text("Essa permissão é a porta de entrada de muitos vírus. Deixe ativa só no navegador/loja que você usa.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                installers.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                        AppIcon(a.pkg, 28.dp); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.label)
                            Text(when (a.allowed) { true -> "PERMITIDO"; false -> "bloqueado"; null -> "solicita" },
                                style = MaterialTheme.typography.bodySmall, color = if (a.allowed == true) Amber else Green)
                        }
                        if (a.allowed != false) TextButton(onClick = {
                            if (ready) { shell("Instalação bloqueada para ${a.label}") { AdminShell.denyInstallUnknown(ctx, a.pkg) }; reload++ }
                            else Intents.open(ctx, Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${a.pkg}")))
                        }) { Text("Bloquear") }
                    }
                }
            }
        }
        if (disabled.isNotEmpty()) item {
            Section("Apps desativados", icon = Icons.Filled.Block) {
                disabled.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(UsageHelper.label(ctx, p), Modifier.weight(1f))
                        if (ready) TextButton(onClick = { shell("App reativado") { AdminShell.enable(ctx, p) }; reload++ }) { Text("Reativar") }
                    }
                }
            }
        }
        item {
            Section("Lista negra de hashes (SHA-256)", icon = Icons.Filled.Fingerprint) {
                Text("${hashes.size} hashes adicionados por você. Fonte: bazaar.abuse.ch.", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newHash, { newHash = it.trim().lowercase() }, singleLine = true,
                        label = { Text("SHA-256") }, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        if (newHash.length == 64 && newHash.all { it in "0123456789abcdef" }) {
                            hashes = hashes + newHash; prefs.customHashes = hashes; newHash = ""
                        }
                    }) { Text("+") }
                }
            }
        }
    }
}

// ============================================================ Integridade
@Composable
private fun IntegrityTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    val shell = rememberShell()
    var items by remember { mutableStateOf<List<Integrity.Item>>(emptyList()) }
    var dns by remember { mutableStateOf<DnsHijack.Result?>(null) }
    var testing by remember { mutableStateOf(false) }
    LaunchedEffect(resume) { items = withContext(Dispatchers.IO) { Integrity.check(ctx) } }
    val ready = AdminShell.ready(ctx)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            val bad = items.count { it.ok == false }
            Section(if (bad == 0) "Sistema íntegro" else "$bad problema(s) de integridade",
                icon = if (bad == 0) Icons.Filled.VerifiedUser else Icons.Filled.GppBad, tint = if (bad == 0) Green else Red) {
                items.forEach { i ->
                    StatusLine(when (i.ok) { true -> Green; false -> Red; null -> Blue }, i.title, i.detail)
                    if (i.ok == false && i.title.startsWith("Certificados")) TextButton(onClick = {
                        Intents.open(ctx, Intent("com.android.settings.TRUSTED_CREDENTIALS_USER"), Intents.securitySettings())
                    }) { Text("Ver certificados") }
                    if (i.ok == false && i.title.startsWith("Depuração por Wi-Fi")) TextButton(onClick = {
                        if (ready) shell("Depuração por Wi-Fi desligada") { AdminShell.disableWifiAdb(ctx) }
                        else Intents.open(ctx, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                    }) { Text("Desligar") }
                }
            }
        }
        item {
            Section("DNS sequestrado", icon = Icons.Filled.Dns) {
                Text("Verifica se a rede atual está redirecionando sites (bancos, gov.br, WhatsApp) para endereços falsos. Também roda sozinho a cada conexão Wi-Fi.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(enabled = !testing, onClick = {
                    testing = true
                    scope.launch { dns = withContext(Dispatchers.IO) { DnsHijack.run() }; testing = false }
                }) { Text(if (testing) "Testando..." else "Testar agora") }
                dns?.let { r ->
                    Text(when { r.hijacked -> "DNS SEQUESTRADO!"; r.suspicious -> "Respostas suspeitas"; else -> "DNS confiável" },
                        color = when { r.hijacked -> Red; r.suspicious -> Amber; else -> Green }, fontWeight = FontWeight.Bold)
                    r.details.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}

// ============================================================ Golpes
@Composable
private fun ScamTab() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    var url by remember { mutableStateOf("") }
    var linkResult by remember { mutableStateOf<LinkCheck.Result?>(null) }
    var guard by remember { mutableStateOf(prefs.linkGuard) }
    var listenerOn by remember { mutableStateOf(false) }
    var threatCount by remember { mutableIntStateOf(0) }
    var pwd by remember { mutableStateOf("") }
    var pwnResult by remember { mutableStateOf<String?>(null) }
    var checkingPwd by remember { mutableStateOf(false) }
    var events by remember { mutableStateOf<List<EventLog.Entry>>(emptyList()) }

    LaunchedEffect(resume) {
        listenerOn = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
        threatCount = withContext(Dispatchers.IO) { LinkCheck.threats(ctx).size }
        events = withContext(Dispatchers.IO) { EventLog.read(ctx, 3000).filter { it.category == EventLog.SCAM }.take(15) }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Section("Antigolpe em mensagens", icon = Icons.Filled.Sms) {
                Text("Analisa links que chegam por SMS, WhatsApp, Telegram e e-mail e avisa na hora se forem golpe. Tudo no aparelho: o texto das mensagens não é guardado.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SwitchRow("Ativo", guard && listenerOn,
                    if (listenerOn) "$threatCount domínios maliciosos conhecidos" else "Precisa do acesso às notificações") { on ->
                    prefs.linkGuard = on; guard = on
                    if (on && !listenerOn) Intents.open(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                }
                if (!listenerOn) TextButton(onClick = { Intents.open(ctx, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
                    Text("Permitir \"Escudo Antigolpe\"")
                }
            }
        }
        item {
            Section("Verificar um link", icon = Icons.Filled.Link) {
                Text("Cole um link — ou, em qualquer app, toque em Compartilhar > Verificar link.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(url, { url = it.trim() }, label = { Text("https://...") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(enabled = url.isNotBlank(), onClick = {
                    scope.launch { linkResult = withContext(Dispatchers.IO) { LinkCheck.check(ctx, url) } }
                }) { Text("Verificar") }
                linkResult?.let { LinkVerdict(it) }
            }
        }
        item {
            Section("Sua senha já vazou?", icon = Icons.Filled.Password) {
                Text("Consulta a base Have I Been Pwned. Só os 5 primeiros caracteres do código (hash) da senha saem do aparelho — a senha nunca é enviada nem guardada.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(pwd, { pwd = it; pwnResult = null }, label = { Text("Senha") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Button(enabled = pwd.isNotEmpty() && !checkingPwd, onClick = {
                    checkingPwd = true
                    val p = pwd
                    scope.launch {
                        pwnResult = withContext(Dispatchers.IO) {
                            try {
                                val n = Pwned.check(p)
                                if (n > 0) "VAZADA: apareceu $n vezes em vazamentos. Troque em todos os lugares onde usa."
                                else "Não encontrada em vazamentos conhecidos."
                            } catch (e: Exception) { "Não foi possível consultar (${e.javaClass.simpleName})." }
                        }
                        pwd = ""; checkingPwd = false
                    }
                }) { Text(if (checkingPwd) "Consultando..." else "Verificar") }
                pwnResult?.let { Text(it, fontWeight = FontWeight.Bold, color = if (it.startsWith("VAZADA")) Red else Green) }
            }
        }
        if (events.isNotEmpty()) item {
            Section("Golpes detectados", icon = Icons.Filled.Report, tint = Red) {
                events.forEach { e ->
                    Text("${fmtDateTime(e.time)} — ${e.message}", style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 3.dp))
                }
            }
        }
    }
}

@Composable
fun LinkVerdict(r: LinkCheck.Result) {
    val (col, txt) = when (r.verdict) {
        LinkCheck.Verdict.DANGEROUS -> Red to "PERIGOSO — não abra"
        LinkCheck.Verdict.SUSPICIOUS -> Amber to "Suspeito — cuidado"
        LinkCheck.Verdict.SAFE -> Green to "Nenhum problema encontrado"
        LinkCheck.Verdict.UNKNOWN -> Blue to "Sem informações (atualize as listas na aba Antivírus)"
    }
    Spacer(Modifier.height(8.dp))
    Text(r.host, style = MaterialTheme.typography.titleMedium)
    Text(txt, color = col, fontWeight = FontWeight.Bold)
    r.reasons.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
}

// ============================================================ Antirroubo
@Composable
private fun AntitheftTab() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val resume = rememberResumeTick()
    var adminOn by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(prefs.antitheftDone) }
    var simAlerts by remember { mutableStateOf(prefs.simAlerts) }
    var panicLock by remember { mutableStateOf(prefs.panicLocksScreen) }
    var autoStatus by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var lockEvents by remember { mutableStateOf<List<EventLog.Entry>>(emptyList()) }
    var sim by remember { mutableStateOf("") }

    LaunchedEffect(resume) {
        adminOn = AdminReceiver.isActive(ctx)
        autoStatus = withContext(Dispatchers.IO) {
            Antitheft.ITEMS.mapNotNull { i -> i.auto?.let { f -> i.id to (try { f(ctx) } catch (_: Exception) { false }) } }.toMap()
        }
        lockEvents = withContext(Dispatchers.IO) { EventLog.read(ctx, 3000).filter { it.category == EventLog.LOCK || it.category == EventLog.SIM }.take(12) }
        sim = DeviceWatch.simSnapshot(ctx).split('|').let { "${it.getOrElse(2) { "" }} (${it.getOrElse(0) { "" }})" }
    }
    val total = Antitheft.ITEMS.size
    val ok = Antitheft.ITEMS.count { autoStatus[it.id] == true || (it.auto == null && it.id in done) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Section("Alerta de intruso", icon = Icons.Filled.PersonSearch, tint = if (adminOn) Green else Amber) {
                StatusLine(if (adminOn) Green else Amber, "Administrador do dispositivo",
                    if (adminOn) "Ativo: tentativas erradas de desbloqueio são registradas" else "Inativo")
                if (!adminOn) Button(onClick = { Intents.open(ctx, AdminReceiver.activationIntent(ctx)) }) { Text("Ativar administrador") }
                SwitchRow("Pânico também trava a tela", panicLock) { panicLock = it; prefs.panicLocksScreen = it }
                SwitchRow("Alertar troca/remoção do chip", simAlerts, "Chip atual: $sim") { simAlerts = it; prefs.simAlerts = it }
                if (lockEvents.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("Eventos recentes", fontWeight = FontWeight.SemiBold)
                    lockEvents.forEach { Text("${fmtDateTime(it.time)} — ${it.message}", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        item {
            Section("Checklist antirroubo: $ok/$total", icon = Icons.Filled.PhonelinkLock) {
                LinearProgressIndicator(progress = { ok.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            }
        }
        items(Antitheft.ITEMS, key = { it.id }) { i ->
            val isOk = autoStatus[i.id] == true || (i.auto == null && i.id in done)
            Section(i.title, icon = if (isOk) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, tint = if (isOk) Green else Amber) {
                Text(i.how, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { Intents.open(ctx, *i.intents.toTypedArray()) }) { Text("Abrir") }
                    if (i.auto == null) {
                        Spacer(Modifier.weight(1f))
                        Checkbox(checked = i.id in done, onCheckedChange = { c ->
                            done = if (c) done + i.id else done - i.id; prefs.antitheftDone = done
                        })
                        Text("Feito")
                    } else Text(if (isOk) "Verificado automaticamente" else "Pendente", style = MaterialTheme.typography.bodySmall,
                        color = if (isOk) Green else Amber)
                }
            }
        }
    }
}

// ============================================================ Admin
@Composable
private fun AdminTab() {
    val ctx = LocalContext.current
    val auth = LocalAuth.current
    val resume = rememberResumeTick()
    val shell = rememberShell()
    var state by remember { mutableStateOf(AdminShell.State.NOT_INSTALLED) }
    var adminOn by remember { mutableStateOf(false) }
    LaunchedEffect(resume) {
        state = AdminShell.state(ctx)
        adminOn = AdminReceiver.isActive(ctx)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Section("Administrador do dispositivo", icon = Icons.Filled.AdminPanelSettings, tint = if (adminOn) Green else Amber) {
                Text("Permite registrar tentativas de desbloqueio erradas e travar a tela no pânico. " +
                    "Atenção: o Android não deixa um administrador comum mexer nas permissões de outros apps — para isso, use o modo avançado abaixo.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (adminOn) {
                    StatusLine(Green, "Ativo")
                    Row {
                        TextButton(onClick = { AdminReceiver.lockNow(ctx) }) { Text("Travar tela agora") }
                        TextButton(onClick = { auth("Desativar administrador") { AdminReceiver.deactivate(ctx); adminOn = false } }) {
                            Text("Desativar", color = Red)
                        }
                    }
                } else Button(onClick = { Intents.open(ctx, AdminReceiver.activationIntent(ctx)) }) { Text("Ativar administrador") }
            }
        }
        item {
            Section("Modo administrador avançado (Shizuku)", icon = Icons.Filled.Terminal,
                tint = if (state == AdminShell.State.READY) Green else MaterialTheme.colorScheme.primary) {
                Text("Com o Shizuku, o Escudo executa ações de administrador SEM sair do app e sem root: remover permissões de apps, " +
                    "bloquear instalação de apps, desativar apps suspeitos, configurar o DNS privado e desligar a depuração por Wi-Fi.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                StatusLine(if (state == AdminShell.State.NOT_INSTALLED) Red else Green, "1. Instalar o Shizuku (Play Store)")
                StatusLine(if (state == AdminShell.State.NOT_INSTALLED || state == AdminShell.State.NOT_RUNNING) Amber else Green,
                    "2. Iniciar o Shizuku", "Opções do desenvolvedor > Depuração por Wi-Fi ligada > no app Shizuku, \"Parear\" e \"Iniciar\". Repita após reiniciar o celular.")
                StatusLine(if (state == AdminShell.State.READY) Green else Amber, "3. Autorizar o Escudo")
                when (state) {
                    AdminShell.State.NOT_INSTALLED -> Button(onClick = {
                        Intents.open(ctx, Intents.url("market://details?id=${AdminShell.SHIZUKU_PKG}"),
                            Intents.url("https://play.google.com/store/apps/details?id=${AdminShell.SHIZUKU_PKG}"))
                    }) { Text("Instalar Shizuku") }
                    AdminShell.State.NOT_RUNNING -> Button(onClick = {
                        Intents.open(ctx, ctx.packageManager.getLaunchIntentForPackage(AdminShell.SHIZUKU_PKG))
                    }) { Text("Abrir Shizuku") }
                    AdminShell.State.NO_PERMISSION -> Button(onClick = { AdminShell.requestPermission() }) { Text("Autorizar o Escudo") }
                    AdminShell.State.READY -> Text("Pronto! Desligue a depuração por Wi-Fi quando terminar (o Shizuku continua rodando até reiniciar).",
                        color = Green, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (state == AdminShell.State.READY) item {
            Section("Ações rápidas", icon = Icons.Filled.Bolt) {
                Text("Remover permissões: Privacidade > Acessos > toque no app. Desativar apps suspeitos: Segurança > Antivírus.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { shell("DNS privado AdGuard ativado") { AdminShell.setPrivateDns(ctx, "dns.adguard-dns.com") } },
                    modifier = Modifier.fillMaxWidth()) { Text("Ativar DNS privado (AdGuard, bloqueia rastreadores)") }
                OutlinedButton(onClick = { shell("DNS privado Quad9 ativado") { AdminShell.setPrivateDns(ctx, "dns.quad9.net") } },
                    modifier = Modifier.fillMaxWidth()) { Text("Ativar DNS privado (Quad9, bloqueia malware)") }
                OutlinedButton(onClick = { shell("Depuração por Wi-Fi desligada") { AdminShell.disableWifiAdb(ctx) } },
                    modifier = Modifier.fillMaxWidth()) { Text("Desligar depuração por Wi-Fi") }
            }
        }
    }
}

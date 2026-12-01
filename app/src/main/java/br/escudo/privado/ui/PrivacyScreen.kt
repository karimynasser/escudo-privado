@file:OptIn(ExperimentalMaterial3Api::class)

package br.escudo.privado.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material3.Tab as M3Tab
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Intents
import br.escudo.privado.data.Prefs
import br.escudo.privado.reports.Reports
import br.escudo.privado.security.PermissionAudit
import br.escudo.privado.security.PrivacyChecks
import br.escudo.privado.security.Trackers
import br.escudo.privado.vpn.ShieldVpnService
import br.escudo.privado.vpn.TelemetryStats
import br.escudo.privado.wellbeing.UsageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PrivacyScreen() {
    var sub by rememberSaveableInt()
    val tabs = listOf("Verificações", "Relatório", "Acessos", "Telemetria", "Rastreadores", "Registro")
    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = sub, edgePadding = 8.dp) {
            tabs.forEachIndexed { i, t -> M3Tab(selected = sub == i, onClick = { sub = i }, text = { Text(t) }) }
        }
        when (sub) {
            0 -> ChecksTab()
            1 -> ReportTab()
            2 -> AccessTab()
            3 -> TelemetryTab()
            4 -> TrackersTab()
            else -> LogTab()
        }
    }
}

@Composable
private fun rememberSaveableInt(): MutableIntState =
    androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }

// ------------------------------------------------------------------ Verificações
@Composable
private fun ChecksTab() {
    val ctx = LocalContext.current
    val resume = rememberResumeTick()
    var checks by remember { mutableStateOf<List<PrivacyChecks.Check>>(emptyList()) }
    LaunchedEffect(resume) { checks = withContext(Dispatchers.IO) { PrivacyChecks.run(ctx) } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            val ok = checks.count { it.level == PrivacyChecks.Level.OK }
            val probs = checks.count { it.level == PrivacyChecks.Level.BAD || it.level == PrivacyChecks.Level.WARN }
            Text("$ok itens OK • $probs para revisar", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
        }
        items(checks) { c ->
            ElevatedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(levelColor(c.level), 14.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(c.title, fontWeight = FontWeight.SemiBold)
                        Text(c.detail, style = MaterialTheme.typography.bodySmall)
                    }
                    if (c.fix.isNotEmpty()) TextButton(onClick = { Intents.open(ctx, *c.fix.toTypedArray()) }) {
                        Text(if (c.level == PrivacyChecks.Level.OK) "Ver" else "Corrigir")
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Relatório de acessos
@Composable
private fun ReportTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    var days by remember { mutableIntStateOf(7) }
    var report by remember { mutableStateOf<Reports.AccessReport?>(null) }
    var exporting by remember { mutableStateOf(false) }
    LaunchedEffect(days, resume) { report = withContext(Dispatchers.IO) { Reports.accessReport(ctx, days) } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                listOf(1 to "24h", 7 to "7 dias", 30 to "30 dias").forEach { (d, l) ->
                    FilterChip(selected = days == d, onClick = { days = d }, label = { Text(l) })
                }
                Spacer(Modifier.weight(1f))
                TextButton(enabled = !exporting && report != null, onClick = {
                    exporting = true
                    scope.launch {
                        val f = withContext(Dispatchers.IO) {
                            Reports.pdf(ctx, "relatorio_acessos_${Reports.stamp()}", Reports.accessReportLines(ctx, report!!))
                        }
                        exporting = false
                        Reports.share(ctx, f)
                    }
                }) { Text("PDF") }
            }
        }
        val r = report
        if (r == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        else {
            items(r.categories) { c ->
                Section("${c.category}: ${c.count} usos • ${Reports.fmtDur(c.durationMs)}") {
                    if (c.hidden > 0) StatusLine(Red, "${c.hidden} usos SEM app visível", "Em 2º plano ou com a tela apagada — verifique")
                    if (c.night > 0) StatusLine(Amber, "${c.night} usos de madrugada (00h–06h)")
                    if (c.count == 0) Text(
                        if (c.category == EventLog.GPS) "Nenhum registro. (Requer permissão de localização e Proteção contínua.)"
                        else "Nenhum uso registrado no período.",
                        style = MaterialTheme.typography.bodySmall)
                    c.apps.forEach { a ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                            if (a.pkg != null) AppIcon(a.pkg, 28.dp) else Dot(Red, 28.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.label, fontWeight = FontWeight.SemiBold)
                                Text("${a.count}x • ${Reports.fmtDur(a.durationMs)}" +
                                    (if (a.night > 0) " • ${a.night} de madrugada" else ""),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            if (a.pkg != null) TextButton(onClick = { Intents.open(ctx, Intents.appDetails(a.pkg)) }) { Text("Revogar") }
                        }
                    }
                }
            }
            item {
                Section("Outras atividades") {
                    StatusLine(if (r.permissionChanges > 0) Amber else Green, "Mudanças de permissão: ${r.permissionChanges}")
                    StatusLine(if (r.vpnDrops > 0) Red else Green, "Quedas de VPN: ${r.vpnDrops}")
                    StatusLine(if (r.wifiAlerts > 0) Amber else Green, "Alertas de Wi-Fi: ${r.wifiAlerts}")
                    StatusLine(if (r.riskyApps > 0) Red else Green, "Apps suspeitos: ${r.riskyApps}")
                    if (r.telemetryTop.isNotEmpty()) {
                        Text("Mais tentativas de telemetria bloqueadas:", fontWeight = FontWeight.SemiBold)
                        r.telemetryTop.take(5).forEach { (app, n) -> Text("• $app: $n", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            item { Text("Linha do tempo", Modifier.padding(16.dp, 8.dp), style = MaterialTheme.typography.titleMedium) }
            items(r.timeline.take(200)) { e -> LogRow(e) }
        }
    }
}

// ------------------------------------------------------------------ Acessos (permissões)
@Composable
private fun AccessTab() {
    val ctx = LocalContext.current
    val resume = rememberResumeTick()
    var includeSystem by remember { mutableStateOf(false) }
    var group by remember { mutableStateOf<String?>(null) }
    var apps by remember { mutableStateOf<List<PermissionAudit.AppAccess>?>(null) }
    var selected by remember { mutableStateOf<PermissionAudit.AppAccess?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    selected?.let { a ->
        AppPermissionsDialog(a, onDismiss = { selected = null }, onChanged = { reload++ })
    }

    LaunchedEffect(resume, includeSystem, reload) {
        apps = withContext(Dispatchers.IO) {
            PermissionAudit.diffAndLog(ctx)
            PermissionAudit.audit(ctx, includeSystem)
        }
    }
    val shown = apps.orEmpty().filter { group == null || group in it.groups }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(selected = group == null, onClick = { group = null }, label = { Text("Todos") }) }
                items(PermissionAudit.GROUPS) { g ->
                    val n = apps.orEmpty().count { g.name in it.groups }
                    FilterChip(selected = group == g.name, onClick = { group = g.name }, label = { Text("${g.name} ($n)") })
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = includeSystem, onCheckedChange = { includeSystem = it })
                Text("Incluir apps do sistema", Modifier.weight(1f))
                TextButton(onClick = { Intents.open(ctx, Intents.privacyDashboard(), Intents.privacySettings()) }) {
                    Text("Painel do Android")
                }
            }
        }
        if (apps == null) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        items(shown, key = { it.pkg }) { a ->
            Row(
                Modifier.fillMaxWidth().clickable { selected = a }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIcon(a.pkg)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.label + if (a.system) " (sistema)" else "", fontWeight = FontWeight.SemiBold)
                    Text(a.groups.joinToString(" • "), style = MaterialTheme.typography.bodySmall)
                    Text("Último uso: ${fmtDateTime(a.lastUsed)}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Revogar", color = MaterialTheme.colorScheme.primary)
            }
            HorizontalDivider()
        }
    }
}

/** Remove acessos do app SEM sair do Escudo (via Shizuku) ou abre a tela do sistema. */
@Composable
private fun AppPermissionsDialog(a: PermissionAudit.AppAccess, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val auth = LocalAuth.current
    val scope = rememberCoroutineScope()
    val ready = remember { br.escudo.privado.security.AdminShell.ready(ctx) }
    var groups by remember { mutableStateOf(a.groups) }
    var busy by remember { mutableStateOf(false) }

    fun revoke(g: String) {
        busy = true
        scope.launch {
            val o = withContext(Dispatchers.IO) { br.escudo.privado.security.AdminShell.revokeGroup(ctx, a.pkg, g) }
            busy = false
            if (o.ok) { groups = groups - g; onChanged() }
            Toast.makeText(ctx, if (o.ok) "Acesso a $g removido" else "Falhou: ${o.text.take(100)}", Toast.LENGTH_LONG).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AppIcon(a.pkg, 40.dp) },
        title = { Text(a.label) },
        text = {
            Column {
                if (!ready) Text("Para remover sem sair do app, ative o modo administrador avançado (Segurança > Admin). Por enquanto, use as configurações do sistema.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                groups.forEach { g ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        Text(g, Modifier.weight(1f))
                        if (ready) TextButton(enabled = !busy, onClick = { auth("Remover acesso a $g") { revoke(g) } }) {
                            Text("Remover", color = Red)
                        }
                    }
                }
                if (groups.isEmpty()) Text("Nenhum acesso sensível restante.", color = Green)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
        dismissButton = { TextButton(onClick = { Intents.open(ctx, Intents.appDetails(a.pkg)) }) { Text("Abrir no sistema") } },
    )
}

// ------------------------------------------------------------------ Telemetria por app
@Composable
private fun TelemetryTab() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var reload by remember { mutableIntStateOf(0) }
    var stats by remember { mutableStateOf<List<TelemetryStats.AppStat>>(emptyList()) }
    var fw by remember { mutableStateOf(prefs.firewallApps) }
    LaunchedEffect(reload) { stats = withContext(Dispatchers.IO) { TelemetryStats.snapshot(ctx) } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Column(Modifier.padding(16.dp)) {
                Text("Quem tentou enviar telemetria", style = MaterialTheme.typography.titleMedium)
                Text("Tentativas bloqueadas pelo filtro DNS, por app. Requer o filtro de telemetria ligado (aba Rede).",
                    style = MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(onClick = { reload++ }) { Text("Atualizar") }
                    TextButton(onClick = { TelemetryStats.reset(ctx); reload++ }) { Text("Zerar") }
                }
            }
        }
        if (stats.isEmpty()) item { Text("Nada registrado ainda.", Modifier.padding(16.dp)) }
        items(stats, key = { it.app }) { s ->
            val isPkg = !s.app.contains('/') && s.app.contains('.')
            Section("${UsageHelper.label(ctx, s.app)} — ${s.total} bloqueios") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isPkg) AppIcon(s.app, 28.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(s.app, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    if (isPkg) {
                        if (s.app in fw) Tag("SEM INTERNET", Red)
                        else TextButton(onClick = {
                            fw = fw + s.app; prefs.firewallApps = fw
                            if (ShieldVpnService.mode == ShieldVpnService.Mode.FILTER) ShieldVpnService.reloadLists()
                            Toast.makeText(ctx, "Internet bloqueada para ${UsageHelper.label(ctx, s.app)}", Toast.LENGTH_SHORT).show()
                        }) { Text("Cortar internet") }
                    }
                }
                s.domains.take(6).forEach { (d, n) -> Text("• $d ($n)", style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

// ------------------------------------------------------------------ Rastreadores embutidos
@Composable
private fun TrackersTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<Trackers.AppTrackers>?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var running by remember { mutableStateOf(false) }
    var onlyWith by remember { mutableStateOf(true) }
    var includeSystem by remember { mutableStateOf(false) }

    fun scan() {
        running = true; progress = 0f
        scope.launch {
            results = withContext(Dispatchers.IO) { Trackers.scanAll(ctx, includeSystem) { i, n -> progress = i.toFloat() / n } }
            running = false
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            Section("Rastreadores dentro dos apps") {
                Text("Procura SDKs de rastreamento e anúncios (Google, Facebook, AppsFlyer, etc.) no código de cada app — " +
                    "como o Exodus Privacy, mas offline.", style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeSystem, onCheckedChange = { includeSystem = it })
                    Text("Incluir apps do sistema")
                }
                if (running) {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("Analisando... ${(progress * 100).toInt()}% (a primeira vez pode levar alguns minutos)",
                        style = MaterialTheme.typography.bodySmall)
                } else Button(onClick = { scan() }) { Text(if (results == null) "Analisar apps" else "Analisar novamente") }
                results?.let { r ->
                    Spacer(Modifier.height(6.dp))
                    Text("${r.count { it.trackers.isNotEmpty() }} de ${r.size} apps têm rastreadores • " +
                        "${r.sumOf { it.trackers.size }} rastreadores no total", fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = onlyWith, onCheckedChange = { onlyWith = it })
                        Text("Mostrar só apps com rastreadores")
                    }
                }
            }
        }
        val list = results.orEmpty().filter { !onlyWith || it.trackers.isNotEmpty() }
        items(list, key = { it.pkg }) { a ->
            Row(
                Modifier.fillMaxWidth().clickable { Intents.open(ctx, Intents.appDetails(a.pkg)) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIcon(a.pkg)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(a.label, fontWeight = FontWeight.SemiBold)
                    Text(if (a.trackers.isEmpty()) "Nenhum rastreador conhecido" else a.trackers.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall)
                }
                Tag("${a.trackers.size}", when {
                    a.trackers.size >= 5 -> Red
                    a.trackers.isNotEmpty() -> Amber
                    else -> Green
                })
            }
            HorizontalDivider()
        }
    }
}

// ------------------------------------------------------------------ Registro
private fun catColor(e: EventLog.Entry): Color = when (e.category) {
    EventLog.CAM, EventLog.MIC -> if (e.pkg == null && e.durationMs == 0L) Red else Amber
    EventLog.GPS -> Blue
    EventLog.PERM -> Amber
    EventLog.WIFI -> if (e.message.startsWith("ALERTA")) Red else Blue
    EventLog.AV -> if (e.message.startsWith("RISCO")) Red else Green
    EventLog.VPN -> if (e.message.contains("CAIU") || e.message.contains("VAZAMENTO")) Red else Blue
    else -> Blue
}

@Composable
private fun LogRow(e: EventLog.Entry) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tag(e.category, catColor(e))
            Spacer(Modifier.width(8.dp))
            Text(fmtDateTime(e.time), style = MaterialTheme.typography.bodySmall)
        }
        Text(e.message, style = MaterialTheme.typography.bodyMedium)
    }
    HorizontalDivider()
}

@Composable
private fun LogTab() {
    val ctx = LocalContext.current
    val auth = LocalAuth.current
    val resume = rememberResumeTick()
    var entries by remember { mutableStateOf<List<EventLog.Entry>>(emptyList()) }
    var cat by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(resume, reload) { entries = withContext(Dispatchers.IO) { EventLog.read(ctx) } }
    val cats = listOf(EventLog.CAM, EventLog.MIC, EventLog.GPS, EventLog.PERM, EventLog.SCAM, EventLog.LOCK, EventLog.SIM,
        EventLog.VPN, EventLog.WIFI, EventLog.AV, EventLog.NET, EventLog.TIME)
    val shown = entries.filter { cat == null || it.category == cat }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item { FilterChip(selected = cat == null, onClick = { cat = null }, label = { Text("Tudo") }) }
                items(cats) { c -> FilterChip(selected = cat == c, onClick = { cat = c }, label = { Text(c) }) }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${shown.size} eventos • registro criptografado", Modifier.weight(1f))
                TextButton(onClick = { confirm = true }) { Text("Limpar") }
            }
        }
        if (shown.isEmpty()) item {
            Text("Sem eventos ainda. Ative a Proteção contínua para registrar câmera, microfone, GPS, permissões, Wi-Fi e VPN.",
                Modifier.padding(16.dp))
        }
        items(shown) { e -> LogRow(e) }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Apagar registro?") },
        text = { Text("Todos os eventos registrados serão apagados deste aparelho. Isso não pode ser desfeito.") },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                auth("Apagar o registro") { EventLog.clear(ctx); reload++ }
            }) { Text("Apagar") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancelar") } },
    )
}

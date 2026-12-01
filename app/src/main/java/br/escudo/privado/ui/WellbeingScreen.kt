@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package br.escudo.privado.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import br.escudo.privado.data.Intents
import br.escudo.privado.data.Prefs
import br.escudo.privado.reports.Reports
import br.escudo.privado.service.GuardService
import br.escudo.privado.wellbeing.FocusMode
import br.escudo.privado.wellbeing.UsageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun WellbeingScreen() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()

    var hasAccess by remember { mutableStateOf(UsageHelper.hasAccess(ctx)) }
    var today by remember { mutableStateOf<UsageHelper.DayStats?>(null) }
    var week by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    var limits by remember { mutableStateOf(prefs.limits) }
    var editing by remember { mutableStateOf<String?>(null) }
    var overlayOk by remember { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    var modes by remember { mutableStateOf(FocusMode.listFromJson(prefs.focusJson)) }
    var editingMode by remember { mutableStateOf<FocusMode?>(null) }
    var weekly by remember { mutableStateOf(prefs.weeklyReport) }
    var generating by remember { mutableStateOf(false) }

    fun saveModes(l: List<FocusMode>) { modes = l; prefs.focusJson = FocusMode.listToJson(l) }

    LaunchedEffect(resume) {
        hasAccess = UsageHelper.hasAccess(ctx)
        overlayOk = Settings.canDrawOverlays(ctx)
        if (hasAccess) {
            today = withContext(Dispatchers.IO) { UsageHelper.today(ctx) }
            week = withContext(Dispatchers.IO) { UsageHelper.week(ctx) }
        }
    }

    if (!hasAccess) {
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
            Text("Bem-estar digital", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text("Para contabilizar o tempo gasto em cada app, permita \"Acesso aos dados de uso\" para o Escudo Privado. Os dados não saem do aparelho.")
            Spacer(Modifier.height(16.dp))
            Button(onClick = { Intents.open(ctx, Intents.usageAccess()) }) { Text("Conceder acesso") }
        }
        return
    }

    val t = today
    val apps = t?.perApp?.entries?.sortedByDescending { it.value }.orEmpty()
    val max = apps.firstOrNull()?.value ?: 1L

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
        item {
            Section("Hoje") {
                Text(t?.let { UsageHelper.fmt(it.total) } ?: "...", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Text("Desbloqueios: ${t?.unlocks ?: 0} • Apps usados: ${apps.size}")
            }
        }
        if (week.isNotEmpty()) item {
            Section("Últimos 7 dias") {
                val wmax = (week.maxOfOrNull { it.second } ?: 1L).coerceAtLeast(1L)
                Row(Modifier.fillMaxWidth().height(140.dp), horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Bottom) {
                    week.forEachIndexed { i, (day, ms) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                            Text("${ms / 3_600_000}h", style = MaterialTheme.typography.labelSmall)
                            Box(
                                Modifier.width(22.dp)
                                    .height((100f * ms / wmax).coerceAtLeast(2f).dp)
                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                    .background(if (i == week.lastIndex) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                            )
                            Text(day, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                val prev = week.dropLast(1).map { it.second }
                if (prev.isNotEmpty()) Text("Média (6 dias anteriores): ${UsageHelper.fmt(prev.average().toLong())}/dia",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        // ---- Modos Foco / Hora de dormir
        item {
            Section("Modos Foco e Hora de dormir") {
                Text("Bloqueia apps escolhidos em horários definidos (ex.: redes sociais das 23h às 7h).",
                    style = MaterialTheme.typography.bodySmall)
                if (!overlayOk) TextButton(onClick = { Intents.open(ctx, Intents.overlay(ctx.packageName)) }) {
                    Text("Permitir tela de bloqueio (necessário)")
                }
                if (!GuardService.running) Text("Ative a Proteção contínua (Início) para aplicar.", color = Amber,
                    style = MaterialTheme.typography.bodySmall)
                modes.forEach { m ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { editingMode = m }.padding(vertical = 4.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(m.name + if (m.isActiveNow()) "  • ATIVO AGORA" else "", fontWeight = FontWeight.SemiBold)
                            Text("${m.timeText} • ${if (m.days.size == 7) "Todos os dias" else FocusMode.DAY_NAMES.filter { it.first in m.days }.joinToString(", ") { it.second }} • ${m.apps.size} apps",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = m.enabled, onCheckedChange = { on ->
                            saveModes(modes.map { if (it.id == m.id) it.copy(enabled = on) else it })
                        })
                    }
                }
                Row {
                    TextButton(onClick = {
                        editingMode = FocusMode(System.currentTimeMillis(), "Hora de dormir", 23 * 60, 7 * 60,
                            FocusMode.DAY_NAMES.map { it.first }.toSet(), emptySet())
                    }) { Text("+ Hora de dormir") }
                    TextButton(onClick = {
                        editingMode = FocusMode(System.currentTimeMillis(), "Foco", 8 * 60, 12 * 60,
                            FocusMode.DAY_NAMES.take(5).map { it.first }.toSet(), emptySet())
                    }) { Text("+ Foco") }
                }
            }
        }
        // ---- Relatório semanal
        item {
            Section("Relatório semanal") {
                SwitchRow("Notificar todo domingo", weekly, "Tempo de tela vs semana anterior + câmera, microfone, GPS e segurança") {
                    weekly = it; prefs.weeklyReport = it
                }
                Button(enabled = !generating, onClick = {
                    generating = true
                    scope.launch {
                        val f = withContext(Dispatchers.IO) {
                            Reports.pdf(ctx, "relatorio_semanal_${Reports.stamp()}", Reports.weeklyLines(ctx))
                        }
                        generating = false
                        Reports.share(ctx, f)
                    }
                }) { Text(if (generating) "Gerando..." else "Gerar PDF agora") }
            }
        }
        item {
            Section("Limites diários") {
                Text("Toque em um app abaixo para definir um limite. Ao estourar você recebe um alerta" +
                    if (overlayOk) " e uma tela de bloqueio." else ".", style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    Intents.open(ctx, ctx.packageManager.getLaunchIntentForPackage("com.samsung.android.forest"),
                        Intent("android.settings.DIGITAL_WELLBEING_SETTINGS"))
                }) { Text("Abrir Bem-estar digital da Samsung") }
            }
        }
        items(apps, key = { it.key }) { (pkg, ms) ->
            val limit = limits[pkg]
            Row(
                Modifier.fillMaxWidth().clickable { editing = pkg }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIcon(pkg)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(UsageHelper.label(ctx, pkg), Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(UsageHelper.fmt(ms))
                    }
                    val over = limit != null && ms >= limit * 60_000L
                    LinearProgressIndicator(
                        progress = { ms.toFloat() / max },
                        color = if (over) Red else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                    if (limit != null) Text("Limite: ${limit}min" + if (over) " — ESTOURADO" else "",
                        style = MaterialTheme.typography.bodySmall, color = if (over) Red else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    editing?.let { pkg ->
        var text by remember(pkg) { mutableStateOf(limits[pkg]?.toString() ?: "") }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Limite para ${UsageHelper.label(ctx, pkg)}") },
            text = {
                OutlinedTextField(text, { text = it.filter(Char::isDigit).take(4) }, label = { Text("Minutos por dia") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = { prefs.setLimit(pkg, text.toIntOrNull()); limits = prefs.limits; editing = null }) { Text("Salvar") }
            },
            dismissButton = {
                TextButton(onClick = { prefs.setLimit(pkg, null); limits = prefs.limits; editing = null }) { Text("Remover limite") }
            },
        )
    }

    editingMode?.let { m ->
        FocusEditor(m, onDismiss = { editingMode = null }, onDelete = {
            saveModes(modes.filter { it.id != m.id }); editingMode = null
        }) { updated ->
            saveModes(if (modes.any { it.id == updated.id }) modes.map { if (it.id == updated.id) updated else it } else modes + updated)
            editingMode = null
        }
    }
}

@Composable
private fun FocusEditor(m: FocusMode, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (FocusMode) -> Unit) {
    var name by remember { mutableStateOf(m.name) }
    var start by remember { mutableStateOf(FocusMode.fmt(m.startMin)) }
    var end by remember { mutableStateOf(FocusMode.fmt(m.endMin)) }
    var days by remember { mutableStateOf(m.days) }
    var apps by remember { mutableStateOf(m.apps) }
    var picking by remember { mutableStateOf(false) }
    val s = FocusMode.parseTime(start)
    val e = FocusMode.parseTime(end)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Modo") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(30) }, label = { Text("Nome") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(start, { start = it.take(5) }, label = { Text("Início HH:MM") }, singleLine = true,
                        isError = s == null, modifier = Modifier.weight(1f))
                    OutlinedTextField(end, { end = it.take(5) }, label = { Text("Fim HH:MM") }, singleLine = true,
                        isError = e == null, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Text("Dias da semana", style = MaterialTheme.typography.labelLarge)
                // FlowRow quebra a linha: os 7 dias sempre aparecem (antes ficavam cortados no diálogo).
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    FocusMode.DAY_NAMES.forEach { (d, label) ->
                        FilterChip(selected = d in days, onClick = { days = if (d in days) days - d else days + d },
                            label = { Text(label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { days = FocusMode.DAY_NAMES.map { it.first }.toSet() }) { Text("Todos") }
                    TextButton(onClick = { days = FocusMode.DAY_NAMES.take(5).map { it.first }.toSet() }) { Text("Seg–Sex") }
                    TextButton(onClick = { days = FocusMode.DAY_NAMES.drop(5).map { it.first }.toSet() }) { Text("Fim de semana") }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = { picking = true }) { Text("Apps bloqueados (${apps.size})") }
            }
        },
        confirmButton = {
            TextButton(enabled = s != null && e != null && apps.isNotEmpty() && days.isNotEmpty(), onClick = {
                onSave(m.copy(name = name.ifBlank { "Foco" }, startMin = s!!, endMin = e!!, days = days, apps = apps))
            }) { Text("Salvar") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete) { Text("Excluir", color = Red) }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    )
    if (picking) AppPickerDialog("Apps bloqueados neste modo", apps, onDismiss = { picking = false }) {
        apps = it; picking = false
    }
}

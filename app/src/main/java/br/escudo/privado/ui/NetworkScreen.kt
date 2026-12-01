package br.escudo.privado.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Intents
import br.escudo.privado.data.Prefs
import br.escudo.privado.vpn.Blocklist
import br.escudo.privado.vpn.LeakTest
import br.escudo.privado.vpn.ListUpdateWorker
import br.escudo.privado.vpn.ShieldVpnService
import br.escudo.privado.vpn.VpnChecker
import br.escudo.privado.wellbeing.DataUsage
import br.escudo.privado.wellbeing.UsageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun NetworkScreen() {
    val ctx = LocalContext.current
    val auth = LocalAuth.current
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val startVpn = rememberVpnStarter()
    val resume = rememberResumeTick()
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    var status by remember { mutableStateOf<VpnChecker.Status?>(null) }
    var testing by remember { mutableStateOf(false) }
    var leak by remember { mutableStateOf<LeakTest.Result?>(null) }
    var leakTesting by remember { mutableStateOf(false) }
    var shield by remember { mutableStateOf(ShieldVpnService.mode) }
    var blocked by remember { mutableLongStateOf(0L) }
    var allowed by remember { mutableLongStateOf(0L) }
    var fwCount by remember { mutableLongStateOf(0L) }
    var recent by remember { mutableStateOf<List<String>>(emptyList()) }
    var killSwitch by remember { mutableStateOf(prefs.killSwitch) }
    var autoCheck by remember { mutableStateOf(prefs.autoVpnCheck) }
    var doh by remember { mutableStateOf(prefs.useDoh) }
    var disabled by remember { mutableStateOf(prefs.disabledCategories) }
    var remote by remember { mutableStateOf(prefs.remoteLists) }
    var custom by remember { mutableStateOf(prefs.customDomains) }
    var firewall by remember { mutableStateOf(prefs.firewallApps) }
    var trusted by remember { mutableStateOf(prefs.trustedWifi) }
    var wifiAlerts by remember { mutableStateOf(prefs.wifiAlerts) }
    var newDomain by remember { mutableStateOf("") }
    var vpnAuthorized by remember { mutableStateOf(true) }
    var picking by remember { mutableStateOf(false) }
    var updating by remember { mutableStateOf(false) }
    var listsUpdated by remember { mutableLongStateOf(prefs.listsUpdated) }
    var ssid by remember { mutableStateOf<String?>(null) }
    var hasLoc by remember { mutableStateOf(false) }

    fun test() {
        testing = true
        scope.launch {
            val s = VpnChecker.fullCheck(ctx)
            status = s
            testing = false
            EventLog.add(ctx, EventLog.VPN,
                "Teste: VPN ${if (s.vpnActive) "ativa" else "inativa"}, IP ${s.publicIp ?: "?"} ${s.org ?: ""}" +
                    if (s.leak) " — VAZAMENTO SUSPEITO" else "")
        }
    }

    fun leakTest() {
        leakTesting = true
        scope.launch {
            val r = LeakTest.run()
            leak = r
            leakTesting = false
            EventLog.add(ctx, EventLog.VPN, "Teste de vazamento de DNS: ${r.conclusion ?: r.error ?: "?"} (${r.dns.size} servidores DNS)")
        }
    }

    fun applyFilterChanges() {
        if (ShieldVpnService.mode == ShieldVpnService.Mode.FILTER) ShieldVpnService.reloadLists()
    }

    @Suppress("DEPRECATION")
    fun readWifi() {
        hasLoc = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        ssid = try {
            ctx.getSystemService(WifiManager::class.java).connectionInfo?.ssid?.trim('"')
                ?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        } catch (_: Exception) { null }
    }

    LaunchedEffect(resume) {
        vpnAuthorized = prefs.vpnConsented // nunca chamar VpnService.prepare() só para verificar
        status = withContext(Dispatchers.IO) { VpnChecker.localStatus(ctx) }
        readWifi()
    }
    LaunchedEffect(Unit) {
        while (true) {
            shield = ShieldVpnService.mode
            blocked = ShieldVpnService.blocked.get()
            allowed = ShieldVpnService.allowed.get()
            fwCount = ShieldVpnService.firewalled.get()
            recent = ShieldVpnService.recentBlocked.take(25).map {
                val p = it.split('|', limit = 3)
                if (p.size == 3) "${UsageHelper.label(ctx, p[1])} → ${p[2]}" else it
            }
            delay(1500)
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 12.dp)) {
        // ------- Validação da VPN -------
        item {
            Section("Validação da VPN") {
                val s = status
                if (s != null) {
                    StatusLine(if (s.vpnActive && !s.isOwnShield) Green else Red, "VPN",
                        when {
                            s.isOwnShield -> "Só o escudo local está ativo — ele NÃO esconde seu IP"
                            s.vpnActive -> "Conectada"
                            else -> "Nenhuma VPN conectada"
                        })
                    if (s.vpnActive && !s.isOwnShield) StatusLine(if (s.defaultViaVpn) Green else Red, "Rota padrão",
                        if (s.defaultViaVpn) "Todo o tráfego passa pela VPN" else "Tráfego saindo FORA da VPN (split tunnel/vazamento)")
                    StatusLine(Blue, "Rede física", s.underlying)
                    StatusLine(if (s.privateDnsActive) Green else Amber, "DNS",
                        (if (s.privateDnsActive) "Criptografado (${s.privateDnsServer ?: "auto"}) • " else "Sem DNS privado • ") +
                            s.dnsServers.joinToString().ifBlank { "—" })
                    if (s.publicIp != null) StatusLine(Blue, "IP público: ${s.publicIp}", listOfNotNull(s.country, s.org).joinToString(" • "))
                    s.ipError?.let { StatusLine(Amber, "Teste de IP", it) }
                    if (s.publicIp != null) {
                        Spacer(Modifier.height(6.dp))
                        when {
                            s.leak -> Text("⚠ VAZAMENTO: seu IP real está visível apesar da VPN.", color = Red, fontWeight = FontWeight.Bold)
                            s.protectedOk && s.baselineIp != null -> Text("✓ Protegido: o IP visto pela internet é diferente do seu IP real.", color = Green, fontWeight = FontWeight.Bold)
                            s.protectedOk -> Text("VPN ativa. Salve seu IP real (com a VPN desligada) para detectar vazamentos.", color = Amber)
                        }
                    }
                    Text("IP real salvo: ${s.baselineIp ?: "nenhum"}", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { test() }, enabled = !testing) { Text(if (testing) "Testando..." else "Testar IP") }
                    OutlinedButton(onClick = { leakTest() }, enabled = !leakTesting) {
                        Text(if (leakTesting) "Testando..." else "Vazamento DNS")
                    }
                }
                val s2 = status
                if (s2?.publicIp != null && !s2.vpnActive) {
                    TextButton(onClick = {
                        prefs.baselineIp = s2.publicIp
                        status = s2.copy(baselineIp = s2.publicIp)
                        Toast.makeText(ctx, "IP real salvo", Toast.LENGTH_SHORT).show()
                    }) { Text("Salvar ${s2.publicIp} como meu IP real (sem VPN)") }
                }
                leak?.let { r ->
                    Spacer(Modifier.height(8.dp))
                    if (r.error != null) Text(r.error, color = Amber)
                    else {
                        Text(r.conclusion ?: "", color = if (r.leaking) Red else Green, fontWeight = FontWeight.Bold)
                        r.ips.forEach { Text("IP visto: ${it.ip} • ${it.country} • ${it.asn}", style = MaterialTheme.typography.bodySmall) }
                        r.dns.forEach { Text("DNS usado: ${it.ip} • ${it.country} • ${it.asn}", style = MaterialTheme.typography.bodySmall) }
                        Text("Se aparecer o nome da sua operadora (Vivo, Claro, TIM...) nos DNS com a VPN ligada, há vazamento.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                SwitchRow("Verificar automaticamente", autoCheck, "A cada 30 min e ao conectar a VPN; avisa se houver vazamento") {
                    autoCheck = it; prefs.autoVpnCheck = it
                }
            }
        }
        // ------- Kill switch -------
        item {
            Section("Impedir conexão sem VPN (kill switch)") {
                SwitchRow("Se a VPN cair, bloquear toda a internet", killSwitch, "Requer a Proteção contínua ligada") { on ->
                    if (on) { killSwitch = true; prefs.killSwitch = true }
                    else auth("Desligar o kill switch") { killSwitch = false; prefs.killSwitch = false }
                }
                if (!vpnAuthorized) OutlinedButton(onClick = { startVpn(ShieldVpnService.Mode.FILTER) }) {
                    Text("Autorizar VPN local (necessário 1 vez)")
                }
                Spacer(Modifier.height(6.dp))
                Text("Proteção máxima (nível do sistema):", fontWeight = FontWeight.SemiBold)
                Text("Configurações > Conexões > Mais configurações de conexão > VPN > ⚙ da sua VPN > \"VPN sempre ativa\" e \"Bloquear conexões sem VPN\".",
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { Intents.open(ctx, Intents.vpnSettings()) }) { Text("Abrir configurações de VPN") }
            }
        }
        // ------- Filtro de telemetria -------
        item {
            Section("Bloqueio de telemetria (filtro DNS local)") {
                SwitchRow(
                    when (shield) {
                        ShieldVpnService.Mode.FILTER -> "Ativo"
                        ShieldVpnService.Mode.BLOCK_ALL -> "Bloqueio total ativo"
                        ShieldVpnService.Mode.BLOCK_APPS -> "Firewall estrito ativo"
                        else -> "Desligado"
                    },
                    shield == ShieldVpnService.Mode.FILTER,
                    "Bloqueados: $blocked • Firewall: $fwCount • Liberados: $allowed"
                ) { on ->
                    if (on) startVpn(ShieldVpnService.Mode.FILTER)
                    else auth("Desligar o filtro de telemetria") { ShieldVpnService.stop(ctx) }
                }
                SwitchRow("DNS criptografado (DNS-over-HTTPS)", doh, "Consultas liberadas vão criptografadas para Quad9/Cloudflare") {
                    doh = it; prefs.useDoh = it; applyFilterChanges()
                }
                Text("O Android só permite UMA VPN por vez. Com sua VPN comercial ligada, use o DNS privado abaixo.",
                    style = MaterialTheme.typography.bodySmall, color = Amber)
                Spacer(Modifier.height(6.dp))
                Text("Listas embutidas", fontWeight = FontWeight.SemiBold)
                Blocklist.CATEGORIES.forEach { (cat, list) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = cat !in disabled, onCheckedChange = { on ->
                            disabled = if (on) disabled - cat else disabled + cat
                            prefs.disabledCategories = disabled; applyFilterChanges()
                        })
                        Text("$cat (${list.size})", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text("Listas online (atualizadas toda semana no Wi-Fi)", fontWeight = FontWeight.SemiBold)
                Blocklist.REMOTE.keys.forEach { name ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = name in remote, onCheckedChange = { on ->
                            remote = if (on) remote + name else remote - name
                            prefs.remoteLists = remote
                        })
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Atualizado: ${fmtDateTime(listsUpdated)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !updating, onClick = {
                        updating = true
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { ListUpdateWorker.updateNow(ctx) }
                            updating = false; listsUpdated = prefs.listsUpdated
                            Toast.makeText(ctx, r, Toast.LENGTH_LONG).show()
                        }
                    }) { Text(if (updating) "Baixando..." else "Atualizar agora") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newDomain, { newDomain = it.trim() }, label = { Text("Bloquear domínio") },
                        singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        val d = newDomain.lowercase().removePrefix("http://").removePrefix("https://").trimEnd('/', '.')
                        if (d.contains('.')) { custom = custom + d; prefs.customDomains = custom; newDomain = ""; applyFilterChanges() }
                    }) { Text("+") }
                }
                custom.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { custom = custom - d; prefs.customDomains = custom; applyFilterChanges() }) { Text("remover") }
                    }
                }
                if (recent.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text("Bloqueados agora (app → domínio):", fontWeight = FontWeight.SemiBold)
                    recent.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        // ------- Firewall por app -------
        item {
            Section("Firewall por app") {
                Text("${firewall.size} apps sem internet.", fontWeight = FontWeight.SemiBold)
                Text("• Com o filtro de telemetria ligado, esses apps não conseguem resolver nenhum endereço (bloqueio via DNS).\n" +
                    "• Firewall estrito: descarta TODO o tráfego desses apps (desliga o filtro de telemetria enquanto ativo).",
                    style = MaterialTheme.typography.bodySmall)
                firewall.take(12).forEach { pkg ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        AppIcon(pkg, 24.dp); Spacer(Modifier.width(8.dp))
                        Text(UsageHelper.label(ctx, pkg), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picking = true }) { Text("Escolher apps") }
                    if (shield == ShieldVpnService.Mode.BLOCK_APPS)
                        Button(onClick = { auth("Desligar o firewall") { ShieldVpnService.stop(ctx) } }) { Text("Desligar estrito") }
                    else Button(onClick = { startVpn(ShieldVpnService.Mode.BLOCK_APPS) }, enabled = firewall.isNotEmpty()) {
                        Text("Firewall estrito")
                    }
                }
            }
        }
        // ------- Consumo de dados -------
        item {
            DataUsageSection(resume, firewall) { pkg ->
                firewall = firewall + pkg; prefs.firewallApps = firewall; applyFilterChanges()
                EventLog.add(ctx, EventLog.NET, "Adicionado ao firewall: ${UsageHelper.label(ctx, pkg)}", pkg)
                Toast.makeText(ctx, "${UsageHelper.label(ctx, pkg)} adicionado ao firewall", Toast.LENGTH_SHORT).show()
            }
        }
        // ------- Wi-Fi -------
        item {
            Section("Segurança do Wi-Fi") {
                SwitchRow("Alertar em redes abertas ou não confiáveis", wifiAlerts) { wifiAlerts = it; prefs.wifiAlerts = it }
                if (!hasLoc) {
                    Text("Para ver o nome da rede, o Android exige permissão de localização.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { locLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION) }) { Text("Permitir localização") }
                }
                val cur = ssid
                if (cur != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Rede atual: $cur", Modifier.weight(1f))
                    if (cur in trusted) TextButton(onClick = { trusted = trusted - cur; prefs.trustedWifi = trusted }) { Text("Desconfiar") }
                    else TextButton(onClick = { trusted = trusted + cur; prefs.trustedWifi = trusted }) { Text("Confiar") }
                }
                if (trusted.isNotEmpty()) Text("Confiáveis: ${trusted.joinToString()}", style = MaterialTheme.typography.bodySmall)
            }
        }
        // ------- DNS privado -------
        item {
            Section("DNS privado (funciona junto com qualquer VPN)") {
                Text("Configurações > Conexões > Mais configurações de conexão > DNS privado > \"Nome do host do provedor\":",
                    style = MaterialTheme.typography.bodyMedium)
                listOf(
                    "dns.adguard-dns.com" to "bloqueia anúncios e rastreadores",
                    "dns.quad9.net" to "bloqueia domínios maliciosos",
                    "family.adguard-dns.com" to "também bloqueia conteúdo adulto",
                ).forEach { (host, desc) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(host, fontWeight = FontWeight.SemiBold)
                            Text(desc, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(host))
                            Toast.makeText(ctx, "Copiado", Toast.LENGTH_SHORT).show()
                        }) { Text("Copiar") }
                    }
                }
                TextButton(onClick = { Intents.open(ctx, Intents.privateDns(), Intents.wireless()) }) { Text("Abrir configurações") }
            }
        }
        // ------- Guia de telemetria -------
        item {
            Section("Desligar telemetria do Android / Samsung / Google") {
                TelemetryStep("Excluir o ID de publicidade", "Google > Anúncios > Excluir ID de publicidade") {
                    Intents.open(ctx, Intents.adsSettings(), Intents.privacySettings())
                }
                TelemetryStep("Dados de diagnóstico Samsung",
                    "Segurança e privacidade > Mais configurações de privacidade: desligue Enviar dados de diagnóstico, Serviço de personalização e marketing") {
                    Intents.open(ctx, Intents.privacySettings())
                }
                TelemetryStep("Uso e diagnóstico Google", "Google > Todos os serviços > Uso e diagnóstico > desligar") {
                    Intents.open(ctx, Intents.action("com.google.android.gms.settings.USAGE_REPORTING"), Intents.privacySettings())
                }
                TelemetryStep("Atividade na conta Google", "Pausar Histórico de localização e Atividade na Web e de apps") {
                    Intents.open(ctx, Intents.url("https://myactivity.google.com/activitycontrols"))
                }
                TelemetryStep("Busca de Wi-Fi/Bluetooth", "Localização > Serviços de localização > desligar Busca de Wi-Fi e Bluetooth") {
                    Intents.open(ctx, Intents.action(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
            }
        }
    }

    if (picking) AppPickerDialog("Apps sem internet", firewall, onDismiss = { picking = false }) { sel ->
        firewall = sel; prefs.firewallApps = sel; picking = false
        applyFilterChanges()
        if (ShieldVpnService.mode == ShieldVpnService.Mode.BLOCK_APPS) ShieldVpnService.start(ctx, ShieldVpnService.Mode.BLOCK_APPS)
    }
}

@Composable
private fun DataUsageSection(resume: Int, firewall: Set<String>, onBlock: (String) -> Unit) {
    val ctx = LocalContext.current
    var days by remember { mutableIntStateOf(1) }
    var data by remember { mutableStateOf<DataUsage.Summary?>(null) }
    var hasAccess by remember { mutableStateOf(true) }
    var showAll by remember { mutableStateOf(false) }

    LaunchedEffect(resume, days) {
        hasAccess = UsageHelper.hasAccess(ctx)
        data = if (hasAccess) withContext(Dispatchers.IO) {
            try { DataUsage.query(ctx, if (days == 1) UsageHelper.startOfDay() else UsageHelper.startOfDay(days - 1)) } catch (_: Exception) { null }
        } else null
    }

    Section("Consumo de internet por app") {
        if (!hasAccess) {
            Text("Precisa do acesso aos dados de uso.", style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { Intents.open(ctx, Intents.usageAccess()) }) { Text("Permitir") }
            return@Section
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1 to "Hoje", 7 to "7 dias", 30 to "30 dias").forEach { (d, l) ->
                FilterChip(selected = days == d, onClick = { days = d }, label = { Text(l) })
            }
        }
        val s = data
        if (s == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); return@Section }
        Text("Dados móveis: ${DataUsage.fmt(s.mobileTotal)}  •  Wi-Fi: ${DataUsage.fmt(s.wifiTotal)}", fontWeight = FontWeight.SemiBold)
        Text("\"2º plano\" = gasto com o app fechado. Muito uso em 2º plano de um app que você quase não abre merece atenção.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val list = s.apps.filter { it.total > 0 }.let { if (showAll) it else it.take(12) }
        val max = s.apps.maxOfOrNull { it.total }?.coerceAtLeast(1) ?: 1
        list.forEach { a ->
            Column(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (a.pkg != null) AppIcon(a.pkg, 24.dp) else Spacer(Modifier.width(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        val bgPct = if (a.total > 0) a.background * 100 / a.total else 0
                        Text("${DataUsage.fmt(a.total)} • móvel ${DataUsage.fmt(a.mobile)} • Wi-Fi ${DataUsage.fmt(a.wifi)} • 2º plano $bgPct%",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (bgPct >= 80 && a.total > 20L shl 20) Amber else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (a.pkg != null && a.pkg != ctx.packageName && a.pkg !in firewall && !UsageHelper.label(ctx, a.pkg).startsWith("Sistema"))
                        TextButton(onClick = { onBlock(a.pkg) }) { Text("Bloquear") }
                }
                LinearProgressIndicator(progress = { a.total.toFloat() / max }, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
            }
        }
        if (s.apps.size > 12) TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Mostrar menos" else "Mostrar todos (${s.apps.size})") }
    }
}

@Composable
private fun TelemetryStep(title: String, how: String, onOpen: () -> Unit) {
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(how, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = onOpen) { Text("Abrir") }
    }
}

package br.escudo.privado.golpe

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Intents
import br.escudo.privado.reports.Reports
import br.escudo.privado.security.AdminReceiver
import br.escudo.privado.security.AdminShell
import br.escudo.privado.security.Pwned
import br.escudo.privado.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/* Seções de tela das proteções antigolpe. Usadas pelo Escudo Privado e pelo Anti-Golpe Brasil. */

@Composable
private fun Hint(t: String) = Text(t, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun rememberGs(): GolpeSettings { val c = LocalContext.current; return remember { GolpeSettings(c) } }

private fun toast(c: android.content.Context, m: String) = Toast.makeText(c, m, Toast.LENGTH_LONG).show()

// ------------------------------------------------------------------ 1 + 2: Banco Seguro e central falsa
@Composable
fun BankGuardSection() {
    val ctx = LocalContext.current
    val gs = rememberGs()
    val scope = rememberCoroutineScope()
    val resume = rememberResumeTick()
    var bank by remember { mutableStateOf(gs.bankGuard) }
    var call by remember { mutableStateOf(gs.callGuard) }
    var overlayOk by remember { mutableStateOf(true) }
    var usageOk by remember { mutableStateOf(true) }
    var report by remember { mutableStateOf<ScreenRisk.Report?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(resume) {
        overlayOk = Settings.canDrawOverlays(ctx)
        usageOk = br.escudo.privado.wellbeing.UsageHelper.hasAccess(ctx)
    }
    Section("Banco Seguro e golpe da central falsa", icon = Icons.Filled.AccountBalance, tint = if (bank && call && overlayOk && usageOk) Green else Amber) {
        Hint("Ao abrir um app de banco, confere se algum app pode ler sua tela, desenhar por cima, se a tela está sendo espelhada ou se há acesso remoto. " +
            "Durante uma LIGAÇÃO, alerta em tela cheia se você abrir o banco, instalar um app ou abrir um app de acesso remoto — o roteiro do golpe da falsa central.")
        SwitchRow("Banco Seguro", bank) { bank = it; gs.bankGuard = it }
        SwitchRow("Alerta de golpe por ligação", call) { call = it; gs.callGuard = it }
        if (!usageOk) TextButton(onClick = { Intents.open(ctx, Intents.usageAccess()) }) { Text("Permitir acesso ao uso (necessário)") }
        if (!overlayOk) TextButton(onClick = { Intents.open(ctx, Intents.overlay(ctx.packageName)) }) { Text("Permitir alerta em tela cheia") }
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch { report = withContext(Dispatchers.IO) { ScreenRisk.check(ctx) }; busy = false }
        }) { Text(if (busy) "Verificando..." else "Verificar meu celular agora") }
        report?.let { r ->
            if (!r.risky) Text("Nada lendo ou controlando sua tela agora.", color = Green, fontWeight = FontWeight.SemiBold)
            r.reasons().forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, color = if ("ACESSO REMOTO" in it || "LER" in it) Red else Amber) }
            if (r.accessibility.isNotEmpty()) OutlinedButton(onClick = {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { AccessibilityGuard.disable(ctx, r.accessibility.map { it.pkg }) }
                    if (!ok) Intents.open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    else { toast(ctx, "Acessibilidade desligada"); report = withContext(Dispatchers.IO) { ScreenRisk.check(ctx) } }
                }
            }) { Text("Desligar acessibilidade desses apps") }
            r.remoteAccess.forEach { a -> TextButton(onClick = { Intents.open(ctx, Intents.uninstall(a.pkg)) }) { Text("Desinstalar ${a.label}") } }
        }
    }
}

// ------------------------------------------------------------------ 3 + 11: vigia do sistema
@Composable
fun SystemWatchSection() {
    val ctx = LocalContext.current
    val gs = rememberGs()
    val resume = rememberResumeTick()
    var on by remember { mutableStateOf(gs.systemWatch) }
    var snap by remember { mutableStateOf<SystemWatch.Snapshot?>(null) }
    LaunchedEffect(resume) { snap = withContext(Dispatchers.IO) { SystemWatch.take(ctx) } }
    Section("Vigia de controle do celular", icon = Icons.Filled.AdminPanelSettings, tint = if (on) Green else Amber) {
        Hint("Avisa na hora quando um app ganha ACESSIBILIDADE (o poder usado por vírus bancários), vira ADMINISTRADOR, " +
            "quando surge um PERFIL DE TRABALHO/gerenciamento (MDM) ou um CERTIFICADO que permite ler seu HTTPS.")
        SwitchRow("Vigiar", on) { on = it; gs.systemWatch = it }
        snap?.let { s ->
            StatusLine(if (s.accessibility.isEmpty()) Green else Amber, "Apps com acessibilidade", if (s.accessibility.isEmpty()) "Nenhum" else s.accessibility.joinToString { br.escudo.privado.wellbeing.UsageHelper.label(ctx, it) })
            StatusLine(if (s.admins.isEmpty()) Green else Amber, "Outros administradores", if (s.admins.isEmpty()) "Nenhum" else s.admins.joinToString { br.escudo.privado.wellbeing.UsageHelper.label(ctx, it) })
            StatusLine(if (s.profiles <= 1) Green else Amber, "Perfis de trabalho", if (s.profiles <= 1) "Nenhum" else "${s.profiles - 1}")
            StatusLine(if (s.certs.isEmpty()) Green else Red, "Certificados do usuário", if (s.certs.isEmpty()) "Nenhum" else s.certs.joinToString())
            if (s.owners.isNotBlank()) Hint("Gerenciamento: ${s.owners}")
        }
        TextButton(onClick = { Intents.open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Abrir Acessibilidade") }
    }
}

// ------------------------------------------------------------------ 4: QR / Pix
@Composable
fun QrSection() {
    val ctx = LocalContext.current
    Section("Leitor de QR code e Pix seguro", icon = Icons.Filled.QrCodeScanner) {
        Hint("Lê QR codes (câmera ou print) e Pix Copia e Cola e mostra PARA QUEM vai o dinheiro e se o link é golpe — antes de abrir ou pagar.")
        Button(onClick = { QrScanActivity.open(ctx) }) { Text("Ler QR code / Pix") }
    }
}

// ------------------------------------------------------------------ 5: PIN e senha de coação
@Composable
fun DuressSection() {
    val ctx = LocalContext.current
    val gs = rememberGs()
    val auth = LocalAuth.current
    var hasPin by remember { mutableStateOf(Duress.hasPin(ctx)) }
    var hasDuress by remember { mutableStateOf(Duress.hasDuress(ctx)) }
    var lock by remember { mutableStateOf(gs.duressLocks) }
    var dialog by remember { mutableStateOf<String?>(null) }
    Section("PIN do app e senha de coação", icon = Icons.Filled.Password, tint = if (hasDuress) Green else MaterialTheme.colorScheme.primary) {
        Hint("Se alguém te obrigar a abrir o app ou o celular, digite o PIN de COAÇÃO: o app abre normalmente, mas em silêncio corta a internet " +
            "(o Pix do golpista falha \"sem conexão\"), registra o evento e trava a tela 20 segundos depois.")
        StatusLine(if (hasPin) Green else Amber, "PIN do app", if (hasPin) "Definido — pedido ao abrir o app" else "Não definido")
        StatusLine(if (hasDuress) Green else Amber, "PIN de coação", if (hasDuress) "Definido" else "Não definido")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { auth("Definir PIN do app") { dialog = "pin" } }) { Text(if (hasPin) "Trocar PIN" else "Definir PIN") }
            if (hasPin) OutlinedButton(onClick = { auth("Definir PIN de coação") { dialog = "duress" } }) { Text("PIN de coação") }
        }
        if (hasPin) TextButton(onClick = { auth("Remover PIN") { Duress.setPin(ctx, null); hasPin = false; hasDuress = false } }) { Text("Remover PINs", color = Red) }
        SwitchRow("Coação corta a internet e trava a tela", lock, "Precisa do administrador ativo (e da VPN local ou do Shizuku).") { lock = it; gs.duressLocks = it }
    }
    dialog?.let { kind ->
        PinDialog(if (kind == "pin") "Novo PIN do app" else "PIN de coação (diferente do normal)", onDismiss = { dialog = null }) { p ->
            try {
                if (kind == "pin") { Duress.setPin(ctx, p); hasPin = true } else { Duress.setDuress(ctx, p); hasDuress = true }
                dialog = null; toast(ctx, "PIN salvo")
            } catch (e: Exception) { toast(ctx, e.message ?: "PIN inválido") }
        }
    }
}

@Composable
private fun PinDialog(title: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(a, { if (it.length <= 12 && it.all(Char::isDigit)) a = it }, label = { Text("4 a 12 números") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                OutlinedTextField(b, { if (it.length <= 12 && it.all(Char::isDigit)) b = it }, label = { Text("Repita") }, singleLine = true,
                    isError = b.isNotEmpty() && a != b,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            }
        },
        confirmButton = { TextButton(enabled = Duress.validPin(a) && a == b, onClick = { onOk(a) }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } })
}

/** Tela de bloqueio por PIN (aceita o PIN de coação em silêncio). */
@Composable
fun PinLockScreen(appName: String, onUnlock: () -> Unit, onBiometric: (() -> Unit)?) {
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var fails by remember { mutableIntStateOf(0) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text(appName, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(pin, { if (it.length <= 12 && it.all(Char::isDigit)) { pin = it; error = null } },
                label = { Text("PIN") }, singleLine = true, isError = error != null,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            error?.let { Text(it, color = Red) }
            Spacer(Modifier.height(12.dp))
            Button(enabled = pin.length >= 4, onClick = {
                when (Duress.check(ctx, pin)) {
                    Duress.Result.OK, Duress.Result.DURESS, Duress.Result.NOT_SET -> onUnlock()
                    Duress.Result.WRONG -> {
                        fails++; pin = ""; error = "PIN incorreto"
                        EventLog.add(ctx, EventLog.LOCK, "PIN do app incorreto ($fails)")
                    }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Entrar") }
            if (onBiometric != null) TextButton(onClick = onBiometric) { Text("Usar digital/rosto") }
        }
    }
}

// ------------------------------------------------------------------ 6: modo viagem
@Composable
fun TravelSection() {
    val ctx = LocalContext.current
    val gs = rememberGs()
    val auth = LocalAuth.current
    val scope = rememberCoroutineScope()
    var active by remember { mutableStateOf(gs.travelActive) }
    var apps by remember { mutableStateOf(gs.travelApps) }
    var picking by remember { mutableStateOf(false) }
    val shizuku = AdminShell.ready(ctx)
    Section("Modo viagem / saidinha", icon = Icons.Filled.Luggage, tint = if (active) Green else MaterialTheme.colorScheme.primary) {
        Hint("Antes de sair à noite, viajar ou passar por um lugar arriscado: suspende os apps escolhidos (bancos, e-mail, carteiras), " +
            "esconde o conteúdo das notificações na tela de bloqueio (códigos de SMS não aparecem) e trava a tela. " +
            "Se o celular for tomado, os bancos não abrem nem com o PIN.")
        if (!shizuku) Hint("Precisa do Shizuku (Segurança > Admin).")
        Text("${apps.size} app(s) escolhido(s)" + if (apps.isNotEmpty()) ": " + apps.take(4).joinToString { br.escudo.privado.wellbeing.UsageHelper.label(ctx, it) } else "",
            style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { picking = true }, enabled = !active) { Text("Escolher apps") }
            if (apps.isEmpty()) OutlinedButton(onClick = {
                apps = Banks.SENSITIVE.keys.filter { try { ctx.packageManager.getPackageInfo(it, 0); true } catch (_: Exception) { false } }.toSet()
                gs.travelApps = apps
            }, enabled = !active) { Text("Meus bancos") }
        }
        if (active) Button(onClick = {
            auth("Desligar o modo viagem") {
                scope.launch { val r = withContext(Dispatchers.IO) { TravelMode.disable(ctx) }; active = gs.travelActive; toast(ctx, r.message) }
            }
        }, colors = ButtonDefaults.buttonColors(containerColor = Green)) { Text("Desligar modo viagem") }
        else Button(enabled = shizuku && apps.isNotEmpty(), onClick = {
            scope.launch { val r = withContext(Dispatchers.IO) { TravelMode.enable(ctx) }; active = gs.travelActive; toast(ctx, r.message) }
        }) { Text("Ativar modo viagem") }
    }
    if (picking) AppPickerDialog("Apps a suspender", apps, onDismiss = { picking = false }) { apps = it; gs.travelApps = it; picking = false }
}

// ------------------------------------------------------------------ 7: bloqueio automático
@Composable
fun AutoLockSection() {
    val ctx = LocalContext.current
    val gs = rememberGs()
    val resume = rememberResumeTick()
    var admin by remember { mutableStateOf(false) }
    var sim by remember { mutableStateOf(gs.lockOnSim) }
    var bt by remember { mutableStateOf(gs.lockOnBt) }
    var trusted by remember { mutableStateOf(gs.trustedBt) }
    var fails by remember { mutableLongStateOf(gs.lockAfterFails) }
    var btPerm by remember { mutableStateOf(false) }
    var showDevices by remember { mutableStateOf(false) }
    val btLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { btPerm = it }
    LaunchedEffect(resume) {
        admin = AdminReceiver.isActive(ctx)
        btPerm = ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
    Section("Bloqueio automático", icon = Icons.Filled.LockClock, tint = if (admin) Green else Amber) {
        if (!admin) {
            Hint("Precisa do administrador do dispositivo ativo.")
            TextButton(onClick = { Intents.open(ctx, AdminReceiver.activationIntent(ctx)) }) { Text("Ativar administrador") }
        }
        SwitchRow("Travar se o chip for removido", sim) { sim = it; gs.lockOnSim = it }
        SwitchRow("Travar ao se afastar do relógio/fone", bt,
            if (trusted.isEmpty()) "Escolha os dispositivos de confiança" else "${trusted.size} dispositivo(s) de confiança") {
            bt = it; gs.lockOnBt = it
            if (it && !btPerm) btLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
            if (it) showDevices = true
        }
        if (bt) TextButton(onClick = { if (!btPerm) btLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) else showDevices = true }) { Text("Escolher dispositivos") }
        Text("Ativar o modo viagem após tentativas erradas de desbloqueio:", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0L to "Desligado", 3L to "3", 5L to "5", 10L to "10").forEach { (n, l) ->
                FilterChip(selected = fails == n, onClick = { fails = n; gs.lockAfterFails = n }, label = { Text(l) })
            }
        }
        Hint("Útil se alguém pegar o celular e ficar tentando o PIN: os apps de banco ficam suspensos mesmo que ele acerte depois (precisa do Shizuku).")
    }
    if (showDevices && btPerm) BtDevicesDialog(trusted, onDismiss = { showDevices = false }) { trusted = it; gs.trustedBt = it; showDevices = false }
}

@SuppressLint("MissingPermission")
@Composable
private fun BtDevicesDialog(initial: Set<String>, onDismiss: () -> Unit, onDone: (Set<String>) -> Unit) {
    val ctx = LocalContext.current
    val devices = remember {
        try { ctx.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices?.map { it.address to (it.name ?: it.address) } } catch (_: Exception) { null }.orEmpty()
    }
    var sel by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Dispositivos de confiança") },
        text = {
            Column {
                if (devices.isEmpty()) Text("Nenhum dispositivo pareado. Pareie seu relógio ou fone primeiro.")
                devices.forEach { (addr, name) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(addr in sel, { c -> sel = if (c) sel + addr else sel - addr }); Text(name)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(sel) }) { Text("OK") } })
}

// ------------------------------------------------------------------ 8: rastreadores
@Composable
fun TrackerSection() {
    val ctx = LocalContext.current
    val gs = rememberGs()
    val resume = rememberResumeTick()
    var on by remember { mutableStateOf(gs.trackerScan) }
    var perm by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<TrackerScan.Tracker>?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perm = TrackerScan.hasPermission(ctx) }
    LaunchedEffect(resume) { perm = TrackerScan.hasPermission(ctx) }
    fun ask() = launcher.launch(arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION))
    Section("Rastreadores escondidos", icon = Icons.Filled.TravelExplore, tint = if (on && perm) Green else MaterialTheme.colorScheme.primary) {
        Hint("Procura AirTag, Galaxy SmartTag, Tile e rastreadores da rede do Google. Se um deles andar com você por mais de 30 minutos, você é avisado.")
        if (!perm) Button(onClick = { ask() }) { Text("Permitir Bluetooth e localização") }
        SwitchRow("Vigiar em segundo plano (a cada 5 min)", on, "Gasta um pouco mais de bateria.") { on = it; gs.trackerScan = it; if (it && !perm) ask() }
        Button(enabled = perm && !scanning, onClick = {
            scanning = true
            TrackerScan.scan(ctx, Handler(Looper.getMainLooper()), 15_000) { list -> found = list; scanning = false }
        }) { Text(if (scanning) "Procurando (15 s)..." else "Procurar agora") }
        if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
        found?.let { list ->
            if (list.isEmpty()) Text("Nenhum rastreador por perto.", color = Green)
            list.sortedByDescending { it.rssi }.forEach { t ->
                val dist = when { t.rssi > -60 -> "MUITO PERTO"; t.rssi > -75 -> "perto"; else -> "longe" }
                Text("• ${t.kind} — $dist (${t.rssi} dBm)${if (t.awayFromOwner) " — longe do dono" else ""}",
                    color = if (t.awayFromOwner && t.rssi > -75) Red else MaterialTheme.colorScheme.onSurface)
            }
            if (list.isNotEmpty()) Hint("Ande pelo local e procure de novo: o sinal (dBm) aumenta perto do rastreador.")
        }
    }
}

// ------------------------------------------------------------------ 9: 2G
@Composable
fun CellSection() {
    val ctx = LocalContext.current
    val gs = rememberGs()
    var on by remember { mutableStateOf(gs.cellAlerts) }
    Section("Alerta de rede 2G (antena falsa)", icon = Icons.Filled.CellTower) {
        Hint("No 2G a antena não prova que é da operadora, e uma ERB falsa pode interceptar SMS e ligações ou mandar SMS de golpe. " +
            "O app avisa quando o celular cair para o 2G. Onde há 4G/5G, o melhor é desligar o 2G: Configurações > Conexões > Redes móveis > Modo de rede.")
        SwitchRow("Avisar ao entrar no 2G", on) { on = it; gs.cellAlerts = it }
        TextButton(onClick = { Intents.open(ctx, *CellWatch.settingsIntents()) }) { Text("Abrir redes móveis") }
    }
}

// ------------------------------------------------------------------ 10: Wi-Fi salvos
@Composable
fun WifiCleanupSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<WifiCleanup.Saved>?>(null) }
    var loading by remember { mutableStateOf(false) }
    fun load() { loading = true; scope.launch { list = withContext(Dispatchers.IO) { WifiCleanup.list(ctx) }; loading = false } }
    Section("Limpeza de Wi-Fi salvos", icon = Icons.Filled.WifiFind) {
        Hint("Redes ABERTAS salvas (aeroporto, shopping, hotel) fazem o celular se conectar sozinho a qualquer rede com o mesmo nome — inclusive a de um golpista.")
        if (!AdminShell.ready(ctx)) {
            Hint("O Android só mostra as redes salvas com o Shizuku. Sem ele: Configurações > Conexões > Wi-Fi > ⋮ > Gerenciar redes.")
            TextButton(onClick = { Intents.open(ctx, Intent(Settings.ACTION_WIFI_SETTINGS)) }) { Text("Abrir Wi-Fi") }
        } else {
            Button(onClick = { load() }, enabled = !loading) { Text(if (loading) "Lendo..." else "Ver redes salvas") }
            list?.let { l ->
                if (l.isEmpty()) Text("Nenhuma rede salva.")
                val open = l.filter { it.open }
                if (open.isEmpty() && l.isNotEmpty()) Text("Nenhuma rede aberta salva.", color = Green)
                l.sortedByDescending { it.open }.forEach { s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${s.ssid} (${s.security.ifBlank { "?" }})", Modifier.weight(1f), color = if (s.open) Amber else MaterialTheme.colorScheme.onSurface)
                        TextButton(onClick = { scope.launch { if (withContext(Dispatchers.IO) { WifiCleanup.forget(ctx, s) }) load() } }) { Text("Esquecer") }
                    }
                }
                if (open.size > 1) OutlinedButton(onClick = {
                    scope.launch { withContext(Dispatchers.IO) { open.forEach { WifiCleanup.forget(ctx, it) } }; load() }
                }) { Text("Esquecer todas as abertas (${open.size})") }
            }
        }
    }
}

// ------------------------------------------------------------------ 12: registro à prova de adulteração
@Composable
fun LogIntegritySection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var r by remember { mutableStateOf<EventLog.Integrity?>(null) }
    Section("Registro à prova de adulteração", icon = Icons.Filled.VerifiedUser) {
        Hint("Cada evento é encadeado ao anterior por um código secreto (HMAC). Se alguém apagar, alterar ou reordenar o registro, a corrente quebra.")
        Button(onClick = { scope.launch { r = withContext(Dispatchers.IO) { EventLog.verify(ctx) } } }) { Text("Conferir o registro") }
        r?.let {
            if (it.ok) Text("Íntegro: ${it.checked} eventos conferidos.", color = Green, fontWeight = FontWeight.SemiBold)
            else Text("ADULTERADO: ${it.broken} quebra(s)${if (it.truncated) " e eventos finais apagados" else ""}.", color = Red, fontWeight = FontWeight.Bold)
        }
    }
}

// ------------------------------------------------------------------ 13: atualizações
@Composable
fun HygieneSection() {
    val ctx = LocalContext.current
    val resume = rememberResumeTick()
    var old by remember { mutableStateOf<List<Hygiene.OldApp>?>(null) }
    val patch = remember { Hygiene.patchAgeDays() }
    LaunchedEffect(resume) { old = withContext(Dispatchers.IO) { Hygiene.oldApps(ctx) } }
    Section("Atualizações em dia", icon = Icons.Filled.SystemUpdateAlt, tint = if (patch in 0..90 && old.isNullOrEmpty()) Green else Amber) {
        StatusLine(if (patch in 0..90) Green else if (patch < 0) Amber else Red, "Segurança do Android",
            if (patch < 0) "Data desconhecida" else "Atualização de $patch dias atrás" + if (patch > 90) " — ATUALIZE" else "")
        if (patch > 90) TextButton(onClick = { Intents.open(ctx, Intent("android.settings.SYSTEM_UPDATE_SETTINGS"), Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) }) { Text("Procurar atualização") }
        val o = old
        if (o == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (o.isEmpty()) Text("Nenhum app abandonado ou feito para Android antigo.", color = Green)
        else {
            Text("${o.size} app(s) antigos:", fontWeight = FontWeight.SemiBold)
            o.take(15).forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(a.pkg, 24.dp); Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) { Text(a.label); Hint(a.reason) }
                    TextButton(onClick = { Intents.open(ctx, Intents.uninstall(a.pkg)) }) { Text("Remover") }
                }
            }
            Hint("Atualize pela Play Store ou desinstale o que você não usa.")
        }
    }
}

// ------------------------------------------------------------------ 14: senhas
@Composable
fun PasswordSection() {
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var gen by remember { mutableStateOf(Passwords.generate()) }
    var pwd by remember { mutableStateOf("") }
    var leaked by remember { mutableStateOf<String?>(null) }
    Section("Gerador e verificador de senhas", icon = Icons.Filled.Key) {
        Text(gen, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { gen = Passwords.generate() }) { Text("Aleatória") }
            OutlinedButton(onClick = { gen = Passwords.passphrase() }) { Text("Frase fácil") }
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(gen)); toast(ctx, "Copiada. Cole no app e depois copie outra coisa para limpar.")
            }) { Text("Copiar") }
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        OutlinedTextField(pwd, { pwd = it; leaked = null }, label = { Text("Testar uma senha") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        if (pwd.isNotEmpty()) {
            val s = Passwords.strength(pwd)
            LinearProgressIndicator(progress = { (s.score + 1) / 5f }, modifier = Modifier.fillMaxWidth(),
                color = listOf(Red, Red, Amber, Green, Green)[s.score])
            Text("${s.label} (~${s.bits} bits)", fontWeight = FontWeight.SemiBold)
            s.tips.forEach { Hint("• $it") }
            TextButton(onClick = {
                scope.launch {
                    leaked = withContext(Dispatchers.IO) {
                        try { val n = Pwned.check(pwd); if (n > 0) "VAZADA: aparece $n vez(es) em vazamentos. Não use." else "Não aparece em vazamentos conhecidos." }
                        catch (_: Exception) { "Sem internet para verificar." }
                    }
                }
            }) { Text("Já vazou?") }
            leaked?.let { Text(it, color = if (it.startsWith("VAZADA")) Red else Green) }
            Hint("Só os 5 primeiros caracteres do hash da senha saem do celular (k-anonimato).")
        }
    }
}

// ------------------------------------------------------------------ 15: relatório mensal
@Composable
fun MonthlyReportSection() {
    val ctx = LocalContext.current
    val gs = rememberGs()
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(gs.monthlyReport) }
    var busy by remember { mutableStateOf(false) }
    Section("Relatório mensal de segurança", icon = Icons.Filled.Summarize) {
        Hint("Todo dia 1º: PDF com golpes bloqueados, aberturas de banco verificadas, tentativas de intruso, alertas de rede e o que ainda está pendente.")
        SwitchRow("Gerar todo mês", on) { on = it; gs.monthlyReport = it }
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                val f = withContext(Dispatchers.IO) { MonthlyReport.generate(ctx) }
                busy = false; Reports.share(ctx, f)
            }
        }) { Text(if (busy) "Gerando..." else "Gerar e compartilhar agora") }
    }
}

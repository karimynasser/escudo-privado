@file:OptIn(ExperimentalMaterial3Api::class)

package br.escudo.privado.ui

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.escudo.privado.data.Prefs
import br.escudo.privado.security.PrivacyChecks
import br.escudo.privado.vpn.ShieldVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Green = Color(0xFF22C55E)
val Amber = Color(0xFFF59E0B)
val Red = Color(0xFFEF4444)
val Blue = Color(0xFF3B82F6)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF38BDF8), onPrimary = Color(0xFF00131F),
    primaryContainer = Color(0xFF0C3A52), onPrimaryContainer = Color(0xFFCDEBFF),
    secondary = Color(0xFF2DD4BF), onSecondary = Color(0xFF00201C),
    secondaryContainer = Color(0xFF0E3B37), onSecondaryContainer = Color(0xFFBFF5EC),
    tertiary = Color(0xFFA78BFA),
    background = Color(0xFF070B16), onBackground = Color(0xFFE6EAF2),
    surface = Color(0xFF0E1424), onSurface = Color(0xFFE6EAF2),
    surfaceVariant = Color(0xFF18213A), onSurfaceVariant = Color(0xFF9AA6BF),
    surfaceContainer = Color(0xFF111A2E), surfaceContainerHigh = Color(0xFF16203A),
    surfaceContainerLow = Color(0xFF0C1222),
    outline = Color(0xFF2A3654), outlineVariant = Color(0xFF1F2942),
    error = Color(0xFFF87171), onError = Color(0xFF2B0707),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0369A1), onPrimary = Color.White,
    primaryContainer = Color(0xFFD5EEFF), onPrimaryContainer = Color(0xFF00283F),
    secondary = Color(0xFF0D9488), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCF5EF), onSecondaryContainer = Color(0xFF00201C),
    tertiary = Color(0xFF7C3AED),
    background = Color(0xFFF3F6FB), onBackground = Color(0xFF0B1220),
    surface = Color.White, onSurface = Color(0xFF0B1220),
    surfaceVariant = Color(0xFFE6ECF5), onSurfaceVariant = Color(0xFF4A5670),
    surfaceContainer = Color(0xFFF7F9FD), surfaceContainerHigh = Color(0xFFEEF2F9),
    surfaceContainerLow = Color(0xFFFAFBFE),
    outline = Color(0xFFCBD5E3), outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Pede biometria/senha antes de ações sensíveis (quando o bloqueio do app está ligado). */
val LocalAuth = staticCompositionLocalOf<(String, () -> Unit) -> Unit> { { _, ok -> ok() } }

fun levelColor(l: PrivacyChecks.Level): Color = when (l) {
    PrivacyChecks.Level.OK -> Green
    PrivacyChecks.Level.WARN -> Amber
    PrivacyChecks.Level.BAD -> Red
    PrivacyChecks.Level.INFO -> Blue
}

fun fmtDateTime(ms: Long): String =
    if (ms <= 0) "nunca" else SimpleDateFormat("dd/MM HH:mm", Locale("pt", "BR")).format(Date(ms))

@Composable
fun EscudoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = AppTypography,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp)
        ),
        content = content,
    )
}

/** Cabeçalho de tela com título grande e subtítulo. */
@Composable
fun ScreenHeader(title: String, subtitle: String? = null, icon: ImageVector? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            IconBadge(icon, MaterialTheme.colorScheme.primary, 44.dp)
            Spacer(Modifier.width(14.dp))
        }
        Column {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Ícone dentro de um quadrado arredondado colorido. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color, size: Dp = 36.dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 3.2f)).background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.56f)) }
}

@Composable
fun Section(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = MaterialTheme.colorScheme.primary,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) { IconBadge(icon, tint, 32.dp); Spacer(Modifier.width(12.dp)) }
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
fun Dot(color: Color, size: Dp = 12.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

@Composable
fun Tag(text: String, color: Color) {
    Text(
        text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f))
            .padding(horizontal = 9.dp, vertical = 3.dp)
    )
}

@Composable
fun StatusLine(color: Color, title: String, detail: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 5.dp)) {
        Box(Modifier.size(22.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(
                when (color) { Green -> Icons.Filled.Check; Red -> Icons.Filled.PriorityHigh; Amber -> Icons.Filled.PriorityHigh; else -> Icons.Filled.Info },
                null, tint = color, modifier = Modifier.size(14.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, detail: String? = null, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Anel de pontuação com gradiente. */
@Composable
fun ScoreRing(score: Int, max: Int, size: Dp = 170.dp) {
    val frac by animateFloatAsState(score.toFloat() / max, animationSpec = tween(900), label = "score")
    val color = when { score >= max - 1 -> Green; score >= max / 2 -> Amber; else -> Red }
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 16.dp.toPx()
            val inset = stroke / 2
            val arcSize = androidx.compose.ui.geometry.Size(this.size.width - stroke, this.size.height - stroke)
            val tl = androidx.compose.ui.geometry.Offset(inset, inset)
            drawArc(track, 135f, 270f, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(
                Brush.sweepGradient(listOf(color.copy(alpha = 0.55f), color, color.copy(alpha = 0.55f))),
                135f, 270f * frac, false, tl, arcSize, style = Stroke(stroke, cap = StrokeCap.Round)
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$score/$max", style = MaterialTheme.typography.headlineLarge, color = color)
            Text(when { score >= max - 1 -> "Protegido"; score >= max / 2 -> "Atenção"; else -> "Em risco" },
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Botão grande de ação rápida. */
@Composable
fun QuickAction(icon: ImageVector, label: String, tint: Color, active: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier.height(96.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (active) tint.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(1.dp, if (active) tint.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            IconBadge(icon, tint, 34.dp)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2)
        }
    }
}

@Composable
fun AppIcon(pkg: String, size: Dp = 36.dp) {
    val ctx = LocalContext.current
    val bmp = remember(pkg) {
        try { ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() } catch (_: Exception) { null }
    }
    if (bmp != null) Image(bmp, contentDescription = null, modifier = Modifier.size(size))
    else Icon(Icons.Filled.Android, contentDescription = null, modifier = Modifier.size(size))
}

@Composable
fun rememberResumeTick(): Int {
    val owner = LocalLifecycleOwner.current
    var tick by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return tick
}

/** Liga o escudo VPN local pedindo a autorização do Android quando necessário. */
@Composable
fun rememberVpnStarter(): (ShieldVpnService.Mode) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<ShieldVpnService.Mode?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val m = pending
        pending = null
        if (r.resultCode == Activity.RESULT_OK && m != null) {
            Prefs(ctx).vpnConsented = true
            ShieldVpnService.start(ctx, m)
        }
    }
    return remember(launcher) {
        { m: ShieldVpnService.Mode ->
            // Só é chamado por ação do usuário (ligar filtro/pânico/firewall).
            val i = VpnService.prepare(ctx)
            if (i == null) { Prefs(ctx).vpnConsented = true; ShieldVpnService.start(ctx, m) }
            else { pending = m; launcher.launch(i) }
        }
    }
}

/** Seletor de apps (com busca). */
@Composable
fun AppPickerDialog(title: String, initial: Set<String>, onDismiss: () -> Unit, onDone: (Set<String>) -> Unit) {
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }
    val apps by produceState<List<Pair<String, String>>?>(null) {
        value = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.packageName }.distinct()
                .filter { it != ctx.packageName }
                .map { p -> p to (try { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() } catch (_: Exception) { p }) }
                .sortedBy { it.second.lowercase() }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text("Buscar") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                val list = apps
                if (list == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LazyColumn(Modifier.height(380.dp)) {
                    items(list.filter { query.isBlank() || it.second.contains(query, true) }, key = { it.first }) { (pkg, label) ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                selected = if (pkg in selected) selected - pkg else selected + pkg
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = pkg in selected, onCheckedChange = null)
                            Spacer(Modifier.width(6.dp))
                            AppIcon(pkg, 28.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(label, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(selected) }) { Text("Salvar (${selected.size})") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

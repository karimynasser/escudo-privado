package br.escudo.privado.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Security
import androidx.compose.ui.platform.LocalContext
import br.escudo.privado.security.Integrity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import br.escudo.privado.data.Prefs
import br.escudo.privado.golpe.Duress
import br.escudo.privado.golpe.PinLockScreen

class MainActivity : FragmentActivity() {

    private var locked by mutableStateOf(false)
    private var lastStop = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
        // Blindagem: impede prints/gravação de tela do app e toques "por baixo" de janelas sobrepostas (tapjacking).
        if (!prefs.allowScreenshots) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.filterTouchesWhenObscured = true
        locked = prefs.appLock || Duress.hasPin(this)
        setContent {
            EscudoTheme {
                CompositionLocalProvider(LocalAuth provides { reason, ok -> authenticate(reason, ok) }) {
                    var onboarded by remember { mutableStateOf(prefs.onboarded) }
                    when {
                        locked && Duress.hasPin(this) -> PinLockScreen("Escudo Privado", onUnlock = { locked = false },
                            onBiometric = if (prefs.appLock) ({ authenticate("Desbloquear o Escudo Privado") { locked = false } }) else null)
                        locked -> LockScreen { authenticate("Desbloquear o Escudo Privado") { locked = false } }
                        !onboarded -> Onboarding(onFinish = { prefs.onboarded = true; onboarded = true })
                        else -> Root(onRedoOnboarding = { prefs.onboarded = false; onboarded = false })
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        lastStop = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        // Rebloqueia se o app ficou mais de 1 minuto em segundo plano.
        if ((Prefs(this).appLock || Duress.hasPin(this)) && lastStop > 0 && System.currentTimeMillis() - lastStop > 60_000) locked = true
    }

    /** Biometria (digital/rosto) ou PIN do aparelho. Sem bloqueio configurado, executa direto. */
    fun authenticate(reason: String, ok: () -> Unit) {
        if (!Prefs(this).appLock) { ok(); return }
        val auth = BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) { ok(); return }
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = ok()
            })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Escudo Privado")
                .setSubtitle(reason)
                .setAllowedAuthenticators(auth)
                .build()
        )
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    LaunchedEffect(Unit) { onUnlock() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Lock, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            Text("Escudo Privado bloqueado", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onUnlock) { Text("Desbloquear") }
        }
    }
}

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Início", Icons.Filled.Shield),
    NET("Rede", Icons.Filled.VpnLock),
    AV("Segurança", Icons.Filled.Security),
    PRIV("Privacidade", Icons.Filled.PrivacyTip),
    WELL("Bem-estar", Icons.Filled.HourglassBottom),
}

@Composable
fun Root(onRedoOnboarding: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val ctx = LocalContext.current
    val tampered = remember { Integrity.isTampered(ctx) == true }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow, tonalElevation = 0.dp) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            if (tampered) Text(
                "⚠ Este APK do Escudo foi modificado (assinatura diferente). Reinstale a versão original.",
                color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().background(Red).padding(12.dp)
            )
            Box(Modifier.weight(1f)) {
            when (tab) {
                Tab.HOME -> HomeScreen(onGo = { tab = it }, onRedoOnboarding = onRedoOnboarding)
                Tab.NET -> NetworkScreen()
                Tab.AV -> SecurityScreen()
                Tab.PRIV -> PrivacyScreen()
                Tab.WELL -> WellbeingScreen()
            }
            }
        }
    }
}

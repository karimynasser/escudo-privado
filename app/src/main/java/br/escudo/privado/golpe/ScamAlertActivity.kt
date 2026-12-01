package br.escudo.privado.golpe

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Intents
import br.escudo.privado.data.Notifs
import br.escudo.privado.security.AdminShell
import br.escudo.privado.ui.EscudoTheme
import kotlin.concurrent.thread

/** Alerta de golpe em TELA CHEIA, por cima do app do banco / instalador / acesso remoto. */
class ScamAlertActivity : ComponentActivity() {
    companion object {
        private const val EXTRA_TITLE = "t"
        private const val EXTRA_REASONS = "r"
        private const val EXTRA_PKG = "p"
        private const val EXTRA_ACC = "a"

        /** Mostra em tela cheia se possível; senão, notificação de alta prioridade. */
        fun show(c: Context, title: String, reasons: List<String>, pkg: String?, accessibilityPkgs: List<String> = emptyList()) {
            EventLog.add(c, EventLog.SCAM, "$title — ${reasons.joinToString(" | ")}", pkg)
            if (Settings.canDrawOverlays(c)) {
                c.startActivity(Intent(c, ScamAlertActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(EXTRA_TITLE, title)
                    .putStringArrayListExtra(EXTRA_REASONS, ArrayList(reasons))
                    .putExtra(EXTRA_PKG, pkg)
                    .putStringArrayListExtra(EXTRA_ACC, ArrayList(accessibilityPkgs)))
            } else {
                Notifs.alert(c, 2900 + (title.hashCode() and 0xFF), title, reasons.joinToString("\n"))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.decorView.filterTouchesWhenObscured = true // impede que uma tela falsa por cima "aperte" os botões
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Possível golpe"
        val reasons = intent.getStringArrayListExtra(EXTRA_REASONS).orEmpty()
        val pkg = intent.getStringExtra(EXTRA_PKG)
        val acc = intent.getStringArrayListExtra(EXTRA_ACC).orEmpty()
        onBackPressedDispatcher.addCallback(this) { goHome() }

        setContent {
            EscudoTheme {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF3B0A0A)) {
                    Column(
                        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp).verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Filled.GppMaybe, null, Modifier.size(80.dp), tint = Color(0xFFFCA5A5))
                        Spacer(Modifier.height(12.dp))
                        Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(16.dp))
                        reasons.forEach {
                            Text("• $it", color = Color(0xFFFDE2E2), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("Na dúvida: DESLIGUE a ligação e ligue você mesmo para o número que está atrás do seu cartão.",
                            color = Color.White, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().background(Color(0x33FFFFFF), MaterialTheme.shapes.medium).padding(12.dp))
                        Spacer(Modifier.height(20.dp))
                        Button(onClick = { goHome() }, Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF7F1D1D))) {
                            Text("Sair daqui (recomendado)", fontWeight = FontWeight.Bold)
                        }
                        if (acc.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { removeAccessibility(acc) }, Modifier.fillMaxWidth()) {
                                Text("Desligar a acessibilidade desses apps", color = Color.White)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = {
                            EventLog.add(this@ScamAlertActivity, EventLog.SCAM, "Usuário ignorou o alerta: $title", pkg)
                            finish()
                        }) { Text("Sei o que estou fazendo, continuar", color = Color(0xFFFCA5A5)) }
                    }
                }
            }
        }
    }

    private fun removeAccessibility(pkgs: List<String>) {
        if (AdminShell.ready(this)) {
            thread {
                val ok = AccessibilityGuard.disable(this, pkgs)
                runOnUiThread {
                    Toast.makeText(this, if (ok) "Acessibilidade desligada" else "Não foi possível — abra Configurações > Acessibilidade", Toast.LENGTH_LONG).show()
                    if (!ok) Intents.open(this, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
            }
        } else Intents.open(this, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

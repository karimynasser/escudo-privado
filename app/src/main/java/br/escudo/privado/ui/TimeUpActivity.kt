package br.escudo.privado.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Prefs
import br.escudo.privado.wellbeing.UsageHelper

/** Tela exibida sobre o app quando o limite diário estoura ou um modo Foco está ativo. */
class TimeUpActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PKG = "pkg"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val EXTRA_KIND = "kind"
        const val KIND_LIMIT = "limit"
        const val KIND_FOCUS = "focus"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra(EXTRA_PKG)
        if (pkg == null) { finish(); return }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Tempo esgotado"
        val text = intent.getStringExtra(EXTRA_TEXT) ?: ""
        val kind = intent.getStringExtra(EXTRA_KIND) ?: KIND_LIMIT
        val label = UsageHelper.label(this, pkg)
        onBackPressedDispatcher.addCallback(this) { goHome() }

        setContent {
            EscudoTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            if (kind == KIND_FOCUS) Icons.Filled.NightsStay else Icons.Filled.HourglassBottom,
                            null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text(text, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(24.dp))
                        Button(onClick = { goHome() }, Modifier.fillMaxWidth()) { Text("Ir para a tela inicial") }
                        TextButton(onClick = {
                            val p = Prefs(this@TimeUpActivity)
                            if (kind == KIND_FOCUS) {
                                p.putLong("focus_snooze_$pkg", System.currentTimeMillis() + 15 * 60_000L)
                                EventLog.add(this@TimeUpActivity, EventLog.TIME, "Modo foco adiado 15 min: $label", pkg)
                            } else {
                                p.setDayFlag("ignored_$pkg", UsageHelper.dayKey())
                                EventLog.add(this@TimeUpActivity, EventLog.TIME, "Limite ignorado hoje: $label", pkg)
                            }
                            finish()
                        }) { Text(if (kind == KIND_FOCUS) "Mais 15 minutos" else "Ignorar o limite hoje") }
                    }
                }
            }
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

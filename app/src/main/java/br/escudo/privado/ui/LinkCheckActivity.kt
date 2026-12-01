package br.escudo.privado.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import br.escudo.privado.data.EventLog
import br.escudo.privado.security.LinkCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** "Compartilhar > Verificar link": analisa o link antes de você abrir. */
class LinkCheckActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        val url = LinkCheck.extractUrls(text).firstOrNull() ?: text.trim()
        setContent {
            EscudoTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var result by remember { mutableStateOf<LinkCheck.Result?>(null) }
                    var confirmOpen by remember { mutableStateOf(false) }
                    LaunchedEffect(url) {
                        val r = withContext(Dispatchers.IO) { LinkCheck.check(this@LinkCheckActivity, url) }
                        result = r
                        if (r.verdict == LinkCheck.Verdict.DANGEROUS || r.verdict == LinkCheck.Verdict.SUSPICIOUS)
                            EventLog.add(this@LinkCheckActivity, EventLog.SCAM, "Link verificado (${r.verdict}): ${r.host}")
                    }
                    Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
                        ScreenHeader("Verificar link", "Análise feita no seu aparelho", Icons.Filled.Link)
                        Spacer(Modifier.height(12.dp))
                        Text(url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val r = result
                        if (r == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 16.dp))
                        else LinkVerdict(r)
                        Spacer(Modifier.height(24.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = { finish() }) { Text("Fechar") }
                            if (r != null) OutlinedButton(onClick = {
                                if (r.verdict == LinkCheck.Verdict.DANGEROUS || r.verdict == LinkCheck.Verdict.SUSPICIOUS) confirmOpen = true
                                else open(url)
                            }) { Text("Abrir mesmo assim") }
                        }
                    }
                    if (confirmOpen) AlertDialog(
                        onDismissRequest = { confirmOpen = false },
                        title = { Text("Abrir link suspeito?") },
                        text = { Text("Se abrir, NÃO digite senhas, códigos ou dados de cartão nessa página.") },
                        confirmButton = { TextButton(onClick = { open(url) }) { Text("Abrir", color = Red) } },
                        dismissButton = { TextButton(onClick = { confirmOpen = false }) { Text("Cancelar") } },
                    )
                }
            }
        }
    }

    private fun open(url: String) {
        val u = if (url.contains("://")) url else "https://$url"
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Exception) {}
        finish()
    }
}

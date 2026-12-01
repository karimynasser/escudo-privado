package br.escudo.privado.golpe

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Intents
import br.escudo.privado.security.LinkCheck
import br.escudo.privado.ui.Amber
import br.escudo.privado.ui.EscudoTheme
import br.escudo.privado.ui.Green
import br.escudo.privado.ui.LinkVerdict
import br.escudo.privado.ui.Red
import br.escudo.privado.ui.Section
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors

/**
 * Leitor de QR code seguro: lê pela câmera ou de uma imagem (print recebido no WhatsApp) e,
 * ANTES de abrir, verifica o link contra as listas de golpe ou mostra para quem vai o Pix.
 * As imagens não são salvas nem enviadas.
 */
class QrScanActivity : ComponentActivity() {
    companion object {
        fun open(c: Context) = c.startActivity(Intent(c, QrScanActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent { EscudoTheme { Surface(Modifier.fillMaxSize()) { QrScreen(onClose = { finish() }) } } }
    }
}

private val reader = MultiFormatReader().apply {
    setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
}

/** Decodifica QR de um bitmap (imagem da galeria). */
fun decodeBitmap(bmp: Bitmap): String? = try {
    val w = bmp.width; val h = bmp.height
    val px = IntArray(w * h).also { bmp.getPixels(it, 0, w, 0, 0, w, h) }
    synchronized(reader) { reader.decodeWithState(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, px)))).text }
} catch (_: Exception) { null }

private fun decodeFrame(img: ImageProxy): String? = try {
    val plane = img.planes[0]
    val buf = plane.buffer
    val data = ByteArray(buf.remaining()).also { buf.get(it) }
    val src = PlanarYUVLuminanceSource(data, plane.rowStride, img.height, 0, 0, img.width, img.height, false)
    synchronized(reader) { reader.decodeWithState(BinaryBitmap(HybridBinarizer(src))).text }
} catch (_: Exception) { null } finally { img.close() }

@Composable
fun QrScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var result by remember { mutableStateOf<String?>(null) }
    var pasted by remember { mutableStateOf("") }
    var camOk by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { camOk = it }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val bmp = try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, _, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.isMutableRequired = false
                }
            } catch (_: Exception) { null }
            result = bmp?.let(::decodeBitmap) ?: "\u0000nenhum"
        }
    }

    Column(Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Leitor de QR seguro", style = MaterialTheme.typography.headlineSmall)
        Text("Mostra para onde o QR leva ANTES de abrir. Nada é salvo ou enviado.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val r = result
        if (r == null) {
            if (camOk) CameraBox { if (result == null) result = it }
            else Button(onClick = { perm.launch(Manifest.permission.CAMERA) }, Modifier.fillMaxWidth()) { Text("Usar a câmera") }
            OutlinedButton(onClick = { pick.launch("image/*") }, Modifier.fillMaxWidth()) { Text("Ler QR de uma imagem/print") }
            OutlinedTextField(pasted, { pasted = it }, Modifier.fillMaxWidth(), label = { Text("Ou cole o Pix Copia e Cola / link") }, maxLines = 4)
            Button(onClick = { result = pasted.trim() }, enabled = pasted.isNotBlank()) { Text("Verificar") }
        } else {
            QrResult(r)
            Button(onClick = { result = null; pasted = "" }, Modifier.fillMaxWidth()) { Text("Ler outro") }
        }
        TextButton(onClick = onClose) { Text("Fechar") }
    }
}

@Composable
private fun CameraBox(onCode: (String) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val exec = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { exec.shutdown() } }
    AndroidView(factory = { c ->
        val view = PreviewView(c)
        val future = ProcessCameraProvider.getInstance(c)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(exec) { img -> decodeFrame(img)?.let { code -> view.post { onCode(code) } } }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (_: Exception) {}
        }, ContextCompat.getMainExecutor(ctx))
        view
    }, modifier = Modifier.fillMaxWidth().height(320.dp))
}

@Composable
fun QrResult(raw: String) {
    val ctx = LocalContext.current
    if (raw == "\u0000nenhum") { Text("Nenhum QR code encontrado na imagem.", color = Amber); return }
    val pix = remember(raw) { PixQr.parse(raw) }
    val url = remember(raw) { if (pix == null) LinkCheck.extractUrls(raw).firstOrNull() else null }
    var link by remember(raw) { mutableStateOf<LinkCheck.Result?>(null) }
    LaunchedEffect(url) {
        if (url != null) link = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { LinkCheck.check(ctx, url) }
    }
    LaunchedEffect(raw) {
        EventLog.add(ctx, EventLog.SCAM, "QR verificado: " + when {
            pix != null -> "Pix para ${pix.name ?: "?"} (${pix.keyType ?: "dinâmico"})${if (!pix.crcOk) " — ADULTERADO" else ""}"
            url != null -> "link ${LinkCheck.hostOf(url) ?: url}"
            else -> "texto"
        })
    }
    when {
        pix != null -> Section("Pix", tint = if (PixQr.warnings(pix).any { "ALTERADO" in it }) Red else Green) {
            Text("Recebedor: ${pix.name ?: "(não informado)"}", fontWeight = FontWeight.Bold)
            pix.city?.let { Text("Cidade: $it") }
            pix.amount?.let { Text("Valor: R$ $it", fontWeight = FontWeight.SemiBold) }
            pix.key?.let { Text("Chave (${pix.keyType}): $it") }
            pix.dynamicUrl?.let { Text("Pix dinâmico: $it", style = MaterialTheme.typography.bodySmall) }
            pix.info?.let { Text("Mensagem: $it", style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(6.dp))
            PixQr.warnings(pix).forEach { Text("⚠ $it", color = if ("ALTERADO" in it) Red else Amber) }
            Text("Confira se o NOME acima é de quem você quer pagar. No app do banco, o nome aparece de novo antes de confirmar.",
                style = MaterialTheme.typography.bodySmall)
        }
        url != null -> Section("Link") {
            Text(url, style = MaterialTheme.typography.bodySmall)
            val l = link
            if (l == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else {
                LinkVerdict(l)
                if (l.verdict == LinkCheck.Verdict.SAFE || l.verdict == LinkCheck.Verdict.UNKNOWN)
                    TextButton(onClick = { Intents.open(ctx, Intents.url(if (url.contains("://")) url else "https://$url")) }) { Text("Abrir mesmo assim") }
            }
        }
        else -> Section("Texto") { Text(raw) }
    }
}

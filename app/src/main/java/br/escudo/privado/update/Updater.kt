package br.escudo.privado.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import br.escudo.privado.BuildConfig
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import br.escudo.privado.security.Integrity
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Baixa, VERIFICA e instala a atualização sem sair do app.
 *
 * Antes de instalar, o APK baixado precisa passar por todas as verificações:
 *  1. download só por HTTPS de domínios do GitHub;
 *  2. SHA-256 do arquivo igual ao publicado pelo GitHub na release (quando disponível);
 *  3. mesmo nome de pacote do Escudo;
 *  4. assinado com EXATAMENTE o mesmo certificado do app instalado (a sua chave);
 *  5. versão maior que a instalada (impede voltar para uma versão antiga e vulnerável).
 * Se qualquer uma falhar, o arquivo é apagado e nada é instalado.
 */
object Updater {

    private val ALLOWED_HOSTS = setOf(
        "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com"
    )

    fun isAllowedUrl(u: String): Boolean = try {
        val url = URL(u)
        url.protocol == "https" && url.host.lowercase() in ALLOWED_HOSTS
    } catch (_: Exception) { false }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = s.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun installPermissionIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))

    /** Baixa o APK seguindo redirecionamentos, mas só entre domínios permitidos. */
    fun download(ctx: Context, url: String, progress: (Float) -> Unit): File {
        val dir = File(ctx.cacheDir, "update").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val out = File(dir, "escudo-update.apk")
        var current = url
        repeat(6) {
            if (!isAllowedUrl(current)) throw IOException("Endereço de download não confiável")
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 15_000; c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "EscudoPrivado/${BuildConfig.VERSION_NAME}")
            try {
                when (c.responseCode) {
                    in 300..399 -> {
                        current = URL(URL(current), c.getHeaderField("Location") ?: throw IOException("Redirecionamento inválido")).toString()
                        return@repeat
                    }
                    in 200..299 -> {
                        val total = c.contentLengthLong
                        if (total > 100L * 1024 * 1024) throw IOException("Arquivo grande demais")
                        var done = 0L
                        c.inputStream.use { inp ->
                            out.outputStream().use { o ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = inp.read(buf); if (n <= 0) break
                                    o.write(buf, 0, n); done += n
                                    if (done > 100L * 1024 * 1024) throw IOException("Arquivo grande demais")
                                    if (total > 0) progress(done.toFloat() / total)
                                }
                            }
                        }
                        return out
                    }
                    else -> throw IOException("HTTP ${c.responseCode}")
                }
            } finally { c.disconnect() }
        }
        throw IOException("Redirecionamentos demais")
    }

    data class Verdict(val ok: Boolean, val reason: String)

    /** Pura (testável): decide se o APK pode ser instalado. */
    fun decide(
        pkg: String?, ownPkg: String,
        certs: List<String>, ownCerts: List<String>,
        versionCode: Long, ownVersionCode: Long,
        fileSha: String, expectedSha: String?
    ): Verdict = when {
        expectedSha != null && !expectedSha.equals(fileSha, ignoreCase = true) ->
            Verdict(false, "O arquivo baixado não confere com o publicado (pode ter sido alterado no caminho).")
        pkg == null -> Verdict(false, "O arquivo baixado não é um APK válido.")
        pkg != ownPkg -> Verdict(false, "O APK é de outro app ($pkg).")
        certs.isEmpty() || ownCerts.isEmpty() -> Verdict(false, "Não foi possível ler a assinatura do APK.")
        certs.map { it.lowercase() }.toSet() != ownCerts.map { it.lowercase() }.toSet() ->
            Verdict(false, "ASSINATURA DIFERENTE: este APK não foi assinado com a sua chave. Instalação bloqueada.")
        versionCode <= ownVersionCode -> Verdict(false, "O APK não é mais novo que a versão instalada.")
        else -> Verdict(true, "Assinatura e integridade conferidas.")
    }

    fun verify(ctx: Context, f: File, expectedSha: String?): Verdict {
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNING_CERTIFICATES)
        val certs = info?.signingInfo?.apkContentsSigners
            ?.map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }
            ?: emptyList()
        val own = listOf(Integrity.ownSigningSha256(ctx)).filter { it.isNotEmpty() }
        return decide(info?.packageName, ctx.packageName, certs, own,
            info?.longVersionCode ?: 0L, BuildConfig.VERSION_CODE.toLong(), sha256(f), expectedSha)
    }

    /** Abre a sessão do instalador do Android. A confirmação final é do usuário (exigência do Android). */
    fun install(ctx: Context, f: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            f.inputStream().use { inp ->
                s.openWrite("escudo.apk", 0, f.length()).use { o -> inp.copyTo(o); s.fsync(o) }
            }
            val pi = PendingIntent.getBroadcast(ctx, id,
                Intent(ctx, InstallResultReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            s.commit(pi.intentSender)
        }
        EventLog.add(ctx, EventLog.AV, "Atualização verificada (assinatura OK) e enviada ao instalador")
    }
}

/** Recebe o resultado do instalador; se o Android pedir confirmação, abre a tela dele. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else i.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> EventLog.add(ctx, EventLog.AV, "Atualização instalada")
            else -> {
                val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "erro desconhecido"
                EventLog.add(ctx, EventLog.AV, "Atualização falhou: $msg")
                Notifs.alert(ctx, 2701, "Atualização não instalada", msg.take(200))
            }
        }
        File(ctx.cacheDir, "update").listFiles()?.forEach { it.delete() }
    }
}

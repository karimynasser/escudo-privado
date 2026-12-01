package br.escudo.privado.update

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import br.escudo.privado.BuildConfig
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Net
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Verifica novas versões publicadas como "Release" num repositório do GitHub (ex.: usuario/escudo-privado).
 * Só avisa e abre o download: o Android só instala a atualização se ela tiver a MESMA assinatura
 * do app instalado — ou seja, só versões assinadas com a sua chave.
 */
object UpdateChecker {

    /** [apkSha256]: hash publicado pelo GitHub para o arquivo (campo "digest"), quando existir. */
    data class Release(val version: String, val notes: String, val apkUrl: String?, val pageUrl: String, val apkSha256: String? = null)

    /** "sha256:abc..." -> "abc..."; outros formatos -> null. */
    fun parseDigest(d: String?): String? =
        d?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.takeIf { Regex("^[0-9a-fA-F]{64}$").matches(it) }

    fun isValidRepo(r: String) = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(r.trim())

    /** "v3.1" -> [3,1]. */
    fun parse(v: String): List<Int> = v.trim().removePrefix("v").removePrefix("V")
        .split('.', '-', '_').mapNotNull { it.takeWhile(Char::isDigit).toIntOrNull() }

    fun isNewer(remote: String, local: String): Boolean {
        val a = parse(remote); val b = parse(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun latest(repo: String): Release {
        val j = JSONObject(Net.get("https://api.github.com/repos/${repo.trim()}/releases/latest", 15_000))
        val assets = j.optJSONArray("assets")
        var apk: String? = null
        var sha: String? = null
        if (assets != null) for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val url = a.optString("browser_download_url")
            if (url.endsWith(".apk", ignoreCase = true)) {
                apk = url
                sha = parseDigest(if (a.isNull("digest")) null else a.optString("digest"))
                break
            }
        }
        return Release(j.optString("tag_name"), j.optString("body").take(500), apk, j.optString("html_url"), sha)
    }

    /** Retorna a release se houver versão mais nova; notifica quando [notify]. */
    fun check(ctx: Context, notify: Boolean): Release? {
        val repo = Prefs(ctx).updateRepo
        if (!isValidRepo(repo)) return null
        val r = latest(repo)
        if (!isNewer(r.version, BuildConfig.VERSION_NAME)) return null
        if (notify && Prefs(ctx).getString("update_notified") != r.version) {
            Prefs(ctx).putString("update_notified", r.version)
            EventLog.add(ctx, EventLog.AV, "Nova versão disponível: ${r.version}")
            Notifs.alert(ctx, 2700, "Atualização do Escudo Privado: ${r.version}",
                "Abra o app > Início > Atualizações para baixar. ${r.notes.take(150)}")
        }
        return r
    }

    fun schedule(ctx: Context) {
        val c = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
            "verificar_atualizacao", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS).setConstraints(c).build()
        )
    }
}

class UpdateWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        if (Prefs(applicationContext).autoUpdateCheck) {
            try { UpdateChecker.check(applicationContext, notify = true) } catch (_: Exception) {}
        }
        return Result.success()
    }
}

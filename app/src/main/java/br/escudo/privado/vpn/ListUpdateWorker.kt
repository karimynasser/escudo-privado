package br.escudo.privado.vpn

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Net
import br.escudo.privado.data.Prefs
import java.io.File
import java.util.concurrent.TimeUnit

/** Atualiza as listas de bloqueio online e a lista de hashes de malware (semanal). */
class ListUpdateWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {

    override suspend fun doWork(): Result = Result.success().also { updateNow(applicationContext) }

    companion object {
        private const val NAME = "atualizar_listas"

        fun schedule(ctx: Context) {
            val c = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ListUpdateWorker>(7, TimeUnit.DAYS).setConstraints(c).build()
            )
        }

        fun runOnce(ctx: Context) {
            WorkManager.getInstance(ctx).enqueue(OneTimeWorkRequestBuilder<ListUpdateWorker>().build())
        }

        /** Retorna um resumo do que foi atualizado. */
        fun updateNow(ctx: Context): String {
            val p = Prefs(ctx)
            val out = mutableListOf<String>()
            p.remoteLists.forEach { name ->
                val url = Blocklist.REMOTE[name] ?: return@forEach
                try {
                    val domains = Blocklist.parseList(Net.get(url, 20_000))
                    Blocklist.remoteFile(ctx, name).writeText(domains.joinToString("\n"))
                    out += "$name: ${domains.size} domínios"
                } catch (e: Exception) {
                    out += "$name: falhou (${e.message})"
                }
            }
            if (p.hashListUrl.isNotBlank()) {
                try {
                    val hashes = Net.get(p.hashListUrl, 20_000).lineSequence()
                        .map { it.trim().lowercase() }
                        .filter { it.length == 64 && it.all { c -> c in "0123456789abcdef" } }.toList()
                    File(ctx.filesDir, "hashes_online.txt").writeText(hashes.joinToString("\n"))
                    out += "Hashes de malware: ${hashes.size}"
                } catch (e: Exception) {
                    out += "Hashes: falhou (${e.message})"
                }
            }
            // Antigolpe e antiespionagem (sempre atualizadas, independentemente do filtro)
            try {
                out += "Stalkerware: ${br.escudo.privado.security.Stalkerware.update(ctx)} apps espiões conhecidos"
            } catch (e: Exception) { out += "Stalkerware: falhou (${e.message})" }
            out += "Ameaças: " + br.escudo.privado.security.LinkCheck.update(ctx)
            p.listsUpdated = System.currentTimeMillis()
            val summary = out.joinToString("; ").ifBlank { "nenhuma lista online selecionada" }
            EventLog.add(ctx, EventLog.NET, "Listas atualizadas: $summary")
            if (ShieldVpnService.mode == ShieldVpnService.Mode.FILTER) ShieldVpnService.reloadLists()
            return summary
        }
    }
}

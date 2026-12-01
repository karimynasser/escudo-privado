package br.escudo.privado.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import br.escudo.privado.security.PermissionAudit
import br.escudo.privado.security.Scanner
import java.util.concurrent.TimeUnit

/** Varredura completa automática a cada 6 horas (sobrevive a reinícios). */
class ScanWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val c = applicationContext
        val before = Scanner.load(c)?.findings?.filter { it.score >= 3 }?.map { it.pkg }?.toSet() ?: emptySet()
        val r = Scanner.scanAll(c, deep = false)
        val newRisks = r.findings.filter { it.score >= 3 && it.pkg !in before }
        EventLog.add(c, EventLog.AV,
            "Varredura automática: ${r.scanned} apps, ${r.high} risco alto, ${r.medium} médio")
        if (newRisks.isNotEmpty()) {
            Notifs.alert(c, 2500, "Novos apps suspeitos: ${newRisks.size}",
                newRisks.joinToString("\n") { "${it.label} (${it.level})" })
        }
        PermissionAudit.diffAndLog(c)
        return Result.success()
    }

    companion object {
        private const val NAME = "varredura_periodica"

        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                NAME, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ScanWorker>(6, TimeUnit.HOURS).build()
            )
        }

        fun cancel(ctx: Context) {
            WorkManager.getInstance(ctx).cancelUniqueWork(NAME)
        }
    }
}

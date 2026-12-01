package br.escudo.privado.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs
import br.escudo.privado.reports.Reports
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Roda 1x por dia; aos domingos (ou após 7 dias) gera o relatório semanal e notifica. */
class ReportWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {

    override suspend fun doWork(): Result {
        val c = applicationContext
        val prefs = Prefs(c)
        try { br.escudo.privado.golpe.MonthlyReport.maybeRun(c) } catch (_: Exception) {}
        if (!prefs.weeklyReport) return Result.success()
        val now = System.currentTimeMillis()
        val sunday = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
        val due = now - prefs.lastWeekly > 6 * 86_400_000L
        if ((sunday && due) || now - prefs.lastWeekly > 8 * 86_400_000L) {
            val lines = Reports.weeklyLines(c)
            Reports.pdf(c, "relatorio_semanal_${Reports.stamp()}", lines)
            prefs.lastWeekly = now
            val summary = lines.filter { it.startsWith("== ") }.take(4).joinToString("\n") { it.removePrefix("== ") }
            Notifs.alert(c, 2600, "Seu relatório semanal está pronto", summary)
        }
        return Result.success()
    }

    companion object {
        fun schedule(ctx: Context) {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "relatorio_semanal", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<ReportWorker>(1, TimeUnit.DAYS).build()
            )
        }
    }
}

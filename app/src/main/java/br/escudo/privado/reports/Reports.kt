package br.escudo.privado.reports

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import br.escudo.privado.data.EventLog
import br.escudo.privado.security.Scanner
import br.escudo.privado.vpn.TelemetryStats
import br.escudo.privado.wellbeing.UsageHelper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Relatórios de acesso (câmera, microfone, GPS...) e relatório semanal, com exportação em PDF. */
object Reports {

    val ACCESS_CATEGORIES = listOf(EventLog.CAM, EventLog.MIC, EventLog.GPS)

    data class AppAccess(
        val pkg: String?,
        val label: String,
        var count: Int = 0,
        var durationMs: Long = 0,
        var night: Int = 0,
        var hidden: Int = 0,
    )

    data class CategoryReport(
        val category: String,
        val count: Int,
        val durationMs: Long,
        val hidden: Int,
        val night: Int,
        val apps: List<AppAccess>,
    )

    data class AccessReport(
        val since: Long,
        val categories: List<CategoryReport>,
        val timeline: List<EventLog.Entry>,
        val permissionChanges: Int,
        val vpnDrops: Int,
        val riskyApps: Int,
        val wifiAlerts: Int,
        val telemetryTop: List<Pair<String, Long>>,
    )

    private fun isNight(t: Long): Boolean {
        val c = Calendar.getInstance().apply { timeInMillis = t }
        return c.get(Calendar.HOUR_OF_DAY) < 6
    }

    /** Eventos de início de uso têm duração 0; eventos de término carregam a duração. */
    fun accessReport(ctx: Context, days: Int): AccessReport {
        val since = System.currentTimeMillis() - days * 86_400_000L
        val all = EventLog.read(ctx, limit = 8000, since = since)
        val cats = ACCESS_CATEGORIES.map { cat ->
            val ev = all.filter { it.category == cat }
            val starts = ev.filter { it.durationMs == 0L }
            val ends = ev.filter { it.durationMs > 0L }
            val byApp = LinkedHashMap<String, AppAccess>()
            fun key(p: String?) = p ?: "__oculto__"
            fun entry(p: String?) = byApp.getOrPut(key(p)) {
                AppAccess(p, if (p == null) "Sem app visível (2º plano/tela apagada)" else UsageHelper.label(ctx, p))
            }
            starts.forEach { e ->
                val a = entry(e.pkg)
                a.count++
                if (isNight(e.time)) a.night++
                if (e.pkg == null) a.hidden++
            }
            ends.forEach { e -> entry(e.pkg).durationMs += e.durationMs }
            CategoryReport(
                cat, starts.size, ends.sumOf { it.durationMs },
                starts.count { it.pkg == null }, starts.count { isNight(it.time) },
                byApp.values.sortedByDescending { it.count },
            )
        }
        val telemetry = TelemetryStats.snapshot(ctx).take(10).map { UsageHelper.label(ctx, it.app) to it.total }
        return AccessReport(
            since = since,
            categories = cats,
            timeline = all.filter { it.category in ACCESS_CATEGORIES && it.durationMs == 0L },
            permissionChanges = all.count { it.category == EventLog.PERM },
            vpnDrops = all.count { it.category == EventLog.VPN && it.message.contains("CAIU") },
            riskyApps = Scanner.load(ctx)?.findings?.count { it.score >= 3 } ?: 0,
            wifiAlerts = all.count { it.category == EventLog.WIFI && it.message.startsWith("ALERTA") },
            telemetryTop = telemetry,
        )
    }

    fun fmtDur(ms: Long): String {
        val s = ms / 1000
        return when {
            s >= 3600 -> "${s / 3600}h ${(s % 3600) / 60}min"
            s >= 60 -> "${s / 60}min ${s % 60}s"
            else -> "${s}s"
        }
    }

    private val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))

    fun accessReportLines(ctx: Context, r: AccessReport): List<String> {
        val l = mutableListOf<String>()
        l += "RELATÓRIO DE ACESSOS — Escudo Privado"
        l += "Período: ${df.format(Date(r.since))} até ${df.format(Date())}"
        l += ""
        r.categories.forEach { c ->
            l += "== ${c.category}: ${c.count} usos, tempo total ${fmtDur(c.durationMs)}"
            l += "   Sem app visível: ${c.hidden} • Madrugada (00h–06h): ${c.night}"
            c.apps.forEach { a ->
                l += "   - ${a.label}: ${a.count}x, ${fmtDur(a.durationMs)}" +
                    (if (a.night > 0) ", ${a.night} na madrugada" else "")
            }
            l += ""
        }
        l += "== Outras atividades"
        l += "   Mudanças de permissão: ${r.permissionChanges}"
        l += "   Quedas de VPN: ${r.vpnDrops}"
        l += "   Alertas de Wi-Fi: ${r.wifiAlerts}"
        l += "   Apps suspeitos (última verificação): ${r.riskyApps}"
        if (r.telemetryTop.isNotEmpty()) {
            l += "   Apps que mais tentaram enviar telemetria (bloqueados):"
            r.telemetryTop.forEach { (app, n) -> l += "     - $app: $n" }
        }
        l += ""
        l += "== Linha do tempo"
        r.timeline.take(300).forEach { e ->
            l += "${df.format(Date(e.time))} [${e.category}] ${e.message}"
        }
        return l
    }

    /** Resumo semanal: tempo de tela vs semana anterior + segurança. */
    fun weeklyLines(ctx: Context): List<String> {
        val l = mutableListOf<String>()
        l += "RELATÓRIO SEMANAL — Escudo Privado"
        l += "Gerado em ${df.format(Date())}"
        l += ""
        if (UsageHelper.hasAccess(ctx)) {
            val now = System.currentTimeMillis()
            val thisWeek = UsageHelper.stats(ctx, UsageHelper.startOfDay(6), now)
            val lastWeek = UsageHelper.stats(ctx, UsageHelper.startOfDay(13), UsageHelper.startOfDay(6))
            val diff = if (lastWeek.total > 0) ((thisWeek.total - lastWeek.total) * 100 / lastWeek.total) else 0
            l += "== Tempo de tela (7 dias): ${UsageHelper.fmt(thisWeek.total)} (${if (diff >= 0) "+" else ""}$diff% vs semana anterior)"
            l += "   Média diária: ${UsageHelper.fmt(thisWeek.total / 7)} • Desbloqueios: ${thisWeek.unlocks}"
            l += "   Apps mais usados:"
            thisWeek.perApp.entries.sortedByDescending { it.value }.take(8).forEach {
                l += "   - ${UsageHelper.label(ctx, it.key)}: ${UsageHelper.fmt(it.value)}"
            }
            l += ""
        }
        val r = accessReport(ctx, 7)
        l += accessReportLines(ctx, r).drop(3).takeWhile { !it.startsWith("== Linha do tempo") }
        return l
    }

    /** Gera um PDF A4 simples com as linhas e devolve o arquivo. */
    fun pdf(ctx: Context, name: String, lines: List<String>): File {
        val doc = PdfDocument()
        val title = Paint().apply { textSize = 15f; typeface = Typeface.DEFAULT_BOLD }
        val body = Paint().apply { textSize = 9.5f; typeface = Typeface.MONOSPACE }
        val maxChars = 98
        val wrapped = lines.flatMap { line ->
            if (line.length <= maxChars) listOf(line) else line.chunked(maxChars)
        }
        var pageNo = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
        var y = 48f
        wrapped.forEachIndexed { i, line ->
            if (y > 805) {
                doc.finishPage(page)
                pageNo++
                page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
                y = 48f
            }
            val p = if (i == 0) title else body
            page.canvas.drawText(line, 36f, y, p)
            y += if (i == 0) 24f else 13f
        }
        doc.finishPage(page)
        val dir = File(ctx.cacheDir, "relatorios").apply { mkdirs() }
        val f = File(dir, "$name.pdf")
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }

    fun share(ctx: Context, f: File) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(send, "Compartilhar relatório").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun stamp(): String = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
}

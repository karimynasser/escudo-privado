package br.escudo.privado.golpe

import android.content.Context
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import br.escudo.privado.reports.Reports
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Relatório mensal de segurança em PDF: o que aconteceu nos últimos 30 dias e o que falta resolver. */
object MonthlyReport {
    private val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR"))

    fun lines(c: Context, days: Int = 30): List<String> {
        val since = System.currentTimeMillis() - days * 86_400_000L
        val ev = EventLog.read(c, 8000, since)
        fun count(pred: (EventLog.Entry) -> Boolean) = ev.count(pred)
        val l = mutableListOf<String>()
        l += "RELATÓRIO MENSAL DE SEGURANÇA — ${GolpeHooks.appName}"
        l += "Período: últimos $days dias • gerado em ${df.format(Date())}"
        l += ""
        l += "== Golpes e ameaças"
        l += "   Alertas de golpe: ${count { it.category == EventLog.SCAM && !it.message.startsWith("Banco Seguro: ") && !it.message.startsWith("QR verificado") }}"
        l += "   Aberturas de banco verificadas: ${count { it.message.startsWith("Banco Seguro:") }}"
        l += "   QR codes / Pix verificados: ${count { it.message.startsWith("QR verificado") }}"
        l += "   Apps com risco detectados pelo antivírus: ${count { it.category == EventLog.AV && it.message.startsWith("RISCO") }}"
        l += "   Rastreadores seguindo você: ${count { it.message.startsWith("RASTREADOR") }}"
        l += ""
        l += "== Aparelho"
        l += "   Tentativas erradas de desbloqueio: ${count { it.category == EventLog.LOCK && it.message.startsWith("Tentativa de desbloqueio ERRADA") }}"
        l += "   Mudanças de chip: ${count { it.category == EventLog.SIM }}"
        l += "   Alertas de Wi-Fi/rede: ${count { (it.category == EventLog.WIFI || it.category == EventLog.NET) && it.message.contains("ALERTA") }}"
        l += "   Usos da senha de coação: ${count { it.message.startsWith("SENHA DE COAÇÃO") }}"
        val integ = EventLog.verify(c)
        l += "   Registro de eventos: " + if (integ.ok) "íntegro (${integ.checked} eventos conferidos)" else "ADULTERADO (${integ.broken} quebra(s)${if (integ.truncated) ", final apagado" else ""})"
        l += ""
        l += "== Pendências"
        val risk = try { ScreenRisk.check(c) } catch (_: Exception) { null }
        val patch = Hygiene.patchAgeDays()
        val old = try { Hygiene.oldApps(c) } catch (_: Exception) { emptyList() }
        var pend = 0
        risk?.accessibility?.forEach { l += "   - \"${it.label}\" tem acessibilidade ligada (lê a tela)"; pend++ }
        risk?.remoteAccess?.forEach { l += "   - App de acesso remoto instalado: ${it.label}"; pend++ }
        if (patch > 90) { l += "   - Atualização de segurança do Android tem $patch dias: atualize o sistema"; pend++ }
        old.take(10).forEach { l += "   - ${it.label}: ${it.reason}"; pend++ }
        if (pend == 0) l += "   Nenhuma pendência. Muito bem!"
        l += ""
        l += "== Eventos importantes"
        ev.filter { e -> listOf("ALERTA", "RISCO", "RASTREADOR", "COAÇÃO", "ERRADA", "REMOVIDO", "TROCADO", "ganhou").any { it in e.message } }
            .take(60).forEach { l += "${df.format(Date(it.time))} [${it.category}] ${it.message}" }
        return l
    }

    fun generate(c: Context): File = Reports.pdf(c, "seguranca_mensal_${Reports.stamp()}", lines(c))

    /** Chamado 1x por dia pelo agendador do app: gera no dia 1º (ou se passou de 31 dias). */
    fun maybeRun(c: Context) {
        val gs = GolpeSettings(c)
        if (!gs.monthlyReport) return
        val now = System.currentTimeMillis()
        val day1 = java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_MONTH) == 1
        if ((day1 && now - gs.lastMonthly > 20 * 86_400_000L) || now - gs.lastMonthly > 31 * 86_400_000L) {
            val lines = lines(c)
            Reports.pdf(c, "seguranca_mensal_${Reports.stamp()}", lines)
            gs.lastMonthly = now
            val pend = lines.dropWhile { it != "== Pendências" }.drop(1).takeWhile { it.isNotBlank() }
            Notifs.alert(c, 2980, "Relatório mensal de segurança pronto",
                if (pend.firstOrNull()?.contains("Nenhuma") == true) "Sem pendências este mês." else "${pend.size} pendência(s). Abra o app para ver.")
        }
        // Atualização de segurança muito antiga: lembra 1x por mês
        val patch = Hygiene.patchAgeDays()
        if (patch > 90 && now - gs.long("patch_warn") > 30 * 86_400_000L) {
            gs.putLong("patch_warn", now)
            Notifs.alert(c, 2981, "Android desatualizado há $patch dias",
                "Atualize em Configurações > Atualização de software. Atualizações corrigem falhas exploradas por golpistas.")
        }
    }
}

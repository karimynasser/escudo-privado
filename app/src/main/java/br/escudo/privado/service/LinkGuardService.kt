package br.escudo.privado.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Notifs
import br.escudo.privado.data.Prefs
import br.escudo.privado.security.LinkCheck
import br.escudo.privado.ui.LinkCheckActivity
import br.escudo.privado.wellbeing.UsageHelper
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Antigolpe: lê os LINKS que chegam em notificações (SMS, WhatsApp, Telegram, e-mail...) e avisa
 * na hora se forem de phishing/malware. Tudo é analisado no aparelho; o texto das mensagens não é
 * guardado — só o domínio suspeito vai para o registro.
 */
class LinkGuardService : NotificationListenerService() {

    private val exec = Executors.newSingleThreadExecutor()
    private val recent = ConcurrentHashMap<String, Long>()

    @Suppress("DEPRECATION")
    private fun textOf(n: Notification): String {
        val ex = n.extras ?: return ""
        val parts = mutableListOf<CharSequence>()
        ex.getCharSequence(Notification.EXTRA_TITLE)?.let { parts += it }
        ex.getCharSequence(Notification.EXTRA_TEXT)?.let { parts += it }
        ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { parts += it }
        ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.let { parts.addAll(it) }
        ex.getParcelableArray(Notification.EXTRA_MESSAGES)?.forEach { m ->
            (m as? Bundle)?.getCharSequence("text")?.let { parts += it }
        }
        return parts.joinToString(" ")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val text = textOf(sbn.notification)
        if (!text.contains('.')) return
        val pkg = sbn.packageName
        exec.execute {
            try {
                if (!Prefs(this).linkGuard) return@execute
                for (url in LinkCheck.extractUrls(text).take(6)) {
                    val r = LinkCheck.check(this, url)
                    if (r.verdict != LinkCheck.Verdict.DANGEROUS && r.verdict != LinkCheck.Verdict.SUSPICIOUS) continue
                    val now = System.currentTimeMillis()
                    if ((recent[r.host] ?: 0L) > now - 3_600_000L) continue
                    recent[r.host] = now
                    val app = UsageHelper.label(this, pkg)
                    val level = if (r.verdict == LinkCheck.Verdict.DANGEROUS) "PERIGOSO" else "suspeito"
                    EventLog.add(this, EventLog.SCAM, "Link $level recebido no $app: ${r.host} — ${r.reasons.joinToString("; ")}", pkg)
                    showAlert(r, app, level)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun showAlert(r: LinkCheck.Result, app: String, level: String) {
        val open = PendingIntent.getActivity(
            this, r.host.hashCode(),
            Intent(this, LinkCheckActivity::class.java).putExtra(Intent.EXTRA_TEXT, r.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        Notifs.alertWithIntent(this, 5000 + (r.host.hashCode() and 0xFFF),
            "⚠ Link $level no $app", "${r.host}\n${r.reasons.joinToString("\n")}\nNÃO abra nem informe dados.", open)
    }

    override fun onDestroy() {
        exec.shutdownNow()
        super.onDestroy()
    }
}

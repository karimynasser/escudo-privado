package br.escudo.privado.wellbeing

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Contabiliza tempo de uso por app a partir dos eventos do sistema (mesma fonte do Bem-estar digital). */
object UsageHelper {

    fun hasAccess(c: Context): Boolean {
        val ops = c.getSystemService(AppOpsManager::class.java)
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun startOfDay(daysAgo: Int = 0): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.DAY_OF_YEAR, -daysAgo)
        return cal.timeInMillis
    }

    fun dayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(System.currentTimeMillis())

    private fun ignored(c: Context): Set<String> {
        val home = c.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName
        return setOfNotNull(home, "android", "com.android.systemui", c.packageName)
    }

    data class DayStats(val perApp: Map<String, Long>, val unlocks: Int) {
        val total: Long get() = perApp.values.sum()
    }

    /** Tempo em primeiro plano por app (ms) e número de desbloqueios entre start e end. */
    fun stats(c: Context, start: Long, end: Long): DayStats {
        val usm = c.getSystemService(UsageStatsManager::class.java)
        val events = usm.queryEvents(start, end)
        val skip = ignored(c)
        val open = HashMap<String, Long>()
        val seen = HashSet<String>()
        val total = HashMap<String, Long>()
        var unlocks = 0
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    seen += pkg
                    open.putIfAbsent(pkg, e.timeStamp)
                }
                UsageEvents.Event.ACTIVITY_PAUSED -> {
                    val s = open.remove(pkg) ?: if (pkg !in seen) start else null
                    seen += pkg
                    if (s != null && pkg !in skip) total[pkg] = (total[pkg] ?: 0L) + (e.timeStamp - s)
                }
                UsageEvents.Event.KEYGUARD_HIDDEN -> unlocks++
            }
        }
        val now = minOf(end, System.currentTimeMillis())
        open.forEach { (pkg, s) -> if (pkg !in skip) total[pkg] = (total[pkg] ?: 0L) + (now - s) }
        return DayStats(total.filterValues { it > 0 }, unlocks)
    }

    fun today(c: Context): DayStats = stats(c, startOfDay(), System.currentTimeMillis())

    /** Totais dos últimos 7 dias (do mais antigo para hoje). */
    fun week(c: Context): List<Pair<String, Long>> {
        val fmt = SimpleDateFormat("EEE", Locale("pt", "BR"))
        return (6 downTo 0).map { d ->
            val s = startOfDay(d)
            val e = if (d == 0) System.currentTimeMillis() else startOfDay(d - 1)
            fmt.format(s).replace(".", "") to stats(c, s, e).total
        }
    }

    /** App atualmente em primeiro plano (melhor estimativa). */
    fun foregroundApp(c: Context): String? {
        val usm = c.getSystemService(UsageStatsManager::class.java)
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(now - 3 * 3_600_000L, now)
        var current: String? = null
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> current = e.packageName
                UsageEvents.Event.ACTIVITY_PAUSED -> if (e.packageName == current) current = null
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> current = null
            }
        }
        return current
    }

    fun label(c: Context, pkg: String): String = try {
        val pm = c.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    fun fmt(ms: Long): String {
        val m = ms / 60_000
        return if (m >= 60) "${m / 60}h ${m % 60}min" else "${m}min"
    }
}

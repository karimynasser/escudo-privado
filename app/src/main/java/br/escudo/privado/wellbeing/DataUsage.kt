package br.escudo.privado.wellbeing

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process

/**
 * Internet gasta por app (dados móveis e Wi-Fi), separando o que foi usado em SEGUNDO PLANO —
 * um app que gasta muito sem estar aberto é um sinal clássico de rastreamento ou spyware.
 * Usa a mesma permissão de "acesso ao uso" do bem-estar digital.
 */
object DataUsage {

    data class AppData(
        val uid: Int,
        val pkg: String?,
        val label: String,
        val mobile: Long,
        val wifi: Long,
        val background: Long,
    ) {
        val total get() = mobile + wifi
    }

    data class Summary(val apps: List<AppData>, val mobileTotal: Long, val wifiTotal: Long)

    private class Acc { var mobile = 0L; var wifi = 0L; var bg = 0L }

    @Suppress("DEPRECATION")
    fun query(c: Context, start: Long, end: Long = System.currentTimeMillis()): Summary {
        val nsm = c.getSystemService(NetworkStatsManager::class.java)
        val acc = HashMap<Int, Acc>()
        for (type in intArrayOf(ConnectivityManager.TYPE_MOBILE, ConnectivityManager.TYPE_WIFI)) {
            val stats = try { nsm.querySummary(type, null, start, end) } catch (_: Exception) { null } ?: continue
            val b = NetworkStats.Bucket()
            while (stats.hasNextBucket()) {
                stats.getNextBucket(b)
                val bytes = b.rxBytes + b.txBytes
                if (bytes <= 0) continue
                val a = acc.getOrPut(b.uid) { Acc() }
                if (type == ConnectivityManager.TYPE_MOBILE) a.mobile += bytes else a.wifi += bytes
                if (b.state == NetworkStats.Bucket.STATE_DEFAULT) a.bg += bytes
            }
            stats.close()
        }
        val pm = c.packageManager
        val apps = acc.map { (uid, a) ->
            val pkgs = try { pm.getPackagesForUid(uid)?.toList() } catch (_: Exception) { null } ?: emptyList()
            val pkg = pkgs.firstOrNull()
            val label = when {
                uid == NetworkStats.Bucket.UID_REMOVED -> "Apps desinstalados"
                uid == NetworkStats.Bucket.UID_TETHERING -> "Roteador / ancoragem"
                uid == Process.SYSTEM_UID -> "Sistema Android"
                pkg == null -> "Sistema (uid $uid)"
                pkgs.size > 1 -> "${UsageHelper.label(c, pkg)} +${pkgs.size - 1}"
                else -> UsageHelper.label(c, pkg)
            }
            AppData(uid, pkg, label, a.mobile, a.wifi, a.bg)
        }.sortedByDescending { it.total }
        return Summary(apps, apps.sumOf { it.mobile }, apps.sumOf { it.wifi })
    }

    fun fmt(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.2f GB".format(bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
        else -> "$bytes B"
    }
}

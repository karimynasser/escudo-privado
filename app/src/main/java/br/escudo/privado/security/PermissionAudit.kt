package br.escudo.privado.security

import android.Manifest
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import br.escudo.privado.data.EventLog
import br.escudo.privado.data.Prefs

/** Registro de quais apps têm acesso a câmera, microfone, localização, contatos, etc. */
object PermissionAudit {

    data class Group(val name: String, val perms: List<String>)

    val GROUPS = listOf(
        Group("Câmera", listOf(Manifest.permission.CAMERA)),
        Group("Microfone", listOf(Manifest.permission.RECORD_AUDIO)),
        Group("Localização", listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)),
        Group("Localização em 2º plano", listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)),
        Group("Contatos", listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)),
        Group("SMS", listOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS)),
        Group("Chamadas", listOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)),
        Group("Fotos e vídeos", listOf("android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO", Manifest.permission.READ_EXTERNAL_STORAGE)),
        Group("Agenda", listOf(Manifest.permission.READ_CALENDAR)),
        Group("Sensores corporais", listOf(Manifest.permission.BODY_SENSORS, Manifest.permission.ACTIVITY_RECOGNITION)),
        Group("Dispositivos próximos", listOf(Manifest.permission.BLUETOOTH_SCAN, "android.permission.NEARBY_WIFI_DEVICES")),
    )

    data class AppAccess(
        val pkg: String,
        val label: String,
        val system: Boolean,
        val groups: Set<String>,
        val lastUsed: Long,
    )

    @Suppress("DEPRECATION")
    fun audit(c: Context, includeSystem: Boolean): List<AppAccess> {
        val pm = c.packageManager
        val now = System.currentTimeMillis()
        val lastUsed: Map<String, Long> = try {
            val usm = c.getSystemService(UsageStatsManager::class.java)
            usm.queryAndAggregateUsageStats(now - 30L * 86_400_000, now).mapValues { it.value.lastTimeUsed }
        } catch (_: Exception) {
            emptyMap()
        }
        return pm.getInstalledPackages(PackageManager.GET_PERMISSIONS).mapNotNull { pi ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            val system = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0
            if (system && !includeSystem) return@mapNotNull null
            if (pi.packageName == c.packageName) return@mapNotNull null
            val groups = grantedGroups(pi)
            if (groups.isEmpty()) return@mapNotNull null
            AppAccess(pi.packageName, pm.getApplicationLabel(ai).toString(), system, groups, lastUsed[pi.packageName] ?: 0L)
        }.sortedBy { it.label.lowercase() }
    }

    private fun grantedGroups(pi: PackageInfo): Set<String> {
        val req = pi.requestedPermissions ?: return emptySet()
        val flags = pi.requestedPermissionsFlags ?: return emptySet()
        val granted = HashSet<String>()
        req.forEachIndexed { i, p ->
            if (flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0) granted += p
        }
        return GROUPS.filter { g -> g.perms.any { it in granted } }.map { it.name }.toSet()
    }

    /** Compara com o último retrato e registra apps que ganharam ou perderam acessos. */
    fun diffAndLog(c: Context): List<String> {
        val pm = c.packageManager
        val now = audit(c, includeSystem = false)
        val current = now.flatMap { a -> a.groups.map { "${a.pkg}|$it" } }.toSet()
        val prefs = Prefs(c)
        val old = prefs.permSnapshot
        val changes = mutableListOf<String>()
        if (old != null) {
            fun label(pkg: String) = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) { pkg }
            (current - old).forEach {
                val (pkg, g) = it.split('|', limit = 2)
                val msg = "${label(pkg)} recebeu acesso a: $g"
                EventLog.add(c, EventLog.PERM, msg); changes += msg
            }
            (old - current).forEach {
                val (pkg, g) = it.split('|', limit = 2)
                val msg = "${label(pkg)} perdeu acesso a: $g"
                EventLog.add(c, EventLog.PERM, msg); changes += msg
            }
        }
        prefs.permSnapshot = current
        return changes
    }
}

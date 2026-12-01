package br.escudo.privado.golpe

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Atualizações em dia:
 *  - idade da atualização de segurança do Android;
 *  - apps ABANDONADOS (sem atualização há mais de 1 ano) e apps feitos para versões antigas do
 *    Android, que escapam de proteções modernas (ex.: acesso a arquivos e à localização em 2º plano).
 */
object Hygiene {
    data class OldApp(val pkg: String, val label: String, val daysSinceUpdate: Long, val targetSdk: Int, val reason: String)

    fun patchAgeDays(patch: String = Build.VERSION.SECURITY_PATCH, today: LocalDate = LocalDate.now()): Long =
        try { ChronoUnit.DAYS.between(LocalDate.parse(patch), today) } catch (_: Exception) { -1L }

    /** Pura: decide se um app é "velho" e por quê. */
    fun reason(daysSinceUpdate: Long, targetSdk: Int): String? = when {
        targetSdk in 1..28 -> "Feito para Android ${sdkName(targetSdk)} ou anterior: escapa de proteções modernas."
        daysSinceUpdate > 730 -> "Sem atualização há mais de 2 anos (abandonado?)."
        daysSinceUpdate > 365 && targetSdk < 31 -> "Sem atualização há mais de 1 ano e feito para Android antigo."
        else -> null
    }

    private fun sdkName(sdk: Int) = when (sdk) {
        in 1..22 -> "5"; 23 -> "6"; 24, 25 -> "7"; 26, 27 -> "8"; 28 -> "9"; 29 -> "10"; 30 -> "11"; else -> "12+"
    }

    @Suppress("DEPRECATION")
    fun oldApps(c: Context): List<OldApp> {
        val pm = c.packageManager
        val now = System.currentTimeMillis()
        return pm.getInstalledPackages(0).mapNotNull { pi ->
            val ai = pi.applicationInfo ?: return@mapNotNull null
            if (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return@mapNotNull null
            if (pm.getLaunchIntentForPackage(pi.packageName) == null) return@mapNotNull null
            val days = (now - pi.lastUpdateTime) / 86_400_000L
            val r = reason(days, ai.targetSdkVersion) ?: return@mapNotNull null
            OldApp(pi.packageName, pm.getApplicationLabel(ai).toString(), days, ai.targetSdkVersion, r)
        }.sortedBy { it.targetSdk }
    }
}

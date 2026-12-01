package br.escudo.privado.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/** Atalhos para telas do sistema (com fallback, já que a Samsung muda alguns caminhos). */
object Intents {
    fun open(ctx: Context, vararg candidates: Intent?) {
        for (i in candidates) {
            if (i == null) continue
            try {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
            }
        }
        ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun action(action: String) = Intent(action)

    fun appDetails(pkg: String) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

    fun uninstall(pkg: String) = Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))
    fun url(u: String) = Intent(Intent.ACTION_VIEW, Uri.parse(u))
    fun usageAccess() = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    fun overlay(pkg: String) = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg"))
    fun vpnSettings() = Intent(Settings.ACTION_VPN_SETTINGS)
    fun privacyDashboard() = Intent("android.intent.action.REVIEW_PERMISSION_USAGE")
    fun privacySettings() = Intent(Settings.ACTION_PRIVACY_SETTINGS)
    fun securitySettings() = Intent(Settings.ACTION_SECURITY_SETTINGS)
    fun adsSettings() = Intent("com.google.android.gms.settings.ADS_PRIVACY")
    fun privateDns() = Intent("android.settings.PRIVATE_DNS_SETTINGS")
    fun wireless() = Intent(Settings.ACTION_WIRELESS_SETTINGS)

    /** Pede ao Android para não restringir o app em segundo plano. */
    fun batteryExemption(pkg: String) =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg"))

    /** Tela de bateria da Samsung ("Limites de uso em segundo plano" / apps que nunca dormem). */
    fun samsungBattery() = Intent().setClassName(
        "com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"
    )

    fun batteryList() = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun isBatteryExempt(ctx: Context): Boolean =
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)
}

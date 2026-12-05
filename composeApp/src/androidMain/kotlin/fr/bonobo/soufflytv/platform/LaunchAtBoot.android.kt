package fr.bonobo.soufflytv.platform

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import fr.bonobo.soufflytv.MainActivity

/*
 * Lancement au démarrage : un récepteur de « démarrage terminé », désactivé tant que le réglage est éteint
 * (Android ne réveille alors même pas l'appli). Son état est le réglage lui-même : il survit aux mises à jour.
 *
 * Depuis Android 10, une appli ne peut ouvrir un écran depuis l'arrière-plan qu'avec l'autorisation
 * « Afficher par-dessus les autres applis » : on la demande en activant le réglage.
 */

/** Démarrage terminé : on ouvre SoufflyTV. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in BOOT_ACTIONS) return
        try {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            )
        } catch (_: Exception) {
            // refusé par Android (autorisation retirée) : la box démarre normalement
        }
    }

    private companion object {
        val BOOT_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            // démarrage rapide de certaines box et TV
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
        )
    }
}

actual val launchAtBootSupported: Boolean = true

private fun bootReceiver(context: Context) = ComponentName(context, BootReceiver::class.java)

actual fun isLaunchAtBoot(): Boolean {
    val context = AndroidApp.context
    return context.packageManager.getComponentEnabledSetting(bootReceiver(context)) ==
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
}

actual fun setLaunchAtBoot(enabled: Boolean) {
    val context = AndroidApp.context
    context.packageManager.setComponentEnabledSetting(
        bootReceiver(context),
        if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )
    if (enabled && needsOverlayPermission(context)) openOverlaySettings(context)
}

actual fun launchAtBootProblem(): String? {
    val context = AndroidApp.context
    if (!isLaunchAtBoot() || !needsOverlayPermission(context)) return null
    val adb = "adb shell appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow"
    return if (overlaySettingsIntent(context).resolveActivity(context.packageManager) != null) {
        "Encore une étape : autorise « Afficher par-dessus les autres applis » pour SoufflyTV " +
            "(désactive puis réactive ce réglage pour rouvrir l'écran d'Android). Sans elle, Android bloque le lancement"
    } else {
        // Beaucoup de box Android TV n'ont pas cet écran : l'autorisation se donne une fois depuis un ordinateur
        "Cette box n'a pas l'écran d'autorisation « Afficher par-dessus les autres applis ». " +
            "Donne-la une fois depuis un ordinateur, en ADB : $adb"
    }
}

private fun needsOverlayPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !Settings.canDrawOverlays(context)

private fun overlaySettingsIntent(context: Context) =
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

private fun openOverlaySettings(context: Context) {
    try {
        context.startActivity(overlaySettingsIntent(context))
    } catch (_: ActivityNotFoundException) {
        // pas d'écran pour ça (Android TV) : launchAtBootProblem() donne la commande ADB
    } catch (_: SecurityException) {
    }
}

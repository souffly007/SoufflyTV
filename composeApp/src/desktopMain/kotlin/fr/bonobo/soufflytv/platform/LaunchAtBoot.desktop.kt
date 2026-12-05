package fr.bonobo.soufflytv.platform

// Ordinateur : se règle dans le système (applications au démarrage de KDE, de Windows…)
actual val launchAtBootSupported: Boolean = false

actual fun isLaunchAtBoot(): Boolean = false

actual fun setLaunchAtBoot(enabled: Boolean) = Unit

actual fun launchAtBootProblem(): String? = null

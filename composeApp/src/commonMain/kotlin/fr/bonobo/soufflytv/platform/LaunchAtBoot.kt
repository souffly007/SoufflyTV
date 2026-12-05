package fr.bonobo.soufflytv.platform

/*
 * Lancer SoufflyTV tout seul au démarrage de l'appareil (box Android TV).
 * Réglage propre à l'appareil : il n'est pas dans les réglages sauvegardés ni restaurés.
 */

/** Ce réglage existe sur cet appareil (Android seulement). */
expect val launchAtBootSupported: Boolean

/** SoufflyTV se lance au démarrage de l'appareil. */
expect fun isLaunchAtBoot(): Boolean

/**
 * Active ou désactive le lancement au démarrage. En l'activant, ouvre si besoin l'écran d'Android
 * où l'on donne l'autorisation nécessaire.
 */
expect fun setLaunchAtBoot(enabled: Boolean)

/**
 * Ce qui empêche encore le lancement au démarrage (autorisation manquante), avec la marche à suivre ;
 * null si tout est prêt.
 */
expect fun launchAtBootProblem(): String?

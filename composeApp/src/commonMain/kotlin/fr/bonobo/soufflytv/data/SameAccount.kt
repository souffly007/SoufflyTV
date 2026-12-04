package fr.bonobo.soufflytv.data

import fr.bonobo.soufflytv.model.Source

/*
 * Repérer un compte déjà enregistré, pour que l'appairage et la restauration d'une sauvegarde
 * ne créent pas de doublon. Les playlists importées en fichier se comparent sur leur contenu, dans AppState.
 */

/**
 * Adresse ramenée à une forme comparable : sans http(s)://, hôte en minuscules,
 * sans port par défaut ni « / » final. « HTTP://Serveur.fr:80/ » et « serveur.fr » donnent la même chose.
 */
internal fun urlKey(input: String): String {
    val trimmed = input.trim()
    val scheme = trimmed.substringBefore("://", "").lowercase()
    val rest = trimmed.substringAfter("://", trimmed)
    val slash = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
    var host = rest.substring(0, slash).lowercase()
    if (scheme != "https") host = host.removeSuffix(":80")
    if (scheme != "http") host = host.removeSuffix(":443")
    return host + rest.substring(slash).trimEnd('/')
}

/** Même compte : même serveur et identifiant (Xtream), même portail et MAC (Stalker), même lien (M3U). */
fun sameAccount(a: Source, b: Source): Boolean = when {
    a is Source.Xtream && b is Source.Xtream ->
        urlKey(a.server) == urlKey(b.server) && a.username.trim() == b.username.trim()
    a is Source.Stalker && b is Source.Stalker ->
        urlKey(a.portal) == urlKey(b.portal) && normalizeMac(a.mac) == normalizeMac(b.mac)
    a is Source.M3u && b is Source.M3u ->
        a.url.isNotBlank() && b.url.isNotBlank() && urlKey(a.url) == urlKey(b.url)
    else -> false
}

/**
 * La source reçue prend la place de [existing] : même identifiant (favoris, filtres, historique gardés)
 * et même nom ; le reste (mot de passe, guide TV, User-Agent…) vient du téléphone.
 */
fun Source.replacing(existing: Source): Source = when (this) {
    is Source.M3u -> copy(id = existing.id, name = existing.name)
    is Source.Xtream -> copy(id = existing.id, name = existing.name)
    is Source.Stalker -> copy(id = existing.id, name = existing.name)
}

/** La même source sous un autre identifiant (tout le reste vient d'elle). */
fun Source.withId(id: String): Source = when (this) {
    is Source.M3u -> copy(id = id)
    is Source.Xtream -> copy(id = id)
    is Source.Stalker -> copy(id = id)
}

/**
 * Sauvegarde dont les comptes [ids] (ancien identifiant → identifiant sur cet appareil) changent d'identifiant :
 * favoris, historique, reprises, catégories masquées, personnalisation et rappels suivent.
 */
fun AccountBackup.renamingSources(ids: Map<String, String>): AccountBackup {
    if (ids.isEmpty()) return this
    fun id(old: String) = ids[old] ?: old
    // clés « sourceId|… »
    fun key(old: String): String {
        val bar = old.indexOf('|')
        return if (bar < 0) old else id(old.substring(0, bar)) + old.substring(bar)
    }
    return copy(
        sources = sources.map { it.withId(id(it.id)) },
        library = library?.let { lib ->
            lib.copy(
                favorites = lib.favorites.map { it.copy(sourceId = id(it.sourceId)) },
                recents = lib.recents.map { it.copy(sourceId = id(it.sourceId)) },
                positions = lib.positions.mapKeys { key(it.key) },
                hidden = lib.hidden.map(::key),
                durations = lib.durations.mapKeys { key(it.key) },
                watched = lib.watched.map(::key),
                lastPlayed = lib.lastPlayed.mapKeys { key(it.key) },
                custom = lib.custom.mapKeys { id(it.key) },
            )
        },
        reminders = reminders.map { it.copy(sourceId = id(it.sourceId)) },
    )
}

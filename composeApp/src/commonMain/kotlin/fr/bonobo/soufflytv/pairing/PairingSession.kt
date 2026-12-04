package fr.bonobo.soufflytv.pairing

import fr.bonobo.soufflytv.data.hostOf
import fr.bonobo.soufflytv.data.isValidMac
import fr.bonobo.soufflytv.data.newId
import fr.bonobo.soufflytv.data.normalizeMac
import fr.bonobo.soufflytv.data.parseXtreamUrl
import fr.bonobo.soufflytv.model.Source
import fr.bonobo.soufflytv.platform.PairingRequest
import fr.bonobo.soufflytv.platform.PairingResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** Ce que l'appairage a le droit de faire dans l'application. */
interface PairingTarget {
    /**
     * Enregistre une source ; [playlist] : contenu d'une playlist M3U envoyée en fichier (copiée dans le dossier privé).
     * Renvoie la source existante remplacée (même compte ou même playlist), null si c'est un ajout.
     */
    suspend fun addSource(source: Source, playlist: String?): Source?

    /** Restaure une sauvegarde SoufflyTV ; renvoie le message à afficher ou lève une exception lisible. */
    suspend fun restoreBackup(content: String, password: String): String
}

/** Une ligne du journal affiché sur la TV. */
data class PairingEvent(val text: String, val ok: Boolean)

/**
 * Une séance d'appairage : code à 6 chiffres, durée limitée, 5 essais de code au plus.
 *
 * Routes :
 *  - GET  /             la page web (sans secret : le code est demandé ou lu dans l'adresse après #)
 *  - POST /api/check    { pin }                         → vérifie le code
 *  - POST /api/source   { pin, type, … }               → ajoute une source M3U, Xtream ou Stalker
 *  - POST /api/backup   { pin, content, password }      → restaure une sauvegarde chiffrée
 */
class PairingSession(
    private val target: PairingTarget,
    /** Nom de l'appareil, affiché sur la page (« SoufflyTV · Android TV »). */
    private val deviceName: String,
    val pin: String,
    private val now: () -> Long,
    durationMs: Long = DURATION_MS,
) {
    private val mutex = Mutex()
    private var failures = 0

    var expiresAt: Long = now() + durationMs
        private set

    private val _events = MutableStateFlow<List<PairingEvent>>(emptyList())
    val events: StateFlow<List<PairingEvent>> = _events.asStateFlow()

    private val _locked = MutableStateFlow(false)
    /** Trop de codes faux : la séance est fermée. */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    val expired: Boolean get() = now() >= expiresAt

    private val json = Json { ignoreUnknownKeys = true }

    private fun log(text: String, ok: Boolean) = _events.update { it + PairingEvent(text, ok) }

    suspend fun handle(request: PairingRequest): PairingResponse {
        if (request.method == "GET") {
            return when (request.path) {
                "/", "/index.html" -> PairingResponse.html(pairingPage(deviceName))
                else -> PairingResponse.notFound()
            }
        }
        if (request.method != "POST") return error(405, "Méthode non prise en charge")
        if (request.path !in setOf("/api/check", "/api/source", "/api/backup")) return PairingResponse.notFound()

        val body = try {
            json.parseToJsonElement(request.body).jsonObject
        } catch (e: Exception) {
            return error(400, "Requête illisible")
        }

        // Vérification du code, sous verrou : les essais sont comptés un par un
        mutex.withLock {
            if (_locked.value) return error(423, "Appairage fermé (trop d'essais). Relance-le depuis la TV.")
            if (expired) return error(410, "Appairage expiré. Relance-le depuis la TV.")
            if (body.str("pin")?.filter { it.isDigit() } != pin) {
                failures++
                if (failures >= MAX_FAILURES) {
                    _locked.value = true
                    log("Code faux $failures fois : appairage fermé", ok = false)
                    return error(423, "Code faux $failures fois : appairage fermé. Relance-le depuis la TV.")
                }
                log("Code faux ($failures/$MAX_FAILURES)", ok = false)
                return error(403, "Code faux (essai $failures sur $MAX_FAILURES)")
            }
            // chaque envoi réussi laisse au moins 3 minutes pour le suivant
            expiresAt = maxOf(expiresAt, now() + EXTEND_MS)
        }

        return try {
            when (request.path) {
                "/api/check" -> {
                    log("Téléphone connecté", ok = true)
                    ok("Connecté à $deviceName")
                }
                "/api/source" -> addSource(body)
                else -> restore(body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val message = e.message?.takeIf { it.isNotBlank() } ?: "Erreur inattendue"
            log(message, ok = false)
            error(400, message)
        }
    }

    private suspend fun addSource(body: JsonObject): PairingResponse {
        val id = newId()
        val name = body.str("name")
        var playlist: String? = null
        val source: Source = when (body.str("type")) {
            "m3u" -> {
                val userAgent = body.str("userAgent")
                val epg = body.str("epgUrl")
                val content = body.raw("fileContent")
                if (content != null) {
                    if (!content.contains("#EXTINF", ignoreCase = true)) {
                        return error(400, "Ce fichier n'est pas une playlist M3U")
                    }
                    val fileName = body.str("fileName") ?: "playlist.m3u"
                    playlist = content
                    Source.M3u(id, name ?: fileName.substringBeforeLast('.'), "", userAgent, epg, null, fileName)
                } else {
                    val url = body.str("url") ?: return error(400, "Indique le lien de la playlist")
                    Source.M3u(id, name ?: hostOf(url), url, userAgent, epg)
                }
            }
            "xtream" -> {
                var server = body.str("server") ?: return error(400, "Indique le serveur")
                var username = body.str("username")
                var password = body.raw("password")?.takeIf { it.isNotEmpty() }
                // un lien get.php?username=…&password=… complet suffit
                parseXtreamUrl(server)?.let { (s, u, p) ->
                    server = s
                    username = username ?: u
                    password = password ?: p
                }
                if (username == null || password == null) return error(400, "Identifiant et mot de passe obligatoires")
                Source.Xtream(id, name ?: hostOf(server), server, username!!, password!!)
            }
            "stalker" -> {
                val portal = body.str("portal") ?: return error(400, "Indique l'adresse du portail")
                val mac = body.str("mac") ?: return error(400, "Indique l'adresse MAC")
                if (!isValidMac(mac)) return error(400, "Adresse MAC invalide (format 00:1A:79:XX:XX:XX)")
                Source.Stalker(
                    id, name ?: hostOf(portal), portal, normalizeMac(mac),
                    body.str("serial"), body.str("deviceId"), body.str("deviceId2"), body.str("signature"),
                )
            }
            else -> return error(400, "Type de source inconnu")
        }
        val replaced = target.addSource(source, playlist) != null
        val label = when (source) {
            is Source.M3u -> "Playlist « ${source.name} » " + if (replaced) "mise à jour" else "ajoutée"
            is Source.Xtream -> "Compte Xtream « ${source.name} » " + if (replaced) "mis à jour" else "ajouté"
            is Source.Stalker -> "Portail MAC « ${source.name} » " + if (replaced) "mis à jour" else "ajouté"
        }
        log(label, ok = true)
        return ok("$label sur $deviceName")
    }

    private suspend fun restore(body: JsonObject): PairingResponse {
        val content = body.raw("content") ?: return error(400, "Choisis le fichier de sauvegarde")
        val password = body.raw("password") ?: return error(400, "Indique le mot de passe de la sauvegarde")
        val message = target.restoreBackup(content, password)
        log("Sauvegarde : $message", ok = true)
        return ok("$message sur $deviceName")
    }

    /** Texte nettoyé (espaces retirés), null si absent ou vide. */
    private fun JsonObject.str(key: String): String? = raw(key)?.trim()?.ifEmpty { null }

    /** Texte tel quel (mot de passe, contenu de fichier). */
    private fun JsonObject.raw(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun ok(message: String) = PairingResponse.json(
        200,
        buildJsonObject {
            put("ok", true)
            put("message", message)
        }.toString(),
    )

    private fun error(status: Int, message: String) = PairingResponse.json(
        status,
        buildJsonObject {
            put("ok", false)
            put("error", message)
        }.toString(),
    )

    companion object {
        /** Durée d'ouverture : 10 minutes (prolongée à chaque envoi réussi). */
        const val DURATION_MS = 10 * 60_000L
        private const val EXTEND_MS = 3 * 60_000L
        const val MAX_FAILURES = 5

        /** Code à 6 chiffres tiré de [random] (octets aléatoires sûrs). */
        fun newPin(random: (Int) -> ByteArray): String {
            val bytes = random(8)
            var value = 0L
            bytes.forEach { value = (value shl 8) or (it.toLong() and 0xFF) }
            return ((value ushr 1) % 1_000_000).toString().padStart(6, '0')
        }
    }
}

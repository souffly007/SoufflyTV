package fr.bonobo.soufflytv.platform

/** Requête reçue par le serveur d'appairage (le corps est du texte UTF-8). */
class PairingRequest(val method: String, val path: String, val body: String)

/** Réponse du serveur d'appairage. */
class PairingResponse(val status: Int, val contentType: String, val body: String) {
    companion object {
        fun json(status: Int, body: String) = PairingResponse(status, "application/json; charset=utf-8", body)
        fun html(body: String) = PairingResponse(200, "text/html; charset=utf-8", body)
        fun notFound() = PairingResponse(404, "text/plain; charset=utf-8", "Introuvable")
    }
}

/** Petit serveur web local, ouvert seulement pendant l'appairage. */
interface PairingServer {
    val port: Int
    fun stop()
}

/**
 * Ouvre le serveur sur toutes les interfaces du réseau local (port 8765 si libre, sinon un autre).
 * [handle] est appelé sur un fil du serveur, une requête à la fois par connexion.
 * @throws Exception si aucun port ne peut être ouvert
 */
expect fun startPairingServer(handle: suspend (PairingRequest) -> PairingResponse): PairingServer

/** Adresses IPv4 de cet appareil sur le réseau local (Wi-Fi ou Ethernet d'abord). */
expect fun localIpAddresses(): List<String>

package fr.bonobo.soufflytv.platform

import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/*
 * Serveur d'appairage : même code sur Android et sur ordinateur (PairingServer.android.kt est identique).
 * HTTP/1.1 minimal : une requête par connexion, corps lu d'après Content-Length.
 */

private const val FIRST_PORT = 8765
private const val PORT_TRIES = 10
private const val MAX_HEADERS = 16 * 1024
/** Playlist M3U envoyée depuis le téléphone : 40 Mo au plus. */
private const val MAX_BODY = 40 * 1024 * 1024
private const val READ_TIMEOUT_MS = 20_000
/** Au-delà, la connexion est simplement coupée. */
private const val MAX_DRAIN = 200L * 1024 * 1024

actual fun startPairingServer(handle: suspend (PairingRequest) -> PairingResponse): PairingServer {
    val socket = openSocket()
    return JvmPairingServer(socket, handle).also { it.start() }
}

private fun openSocket(): ServerSocket {
    for (port in FIRST_PORT until FIRST_PORT + PORT_TRIES) {
        try {
            return ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(port), 16)
            }
        } catch (_: IOException) {
            // port déjà pris : on essaie le suivant
        }
    }
    return ServerSocket().apply { bind(InetSocketAddress(0), 16) }
}

private class JvmPairingServer(
    private val socket: ServerSocket,
    private val handle: suspend (PairingRequest) -> PairingResponse,
) : PairingServer {

    override val port: Int get() = socket.localPort

    // 4 téléphones à la fois suffisent largement
    private val workers: ExecutorService = Executors.newFixedThreadPool(4) { task ->
        Thread(task, "soufflytv-appairage").apply { isDaemon = true }
    }

    fun start() {
        Thread({ acceptLoop() }, "soufflytv-appairage-accueil").apply { isDaemon = true }.start()
    }

    override fun stop() {
        try {
            socket.close()
        } catch (_: IOException) {
        }
        workers.shutdownNow()
    }

    private fun acceptLoop() {
        while (!socket.isClosed) {
            val connection = try {
                socket.accept()
            } catch (_: IOException) {
                break
            }
            try {
                workers.execute { serve(connection) }
            } catch (_: RejectedExecutionException) {
                connection.close()
            }
        }
    }

    private fun serve(connection: Socket) {
        // Une erreur dans un fil du serveur ne doit jamais fermer l'application (sur Android, elle la tue)
        try {
            serveOrThrow(connection)
        } catch (_: Throwable) {
            try {
                connection.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun serveOrThrow(connection: Socket) {
        connection.use { client ->
            try {
                client.soTimeout = READ_TIMEOUT_MS
                val input = BufferedInputStream(client.getInputStream())
                val response = try {
                    val request = readRequest(input)
                    if (request == null) {
                        PairingResponse(400, "text/plain; charset=utf-8", "Requête invalide")
                    } else {
                        runBlocking { handle(request) }
                    }
                } catch (e: TooLargeException) {
                    PairingResponse.json(413, "{\"error\":\"Fichier trop gros (40 Mo au plus)\"}")
                }
                writeResponse(client, response)
            } catch (_: Exception) {
                // client parti, délai dépassé… : rien à faire
            }
        }
    }
}

private class TooLargeException : IOException()

private fun readRequest(input: InputStream): PairingRequest? {
    val head = ByteArrayOutputStream()
    // lit jusqu'à la ligne vide qui sépare les en-têtes du corps
    var matched = 0
    while (matched < 4) {
        val b = input.read()
        if (b < 0) return null
        head.write(b)
        if (head.size() > MAX_HEADERS) return null
        matched = when {
            (matched == 0 || matched == 2) && b == '\r'.code -> matched + 1
            (matched == 1 || matched == 3) && b == '\n'.code -> matched + 1
            b == '\r'.code -> 1
            else -> 0
        }
    }
    // pas de ByteArrayOutputStream.toString(Charset) : il n'existe qu'à partir d'Android 13
    val lines = String(head.toByteArray(), Charsets.ISO_8859_1).split("\r\n")
    val parts = lines.firstOrNull()?.split(' ') ?: return null
    if (parts.size < 3) return null
    val method = parts[0].uppercase()
    val path = parts[1].substringBefore('?').substringBefore('#')

    var length = 0L
    for (line in lines.drop(1)) {
        val colon = line.indexOf(':')
        if (colon <= 0) continue
        if (line.substring(0, colon).trim().equals("Content-Length", ignoreCase = true)) {
            length = line.substring(colon + 1).trim().toLongOrNull() ?: return null
        }
    }
    if (length < 0) return null
    if (length > MAX_BODY) {
        // on lit (et jette) le corps : le téléphone reçoit alors le message au lieu d'une connexion coupée
        var left = minOf(length, MAX_DRAIN)
        while (left > 0) {
            val skipped = input.skip(left)
            if (skipped > 0) {
                left -= skipped
            } else {
                if (input.read() < 0) break
                left--
            }
        }
        throw TooLargeException()
    }

    val body = ByteArray(length.toInt())
    var read = 0
    while (read < body.size) {
        val n = input.read(body, read, body.size - read)
        if (n < 0) return null
        read += n
    }
    return PairingRequest(method, path, body.toString(Charsets.UTF_8))
}

private fun writeResponse(client: Socket, response: PairingResponse) {
    val body = response.body.toByteArray(Charsets.UTF_8)
    val reason = when (response.status) {
        200 -> "OK"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        405 -> "Method Not Allowed"
        410 -> "Gone"
        413 -> "Payload Too Large"
        423 -> "Locked"
        else -> "Error"
    }
    val head = buildString {
        append("HTTP/1.1 ${response.status} $reason\r\n")
        append("Content-Type: ${response.contentType}\r\n")
        append("Content-Length: ${body.size}\r\n")
        append("Cache-Control: no-store\r\n")
        append("X-Content-Type-Options: nosniff\r\n")
        append("Referrer-Policy: no-referrer\r\n")
        // la page n'a le droit de parler qu'à ce serveur, rien n'est chargé d'ailleurs
        append(
            "Content-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; " +
                "style-src 'unsafe-inline'; connect-src 'self'; img-src data:; form-action 'none'\r\n",
        )
        append("Connection: close\r\n\r\n")
    }
    val output = client.getOutputStream()
    output.write(head.toByteArray(Charsets.ISO_8859_1))
    output.write(body)
    output.flush()
}

actual fun localIpAddresses(): List<String> {
    val interfaces = try {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
    } catch (_: Exception) {
        emptyList()
    }
    // Interfaces de conteneurs, de machines virtuelles et de VPN : inutiles pour un téléphone de la maison
    val ignored = listOf("docker", "veth", "br-", "virbr", "vmnet", "vbox", "tun", "tap", "wg", "zt", "tailscale", "lo")
    val found = interfaces
        .filter { nif ->
            runCatching { nif.isUp && !nif.isLoopback && !nif.isVirtual }.getOrDefault(false) &&
                ignored.none { nif.name.lowercase().startsWith(it) }
        }
        .flatMap { nif ->
            nif.inetAddresses.toList()
                .filterIsInstance<Inet4Address>()
                .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }
                .map { nif.name.lowercase() to it }
        }
    return found
        .sortedWith(
            compareBy<Pair<String, InetAddress>> { if (it.second.isSiteLocalAddress) 0 else 1 }
                .thenBy { (name, _) ->
                    when {
                        name.startsWith("wlan") || name.startsWith("wl") -> 0
                        name.startsWith("eth") || name.startsWith("en") -> 1
                        else -> 2
                    }
                },
        )
        .mapNotNull { it.second.hostAddress }
        .distinct()
}

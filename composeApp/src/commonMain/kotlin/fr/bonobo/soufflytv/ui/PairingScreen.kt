package fr.bonobo.soufflytv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.bonobo.soufflytv.AppState
import fr.bonobo.soufflytv.pairing.PairingEvent
import fr.bonobo.soufflytv.pairing.PairingSession
import fr.bonobo.soufflytv.pairing.QrCode
import fr.bonobo.soufflytv.platform.isAndroid
import fr.bonobo.soufflytv.platform.isTvBuild
import fr.bonobo.soufflytv.platform.localIpAddresses
import fr.bonobo.soufflytv.platform.nowMillis
import fr.bonobo.soufflytv.platform.secureRandomBytes
import fr.bonobo.soufflytv.platform.startPairingServer
import fr.bonobo.soufflytv.ui.theme.Cm
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.floor

/** Nom de l'appareil tel qu'il apparaît sur la page du téléphone (« Envoyer à la TV »). */
private fun pairingDeviceName(): String = when {
    isTvBuild -> "la TV"
    isAndroid -> "l'appareil"
    else -> "l'ordinateur"
}

private sealed interface Phase {
    data object Starting : Phase
    data class Open(val url: String, val otherUrls: List<String>) : Phase
    data class Closed(val message: String) : Phase
}

/**
 * Ajouter une source depuis un téléphone : un petit serveur web s'ouvre sur le réseau local,
 * le téléphone scanne le QR code (ou tape l'adresse et le code) et remplit les champs.
 * Le serveur se ferme en quittant cet écran, au bout de 10 minutes ou après 5 codes faux.
 */
@Composable
fun PairingScreen(state: AppState) {
    var attempt by remember { mutableStateOf(0) }
    var phase by remember { mutableStateOf<Phase>(Phase.Starting) }
    var session by remember { mutableStateOf<PairingSession?>(null) }
    var now by remember { mutableLongStateOf(nowMillis()) }

    LaunchedEffect(attempt) {
        phase = Phase.Starting
        session = null
        val addresses = withContext(Dispatchers.Default) { localIpAddresses() }
        if (addresses.isEmpty()) {
            phase = Phase.Closed("Pas de réseau local : connecte cet appareil au Wi-Fi ou en Ethernet, puis relance.")
            return@LaunchedEffect
        }
        val current = PairingSession(
            target = state.pairingTarget,
            deviceName = pairingDeviceName(),
            pin = PairingSession.newPin(::secureRandomBytes),
            now = ::nowMillis,
        )
        val server = try {
            withContext(Dispatchers.Default) { startPairingServer(current::handle) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            phase = Phase.Closed("Impossible d'ouvrir l'appairage : ${e.message ?: "port réseau indisponible"}")
            return@LaunchedEffect
        }
        try {
            val urls = addresses.map { "http://$it:${server.port}/" }
            session = current
            phase = Phase.Open(urls.first(), urls.drop(1))
            while (true) {
                now = nowMillis()
                if (current.locked.value) {
                    phase = Phase.Closed("Trop de codes faux : l'appairage a été fermé par sécurité.")
                    break
                }
                if (current.expired) {
                    phase = Phase.Closed("L'appairage est terminé (délai écoulé).")
                    break
                }
                delay(1_000)
            }
        } finally {
            // en quittant l'écran (ou à la fin du délai), plus rien n'écoute sur le réseau
            server.stop()
        }
    }

    val events = session?.events?.collectAsState()?.value.orEmpty()

    Column(Modifier.fillMaxSize()) {
        TopBar(title = "Ajouter depuis un téléphone", onBack = { state.back() })

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when (val p = phase) {
                Phase.Starting -> Row(
                    Modifier.padding(top = 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Cm.Cyan, strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Ouverture de l'appairage…", color = Cm.TextMuted)
                }

                is Phase.Open -> session?.let { s ->
                    OpenPairing(
                        url = p.url,
                        otherUrls = p.otherUrls,
                        pin = s.pin,
                        remainingMs = s.expiresAt - now,
                        events = events,
                        onDone = { state.home() },
                    )
                }

                is Phase.Closed -> Column(
                    Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(top = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(p.message, color = Cm.Text, fontSize = 17.sp)
                    if (events.isNotEmpty()) EventList(events)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { attempt++ }) { Text("Relancer") }
                        OutlinedButton(onClick = { state.home() }) { Text("Terminé") }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenPairing(
    url: String,
    otherUrls: List<String>,
    pin: String,
    remainingMs: Long,
    events: List<PairingEvent>,
    onDone: () -> Unit,
) {
    BoxWithConstraints(Modifier.widthIn(max = 980.dp).fillMaxWidth()) {
        val wide = maxWidth >= 720.dp
        // le code est dans l'adresse du QR code, après # : il n'est jamais envoyé sur le réseau tel quel
        val qr = @Composable { QrImage("$url#$pin", Modifier.size(if (wide) 280.dp else 240.dp)) }
        val info = @Composable { modifier: Modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SectionLabel("1 · SCANNE LE QR CODE")
                Text(
                    "Avec l'appareil photo du téléphone, connecté au même réseau (Wi-Fi de la box) que cet appareil.",
                    color = Cm.Text,
                    fontSize = 15.sp,
                )
                Spacer(Modifier.height(10.dp))
                SectionLabel("OU OUVRE CETTE ADRESSE")
                Text(url, color = Cm.Cyan, fontSize = 20.sp, fontFamily = FontFamily.Monospace)
                otherUrls.forEach {
                    Text(it, color = Cm.TextMuted, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                }
                Spacer(Modifier.height(10.dp))
                SectionLabel("CODE")
                Text(
                    pin.chunked(3).joinToString(" "),
                    color = Cm.Text,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 4.sp,
                )
                Text(
                    "Se ferme dans ${formatRemaining(remainingMs)}",
                    color = Cm.TextMuted,
                    fontSize = 13.sp,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically) {
                    qr()
                    info(Modifier.weight(1f))
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    qr()
                    info(Modifier.fillMaxWidth())
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("REÇU")
                if (events.isEmpty()) {
                    Text("En attente du téléphone…", color = Cm.TextMuted, fontSize = 14.sp)
                } else {
                    EventList(events)
                }
            }

            Button(onClick = onDone) { Text("Terminé") }

            Text(
                "Les informations passent directement du téléphone à cet appareil, sur ton réseau local, " +
                    "sans serveur extérieur. Elles ne sont pas chiffrées pendant le trajet : " +
                    "n'ouvre l'appairage que chez toi.",
                color = Cm.TextMuted,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun EventList(events: List<PairingEvent>) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().border(1.dp, Cm.Outline, shape).background(Cm.Surface, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        events.takeLast(8).forEach { event ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (event.ok) "✓" else "✕",
                    color = if (event.ok) Cm.Success else Cm.Error,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.width(22.dp),
                )
                Text(event.text, color = Cm.Text, fontSize = 14.sp)
            }
        }
    }
}

/** QR code noir sur blanc, avec la marge blanche de 4 modules exigée par la norme. */
@Composable
private fun QrImage(text: String, modifier: Modifier) {
    val qr = remember(text) { runCatching { QrCode.encode(text) }.getOrNull() }
    val shape = RoundedCornerShape(12.dp)
    Canvas(modifier.clip(shape).background(Color.White)) {
        val code = qr ?: return@Canvas
        val modules = code.size + 8
        // modules en pixels entiers : pas de fines lignes blanches entre deux modules noirs
        val cell = floor(size.minDimension / modules).coerceAtLeast(1f)
        val origin = Offset((size.width - cell * code.size) / 2f, (size.height - cell * code.size) / 2f)
        for (y in 0 until code.size) {
            for (x in 0 until code.size) {
                if (code[x, y]) {
                    drawRect(Color.Black, topLeft = Offset(origin.x + x * cell, origin.y + y * cell), size = Size(cell, cell))
                }
            }
        }
    }
}

private fun formatRemaining(ms: Long): String {
    val seconds = (ms.coerceAtLeast(0) + 999) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

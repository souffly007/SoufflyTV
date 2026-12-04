package fr.bonobo.soufflytv.player

import fr.bonobo.soufflytv.data.VPN_HINT
import androidx.media3.datasource.HttpDataSource
import android.media.AudioManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import fr.bonobo.soufflytv.data.estimateFrameRate
import java.util.concurrent.atomic.AtomicBoolean
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import fr.bonobo.soufflytv.data.DnsMode
import fr.bonobo.soufflytv.platform.SecureDns
import java.util.concurrent.TimeUnit
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import fr.bonobo.soufflytv.data.DEFAULT_USER_AGENT
import fr.bonobo.soufflytv.model.StreamRequest
import fr.bonobo.soufflytv.platform.findActivity
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Deux moteurs sur Android, au choix par rubrique (Réglages → Lecture) :
 *  - Media3 (intégré) : le plus léger, décodage matériel, AFR ;
 *  - libVLC (VLC inclus dans l'appli) : lit presque tout (MKV atypiques, AVI, RTSP…).
 * En « Automatique », Media3 d'abord, et VLC tout seul si Media3 ne sait pas ouvrir le fichier ou le format.
 */
@Composable
actual fun VideoPlayer(
    request: StreamRequest,
    controller: PlayerController,
    options: PlayerOptions,
    modifier: Modifier,
    onStatus: (PlayerStatus) -> Unit,
) {
    var useVlc by remember(request, options.engine) {
        mutableStateOf(options.engine == PlayerEngine.VLC || needsVlc(request.url))
    }
    SideEffect { controller.engineLabel = if (useVlc) "VLC" else null }
    if (useVlc) {
        VlcVideoPlayer(request, controller, options, modifier, onStatus)
    } else {
        Media3VideoPlayer(
            request, controller, options, modifier, onStatus,
            // Automatique : fichier ou format que Media3 ne sait pas lire → on relance avec VLC
            onUnsupported = if (options.engine == PlayerEngine.AUTO) ({ useVlc = true }) else null,
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Media3VideoPlayer(
    request: StreamRequest,
    controller: PlayerController,
    options: PlayerOptions,
    modifier: Modifier,
    onStatus: (PlayerStatus) -> Unit,
    onUnsupported: (() -> Unit)?,
) {
    val context = LocalContext.current
    val currentOnUnsupported by rememberUpdatedState(onUnsupported)
    val currentOnStatus by rememberUpdatedState(onStatus)
    val player = remember(request) { buildPlayer(context, request, options) }

    DisposableEffect(player) {
        // Nouvelle chaîne : les pistes de la précédente ne valent plus
        controller.audioTracks = emptyList()
        controller.textTracks = emptyList()
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> currentOnStatus(PlayerStatus.Loading)
                    Player.STATE_READY -> currentOnStatus(PlayerStatus.Playing)
                    Player.STATE_ENDED -> currentOnStatus(PlayerStatus.Ended)
                    else -> Unit
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                controller.isPlaying = isPlaying
            }

            override fun onTracksChanged(tracks: Tracks) {
                controller.audioTracks = trackOptions(tracks, C.TRACK_TYPE_AUDIO)
                controller.textTracks = trackOptions(tracks, C.TRACK_TYPE_TEXT)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    // Direct trop en retard : on se recale sur le bord du live
                    player.seekToDefaultPosition()
                    player.prepare()
                    return
                }
                val fallback = currentOnUnsupported
                if (fallback != null && isFormatProblem(error)) {
                    fallback() // VLC prend le relais (les erreurs réseau ou HTTP, elles, restent affichées)
                    return
                }
                currentOnStatus(PlayerStatus.Error(describe(error, request.url)))
            }
        }
        player.addListener(listener)

        // AFR : fréquence annoncée par le flux, sinon mesurée sur les premières images, puis mode de la TV
        val activity = context.findActivity()
        val frameTimes = ArrayList<Long>()
        val decided = AtomicBoolean(!options.autoFrameRate || activity == null)
        val mainHandler = Handler(Looper.getMainLooper())
        fun decide(fps: Float) {
            if (decided.getAndSet(true)) return
            mainHandler.post { activity?.let { runCatching { FrameRateSwitcher.apply(it, fps) } } }
        }
        val frameListener = VideoFrameMetadataListener { presentationTimeUs, _, format, _ ->
            if (decided.get()) return@VideoFrameMetadataListener
            if (format.frameRate > 0f) {
                decide(format.frameRate)
                return@VideoFrameMetadataListener
            }
            frameTimes += presentationTimeUs
            if (frameTimes.size >= 48) {
                val fps = estimateFrameRate(frameTimes)
                when {
                    fps != null -> decide(fps)
                    frameTimes.size > 240 -> decided.set(true) // fréquence introuvable : on n'y touche pas
                }
            }
        }
        if (!decided.get()) player.setVideoFrameMetadataListener(frameListener)

        controller.attach(object : PlayerImpl {
            override fun togglePause() {
                if (player.isPlaying) player.pause() else player.play()
            }

            override fun seekTo(ms: Long) = player.seekTo(ms)

            override fun selectAudio(id: String) = selectTrack(player, C.TRACK_TYPE_AUDIO, id)

            override fun setSpeed(speed: Float) = player.setPlaybackSpeed(speed)

            // Son : volume « média » du système (le même que les touches du téléphone)
            override fun volume(): Int? = mediaVolumePercent(context)

            override fun stepVolume(direction: Int): Int? {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if (direction > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    0, // pas de bandeau du système : le lecteur affiche le niveau
                )
                return mediaVolumePercent(context)
            }

            override fun selectText(id: String?) {
                if (id == null) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                } else {
                    selectTrack(player, C.TRACK_TYPE_TEXT, id)
                }
            }
        })

        // Application en arrière-plan (hors image dans l'image) : pause, puis reprise au retour
        val lifecycle = (context.findActivity() as? LifecycleOwner)?.lifecycle
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = player.playWhenReady
                    player.pause()
                }
                Lifecycle.Event.ON_START -> if (resumeOnStart) {
                    resumeOnStart = false
                    player.play()
                }
                else -> Unit
            }
        }
        lifecycle?.addObserver(observer)

        onDispose {
            lifecycle?.removeObserver(observer)
            controller.detach()
            player.clearVideoFrameMetadataListener(frameListener)
            mainHandler.removeCallbacksAndMessages(null)
            player.removeListener(listener)
            player.release()
        }
    }

    // Position et durée pour la barre de lecture (films, épisodes)
    LaunchedEffect(player) {
        while (true) {
            controller.positionMs = player.currentPosition.coerceAtLeast(0)
            val duration = player.duration
            controller.durationMs = if (!options.live && duration != C.TIME_UNSET && duration > 0) duration else 0
            delay(500)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                useController = false
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                keepScreenOn = true
                // Le focus reste à Compose (télécommande)
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
        },
        update = { view ->
            view.player = player
            view.resizeMode = when (controller.aspect) {
                AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                AspectMode.WIDE -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            }
        },
        onRelease = { view -> view.player = null },
    )
}

@OptIn(UnstableApi::class)
private fun buildPlayer(context: Context, request: StreamRequest, options: PlayerOptions): ExoPlayer {
    val userAgent = request.headers["User-Agent"] ?: DEFAULT_USER_AGENT
    val http: DataSource.Factory = if (SecureDns.mode != DnsMode.SYSTEM) {
        // DNS sécurisé : la vidéo passe par OkHttp, avec le DNS chiffré choisi dans les réglages
        OkHttpDataSource.Factory(
            SecureDns.client.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .build()
        )
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(request.headers - "User-Agent")
    } else {
        DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(request.headers - "User-Agent")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
    }

    // minBuffer, maxBuffer, tampon avant lecture, tampon après coupure (ms)
    val (minMs, maxMs, startMs, rebufferMs) = when (options.buffer) {
        BufferMode.LOW -> listOf(5_000, 20_000, 1_000, 2_000)
        BufferMode.NORMAL -> listOf(15_000, 50_000, 2_500, 5_000)
        BufferMode.HIGH -> listOf(30_000, 120_000, 5_000, 10_000)
    }
    val loadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(minMs, maxMs, startMs, rebufferMs)
        .build()

    // Décodeurs : ceux de l'appareil d'abord (matériels, économes), puis FFmpeg en secours.
    // Beaucoup de tablettes n'ont pas de décodeur Dolby (AC3 / E-AC3) ni DTS : sans FFmpeg,
    // les films et séries s'y lisent sans le son, alors que le direct (souvent en AAC) en a.
    val renderers = DefaultRenderersFactory(context)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setEnableDecoderFallback(true)

    return ExoPlayer.Builder(context, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
        .setLoadControl(loadControl)
        .build()
        .apply {
            val item = MediaItem.Builder().setUri(request.url)
            // Les liens HLS sans extension .m3u8 dans le chemin (…?extension=m3u8) doivent être signalés
            if (request.url.contains("m3u8", ignoreCase = true)) item.setMimeType(MimeTypes.APPLICATION_M3U8)
            setMediaItem(item.build())
            // Sous-titres désactivés par défaut, comme sur un téléviseur
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage(Locale.getDefault().language)
                .setPreferredTextLanguage(null)
                .build()
            playWhenReady = true
            prepare()
        }
}

@OptIn(UnstableApi::class)
private fun trackOptions(tracks: Tracks, type: Int): List<TrackOption> {
    val result = ArrayList<TrackOption>()
    tracks.groups.forEachIndexed { groupIndex, group ->
        if (group.type != type) return@forEachIndexed
        for (trackIndex in 0 until group.length) {
            if (!group.isTrackSupported(trackIndex)) continue
            val format = group.getTrackFormat(trackIndex)
            val described = type == C.TRACK_TYPE_AUDIO && (
                (format.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO) != 0 || isAudioDescription(format.label, format.language)
            )
            val label = trackLabel(format, result.size + 1, described)
            result += TrackOption(
                id = "$groupIndex:$trackIndex",
                label = label,
                selected = group.isTrackSelected(trackIndex),
                language = format.language?.takeIf { it.isNotBlank() && it != "und" },
                audioDescription = described,
            )
        }
    }
    return result
}

@OptIn(UnstableApi::class)
private fun trackLabel(format: Format, number: Int, audioDescription: Boolean = false): String {
    val language = format.language
        ?.takeIf { it.isNotBlank() && it != "und" && it != "qad" }
        ?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.FRENCH) }
        ?.replaceFirstChar { it.uppercase() }
    val channels = when (format.channelCount) {
        1 -> "mono"
        2 -> "stéréo"
        6 -> "5.1"
        8 -> "7.1"
        else -> null
    }
    return listOfNotNull(if (audioDescription) "Audiodescription" else null, format.label, language, channels)
        .distinct()
        .joinToString(" · ")
        .ifEmpty { "Piste $number" }
}

@OptIn(UnstableApi::class)
private fun selectTrack(player: ExoPlayer, type: Int, id: String) {
    val (groupIndex, trackIndex) = id.split(':').map { it.toInt() }
    val group = player.currentTracks.groups.getOrNull(groupIndex) ?: return
    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
        .setTrackTypeDisabled(type, false)
        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
        .build()
}

/** Erreur due au fichier ou au format (VLC a ses chances), pas au réseau ni au fournisseur. */
private fun isFormatProblem(error: PlaybackException): Boolean = when (error.errorCode) {
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
    PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
    PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
    PlaybackException.ERROR_CODE_UNSPECIFIED,
    -> true
    else -> false
}

/*
 * Messages d'erreur : en clair, avec ce qui a coincé (type de fichier, format) et le code entre
 * parenthèses, pour que les utilisateurs puissent le donner sur le forum.
 */

/** Analyseurs de fichiers du lecteur → type de fichier montré à l'utilisateur. */
private val EXTRACTORS = mapOf(
    "MatroskaExtractor" to "MKV",
    "Mp4Extractor" to "MP4",
    "FragmentedMp4Extractor" to "MP4",
    "AviExtractor" to "AVI",
    "TsExtractor" to "TS",
    "FlvExtractor" to "FLV",
    "Mp3Extractor" to "MP3",
    "HlsMediaChunk" to "HLS",
)

/** Où l'erreur s'est produite, d'après la pile d'appels : « MKV », « décodeur audio »… */
private fun failingPart(error: Throwable): String? {
    var t: Throwable? = error
    var depth = 0
    while (t != null && depth < 8) {
        for (frame in t.stackTrace.take(15)) {
            val cls = frame.className.substringAfterLast('.').substringBefore('$')
            EXTRACTORS[cls]?.let { return "fichier $it" }
            when {
                cls.startsWith("Ffmpeg") -> return "décodeur audio"
                cls.startsWith("MediaCodec") -> return "décodeur de l'appareil"
                cls.contains("AudioSink") || cls == "AudioTrack" -> return "sortie audio"
            }
        }
        t = t.cause
        depth++
    }
    return null
}

/** Extension du lien (« MKV », « MP4 »…), ou null. */
private fun extensionOf(url: String): String? =
    url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "")
        .takeIf { it.length in 2..4 && it.all(Char::isLetterOrDigit) }?.uppercase()

/** Format refusé par le décodeur (« HEVC 10 bits », « DTS »…), ou null. */
@OptIn(UnstableApi::class)
private fun formatName(error: PlaybackException): String? {
    val format = (error as? ExoPlaybackException)?.rendererFormat ?: return null
    val mime = format.sampleMimeType ?: return null
    val name = when (mime) {
        MimeTypes.VIDEO_H265 -> if (format.codecs?.startsWith("hvc1.2") == true || format.codecs?.startsWith("hev1.2") == true) "HEVC 10 bits" else "HEVC"
        MimeTypes.VIDEO_H264 -> "H.264"
        MimeTypes.VIDEO_AV1 -> "AV1"
        MimeTypes.VIDEO_VP9 -> "VP9"
        MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
        MimeTypes.VIDEO_MP4V -> "MPEG-4 (XviD/DivX)"
        MimeTypes.VIDEO_VC1 -> "VC-1"
        MimeTypes.AUDIO_AC3 -> "AC3"
        MimeTypes.AUDIO_E_AC3 -> "E-AC3"
        MimeTypes.AUDIO_DTS -> "DTS"
        MimeTypes.AUDIO_TRUEHD -> "TrueHD"
        MimeTypes.AUDIO_AAC -> "AAC"
        else -> mime.substringAfter('/').uppercase()
    }
    val size = if (format.height > 0) " ${format.height}p" else ""
    return if (mime.startsWith("video/")) name + size else name
}

@OptIn(UnstableApi::class)
private fun describe(error: PlaybackException, url: String): String {
    val code = error.errorCodeName.removePrefix("ERROR_CODE_")
    val part = failingPart(error)
    // Extension du lien seulement pour les films et séries (les directs en .ts / .m3u8 ne sont pas des fichiers)
    val file = part?.takeIf { it.startsWith("fichier") }
        ?: extensionOf(url)?.takeIf { it !in setOf("TS", "M3U8", "M3U", "PHP") }?.let { "fichier $it" }
    return when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
            val http = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            when (http) {
                403 -> "Le fournisseur refuse le flux (HTTP 403). $VPN_HINT"
                404 -> "Introuvable chez le fournisseur (HTTP 404) : vidéo retirée, ou émission absente de ses archives de replay"
                else -> "Le serveur refuse le flux (erreur HTTP${http?.let { " $it" } ?: ""})"
            }
        }
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Flux injoignable (réseau)"
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "Vidéo introuvable chez le fournisseur ($code)"
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
            "Type de fichier non pris en charge par le lecteur intégré${file?.let { " ($it)" } ?: ""}"
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
            "Fichier mal préparé par le fournisseur${file?.let { " ($it)" } ?: ""} : le lecteur intégré ne sait pas l'ouvrir ($code)"
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> {
            val fmt = formatName(error)
            "Format non pris en charge par cet appareil${fmt?.let { " : $it" } ?: ""} ($code)"
        }
        PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> "Son impossible à lire sur cet appareil ($code)"
        else -> when {
            // FAILED_RUNTIME_CHECK, UNSPECIFIED… : le plus souvent un fichier que l'analyseur ne digère pas
            file != null && part?.startsWith("fichier") == true ->
                "Le lecteur intégré ne sait pas ouvrir ce $file ($code)"
            part != null -> "Erreur du $part ($code)"
            file != null -> "Le lecteur intégré ne sait pas lire ce $file ($code)"
            else -> "Lecture impossible ($code)"
        }
    }
}

actual fun restoreDisplayMode() = FrameRateSwitcher.restore()

/** Volume « média » du système, en %. */
internal fun mediaVolumePercent(context: Context): Int? {
    val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
    if (max <= 0) return null
    return audio.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max
}

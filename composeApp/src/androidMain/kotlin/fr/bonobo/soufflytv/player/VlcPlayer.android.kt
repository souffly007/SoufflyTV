package fr.bonobo.soufflytv.player

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import fr.bonobo.soufflytv.model.StreamRequest
import fr.bonobo.soufflytv.platform.findActivity
import kotlinx.coroutines.delay
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout

/*
 * Lecteur libVLC sur Android (VLC inclus dans l'appli, licence LGPL 2.1+) :
 *  - quand l'utilisateur choisit « VLC » pour une rubrique (Réglages → Lecture) ;
 *  - en « Automatique », quand Media3 ne sait pas ouvrir le fichier ou le format (MKV atypique, AVI…) ;
 *  - toujours pour les flux RTSP / RTP / UDP, que Media3 ne lit pas.
 */

private val VLC_SCHEMES = setOf("rtsp", "rtspt", "rtp", "udp", "mms", "mmsh")

/** true si le flux doit passer par libVLC plutôt que par Media3. */
internal fun needsVlc(url: String): Boolean =
    url.substringBefore("://", "").lowercase() in VLC_SCHEMES

/** Une seule instance libVLC pour toute l'application (chargement des bibliothèques natives). */
private object VlcEngine {
    @Volatile
    private var instance: LibVLC? = null

    fun get(context: Context): LibVLC = instance ?: synchronized(this) {
        instance ?: LibVLC(
            context.applicationContext,
            // reconnexion HTTP : coupures brèves des serveurs IPTV
            arrayListOf("--no-stats", "--http-reconnect"),
        ).also { instance = it }
    }
}

@Composable
internal fun VlcVideoPlayer(
    request: StreamRequest,
    controller: PlayerController,
    options: PlayerOptions,
    modifier: Modifier,
    onStatus: (PlayerStatus) -> Unit,
) {
    val context = LocalContext.current
    val currentOnStatus by rememberUpdatedState(onStatus)
    val libVlc = remember { VlcEngine.get(context) }
    val layout = remember {
        VLCVideoLayout(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            keepScreenOn = true
            // Le focus reste à Compose (télécommande)
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
    }
    val player = remember(request) { MediaPlayer(libVlc) }

    DisposableEffect(player) {
        controller.audioTracks = emptyList()
        controller.textTracks = emptyList()
        currentOnStatus(PlayerStatus.Loading)
        var playing = false
        var failed = false

        fun refreshTracks() {
            val audioId = player.audioTrack
            controller.audioTracks = player.audioTracks.orEmpty()
                .filter { it.id >= 0 }
                .mapIndexed { i, track ->
                    TrackOption(
                        id = track.id.toString(),
                        label = track.name?.takeIf { it.isNotBlank() } ?: "Piste ${i + 1}",
                        selected = track.id == audioId,
                        audioDescription = isAudioDescription(track.name, null),
                    )
                }
            val textId = player.spuTrack
            controller.textTracks = player.spuTracks.orEmpty()
                .filter { it.id >= 0 }
                .mapIndexed { i, track ->
                    TrackOption(
                        id = track.id.toString(),
                        label = track.name?.takeIf { it.isNotBlank() } ?: "Sous-titres ${i + 1}",
                        selected = track.id == textId,
                    )
                }
        }

        fun fail() {
            if (failed) return
            failed = true
            currentOnStatus(PlayerStatus.Error(vlcErrorMessage(request.url)))
        }

        player.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Opening -> if (!playing) currentOnStatus(PlayerStatus.Loading)
                MediaPlayer.Event.Buffering ->
                    if (event.buffering >= 100f && playing) currentOnStatus(PlayerStatus.Playing)
                MediaPlayer.Event.Playing -> {
                    playing = true
                    controller.isPlaying = true
                    currentOnStatus(PlayerStatus.Playing)
                    refreshTracks()
                }
                MediaPlayer.Event.Paused -> controller.isPlaying = false
                MediaPlayer.Event.Stopped -> controller.isPlaying = false
                MediaPlayer.Event.EndReached -> {
                    controller.isPlaying = false
                    currentOnStatus(PlayerStatus.Ended)
                }
                MediaPlayer.Event.EncounteredError -> {
                    controller.isPlaying = false
                    fail()
                }
                MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> refreshTracks()
                else -> Unit
            }
        }

        // L'image s'affiche dans la vue libVLC, dès qu'elle est dans la fenêtre
        var viewsAttached = false
        fun attachViews() {
            if (viewsAttached) return
            viewsAttached = true
            player.attachViews(layout, null, true, false)
        }
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = attachViews()

            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        if (layout.isAttachedToWindow) {
            attachViews()
        } else {
            layout.addOnAttachStateChangeListener(attachListener)
        }

        val media = Media(libVlc, Uri.parse(request.url)).apply {
            setHWDecoderEnabled(true, false)
            val caching = when (options.buffer) {
                BufferMode.LOW -> 600
                BufferMode.NORMAL -> 1500
                BufferMode.HIGH -> 4000
            }
            addOption(":network-caching=$caching")
            request.headers["User-Agent"]?.let { addOption(":http-user-agent=$it") }
        }
        player.setMedia(media)
        media.release()
        player.play()

        // Aucun signal du flux : libVLC ne prévient pas toujours (RTSP hors du réseau de la box)
        val watchdog = Handler(Looper.getMainLooper())
        watchdog.postDelayed({ if (!playing) fail() }, if (options.live) 20_000L else 30_000L)

        controller.attach(object : PlayerImpl {
            override fun togglePause() {
                if (player.isPlaying) player.pause() else player.play()
            }

            override fun seekTo(ms: Long) {
                if (!options.live) player.setTime(ms)
            }

            override fun selectAudio(id: String) {
                id.toIntOrNull()?.let { player.setAudioTrack(it) }
                refreshTracks()
            }

            override fun selectText(id: String?) {
                player.setSpuTrack(id?.toIntOrNull() ?: -1)
                refreshTracks()
            }

            override fun setSpeed(speed: Float) {
                player.setRate(speed)
            }

            // Son : volume « média » du système, comme avec le lecteur intégré
            override fun volume(): Int? = mediaVolumePercent(context)

            override fun stepVolume(direction: Int): Int? {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return null
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if (direction > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    0,
                )
                return mediaVolumePercent(context)
            }
        })

        // Application en arrière-plan : pause, puis reprise au retour
        val lifecycle = (context.findActivity() as? LifecycleOwner)?.lifecycle
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = player.isPlaying
                    if (resumeOnStart) player.pause()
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
            watchdog.removeCallbacksAndMessages(null)
            layout.removeOnAttachStateChangeListener(attachListener)
            controller.detach()
            player.setEventListener(null)
            player.stop()
            if (viewsAttached) player.detachViews()
            player.release()
        }
    }

    // Format d'image (Original / Remplir / Zoom)
    LaunchedEffect(player, controller.aspect) {
        player.setVideoScale(
            when (controller.aspect) {
                AspectMode.FIT -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
                AspectMode.WIDE -> MediaPlayer.ScaleType.SURFACE_FILL
                AspectMode.ZOOM -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
            },
        )
    }

    // Position et durée pour la barre de lecture
    LaunchedEffect(player) {
        while (true) {
            controller.positionMs = player.time.coerceAtLeast(0)
            val length = player.length
            controller.durationMs = if (!options.live && length > 0) length else 0
            delay(500)
        }
    }

    AndroidView(modifier = modifier, factory = { layout })
}

private fun vlcErrorMessage(url: String): String =
    if (needsVlc(url)) "Flux injoignable (réseau)"
    else "VLC n'a pas pu lire cette vidéo (flux injoignable ou fichier illisible)"

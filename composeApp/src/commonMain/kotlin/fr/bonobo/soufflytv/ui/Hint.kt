package fr.bonobo.soufflytv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import fr.bonobo.soufflytv.ui.theme.Cm
import kotlin.math.roundToInt

/*
 * Info-bulles des boutons à icône : le nom du bouton s'affiche au survol de la souris (PC)
 * et quand le bouton a le focus (télécommande, clavier). Rien ne change au doigt.
 *
 * Jamais de fenêtre à part (Popup) : sur PC, ces petites fenêtres prenaient le clavier
 * à l'appli (flèches et Échap sans effet) et pouvaient faire quitter le plein écran.
 *  - Android : bulle dessinée sous (ou sur) le bouton, par-dessus la vidéo.
 *  - PC : la vidéo libVLC passe par-dessus tout dessin ; le nom s'affiche donc dans la barre
 *    du lecteur elle-même, via [LocalHintSink].
 */

/** Où afficher le nom du bouton survolé, quand une bulle ne peut pas se dessiner (PC). */
class HintSink {
    var text by mutableStateOf<String?>(null)
}

val LocalHintSink = staticCompositionLocalOf<HintSink?> { null }

/** Bouton à icône avec son info-bulle, affichée dessous ([above] = dessus, pour les boutons du bas). */
@Composable
internal fun HintIconButton(
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    above: Boolean = false,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val show = hovered || focused
    val sink = LocalHintSink.current
    if (sink != null) {
        DisposableEffect(sink, show, hint) {
            if (show) sink.text = hint
            onDispose { if (sink.text == hint) sink.text = null }
        }
    }
    // Position du bouton dans l'écran, pour garder la bulle dans l'écran
    var left by remember { mutableFloatStateOf(0f) }
    var rootWidth by remember { mutableIntStateOf(0) }
    var buttonSize by remember { mutableStateOf(IntSize.Zero) }
    Box(Modifier.zIndex(if (show) 1f else 0f)) {
        IconButton(
            onClick = onClick,
            modifier = modifier
                .hoverable(interaction)
                .onGloballyPositioned { coords ->
                    left = coords.boundsInRoot().left
                    rootWidth = coords.findRootCoordinates().size.width
                    buttonSize = coords.size
                },
            enabled = enabled,
            interactionSource = interaction,
            content = content,
        )
        if (show && sink == null) HintBubble(hint, above, left, rootWidth, buttonSize)
    }
}

/** Bulle placée sous (ou sur) le bouton, centrée, sans sortir de l'écran ; elle ne change pas la taille du bouton. */
@Composable
private fun HintBubble(text: String, above: Boolean, buttonLeft: Float, rootWidth: Int, button: IntSize) {
    Text(
        text,
        color = Cm.Text,
        fontSize = 13.sp,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .layout { measurable, _ ->
                val bubble = measurable.measure(Constraints())
                val gap = 6.dp.roundToPx()
                var x = (button.width - bubble.width) / 2
                if (rootWidth > 0) {
                    val absolute = buttonLeft.roundToInt() + x
                    val maxX = (rootWidth - bubble.width).coerceAtLeast(0)
                    x += absolute.coerceIn(0, maxX) - absolute
                }
                val y = if (above) -bubble.height - gap else button.height + gap
                layout(0, 0) { bubble.place(x, y) }
            }
            .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            .border(1.dp, Cm.Cyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

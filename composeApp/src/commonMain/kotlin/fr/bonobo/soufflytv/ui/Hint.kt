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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import fr.bonobo.soufflytv.ui.theme.Cm

/*
 * Info-bulles des boutons à icône : le nom du bouton s'affiche au survol de la souris (PC)
 * et quand le bouton a le focus (télécommande, clavier). Rien ne change au doigt.
 */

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
    Box {
        IconButton(
            onClick = onClick,
            modifier = modifier.hoverable(interaction),
            enabled = enabled,
            interactionSource = interaction,
            content = content,
        )
        if (hovered || focused) HintBubble(hint, above)
    }
}

@Composable
private fun HintBubble(text: String, above: Boolean) {
    val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
    val provider = remember(above, gap) { HintPosition(above, gap) }
    Popup(popupPositionProvider = provider, properties = PopupProperties(focusable = false)) {
        Text(
            text,
            color = Cm.Text,
            fontSize = 13.sp,
            maxLines = 1,
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
                .border(1.dp, Cm.Cyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/** Info-bulle centrée sous (ou sur) le bouton, sans sortir de l'écran. */
private class HintPosition(private val above: Boolean, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val x = (anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2).coerceIn(0, maxX)
        val below = anchorBounds.bottom + gap
        val over = anchorBounds.top - gap - popupContentSize.height
        val y = when {
            above && over >= 0 -> over
            !above && below + popupContentSize.height <= windowSize.height -> below
            above -> below
            else -> over.coerceAtLeast(0)
        }
        return IntOffset(x, y)
    }
}

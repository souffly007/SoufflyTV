package fr.bonobo.soufflytv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.bonobo.soufflytv.platform.isAndroid
import fr.bonobo.soufflytv.ui.theme.Cm
import kotlinx.coroutines.launch

/*
 * Rangée horizontale (familles du guide, catégories du replay, saisons…) utilisable sur PC :
 *  - flèches ‹ › aux deux bouts, visibles quand il reste des éléments cachés de ce côté ;
 *  - la molette de la souris fait défiler la rangée ;
 *  - au clavier, ← → passent d'un élément à l'autre, et la rangée suit.
 * Sur Android (doigt, télécommande), c'est une LazyRow ordinaire.
 */

/** Molette verticale de la souris → défilement horizontal de [state] (PC seulement). */
@Composable
internal expect fun Modifier.horizontalWheel(state: LazyListState): Modifier

@Composable
fun ArrowRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: LazyListScope.() -> Unit,
) {
    if (isAndroid) {
        LazyRow(
            modifier = modifier,
            state = state,
            contentPadding = contentPadding,
            horizontalArrangement = horizontalArrangement,
            content = content,
        )
        return
    }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val canBack by remember(state) { derivedStateOf { state.canScrollBackward } }
    val canForward by remember(state) { derivedStateOf { state.canScrollForward } }

    fun page(direction: Int) {
        scope.launch {
            val width = state.layoutInfo.viewportSize.width.coerceAtLeast(200)
            state.animateScrollBy(direction * width * 0.7f)
        }
    }

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        RowArrow("‹", visible = canBack) { page(-1) }
        LazyRow(
            modifier = Modifier
                .weight(1f)
                .horizontalWheel(state)
                .onPreviewKeyEvent { event ->
                    // ← → au clavier : d'un élément à l'autre (la rangée amène l'élément à l'écran)
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft -> focusManager.moveFocus(FocusDirection.Left)
                        Key.DirectionRight -> focusManager.moveFocus(FocusDirection.Right)
                        else -> false
                    }
                },
            state = state,
            contentPadding = contentPadding,
            horizontalArrangement = horizontalArrangement,
            content = content,
        )
        RowArrow("›", visible = canForward) { page(1) }
    }
}

/** Flèche cliquable à la souris (hors du parcours au clavier : ← → suffisent). */
@Composable
private fun RowArrow(label: String, visible: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(horizontal = 4.dp)
            .size(32.dp)
            .alpha(if (visible) 1f else 0f)
            .background(Cm.SurfaceHigher, CircleShape)
            .focusProperties { canFocus = false }
            .clickable(enabled = visible, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Cm.Cyan, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

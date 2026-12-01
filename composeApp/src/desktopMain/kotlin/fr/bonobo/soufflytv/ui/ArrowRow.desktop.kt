package fr.bonobo.soufflytv.ui

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import kotlinx.coroutines.launch

/**
 * Molette verticale de la souris → défilement horizontal de la rangée.
 * La molette horizontale (ou Maj + molette) est déjà gérée par la rangée elle-même.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun Modifier.horizontalWheel(state: LazyListState): Modifier {
    val scope = rememberCoroutineScope()
    return onPointerEvent(PointerEventType.Scroll) { event ->
        val change = event.changes.firstOrNull() ?: return@onPointerEvent
        if (change.isConsumed) return@onPointerEvent
        val delta = change.scrollDelta
        if (delta.y != 0f && delta.x == 0f) {
            scope.launch { state.scrollBy(delta.y * 80f) }
            change.consume()
        }
    }
}

package fr.bonobo.soufflytv.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Sur Android, la rangée se fait glisser au doigt : rien à ajouter. */
@Composable
internal actual fun Modifier.horizontalWheel(state: LazyListState): Modifier = this

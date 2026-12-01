package fr.bonobo.soufflytv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.bonobo.soufflytv.model.Category
import fr.bonobo.soufflytv.model.Channel
import fr.bonobo.soufflytv.ui.theme.Cm
import fr.bonobo.soufflytv.ui.theme.MonoLabel
import kotlinx.coroutines.delay

/*
 * Personnalisation des listes, à la télécommande comme au doigt :
 *  - appui long (ou touche Menu) sur une chaîne : favori, renommer, numéro, déplacer, masquer ;
 *  - appui long (ou touche Menu) sur une catégorie : renommer, déplacer, masquer ;
 *  - mode « déplacer » : ▲ ▼ font monter ou descendre l'élément, OK (ou ✓) termine.
 */

private fun isOkKey(key: Key) = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter

/**
 * Menu ouvert par un appui long à la télécommande : OK est encore enfoncé, et sa répétition
 * déclencherait aussitôt la première action. On ignore OK jusqu'à ce qu'il soit relâché.
 */
@Composable
internal fun Modifier.ignoreHeldOk(heldOk: Boolean): Modifier {
    var armed by remember { mutableStateOf(!heldOk) }
    return onPreviewKeyEvent { event ->
        when {
            armed -> false
            isOkKey(event.key) -> {
                if (event.type == KeyEventType.KeyUp) armed = true
                true
            }
            else -> {
                // une autre touche : OK a forcément été relâché
                armed = true
                false
            }
        }
    }
}

/** Mode « déplacer » d'une liste : ▲ ▼ déplacent l'élément, OK ou Retour terminent. */
internal fun Modifier.moveKeys(active: Boolean, onMove: (delta: Int) -> Unit, onDone: () -> Unit): Modifier =
    if (!active) {
        this
    } else {
        onPreviewKeyEvent { event ->
            when (event.key) {
                Key.DirectionUp, Key.DirectionDown -> {
                    if (event.type == KeyEventType.KeyDown) onMove(if (event.key == Key.DirectionUp) -1 else 1)
                    true
                }
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Back, Key.Escape -> {
                    if (event.type == KeyEventType.KeyUp) onDone()
                    true
                }
                else -> false
            }
        }
    }

/** Fenêtre d'actions : titre, puis une ligne par action ; le focus va sur la première. */
@Composable
private fun EditMenu(
    title: String,
    subtitle: String?,
    heldOk: Boolean,
    onDismiss: () -> Unit,
    content: @Composable EditMenuScope.() -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        repeat(10) {
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50)
        }
    }
    AppDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(420.dp)
                .ignoreHeldOk(heldOk)
                .background(Cm.Surface, RoundedCornerShape(16.dp))
                .border(1.dp, Cm.Cyan.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
        ) {
            if (subtitle != null) Text(subtitle, style = MonoLabel, color = Cm.Cyan, maxLines = 1)
            Text(title, color = Cm.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            EditMenuScope(first).content()
            Action("Fermer", focus = false, onClick = onDismiss, firstRequester = first)
        }
    }
}

internal class EditMenuScope(private val first: FocusRequester) {
    private var focusGiven = false

    @Composable
    fun Item(text: String, accent: Boolean = false, onClick: () -> Unit) {
        val focus = !focusGiven
        focusGiven = true
        Action(text, focus = focus, accent = accent, onClick = onClick, firstRequester = first)
    }
}

@Composable
private fun Action(text: String, focus: Boolean, accent: Boolean = false, onClick: () -> Unit, firstRequester: FocusRequester) {
    Text(
        text,
        color = if (accent) Cm.Cyan else Cm.Text,
        fontSize = 16.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .then(if (focus) Modifier.focusRequester(firstRequester) else Modifier)
            .tvClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

/** Saisie d'un nom ou d'un numéro, avec Valider / Annuler. Vide = valeur d'origine. */
@Composable
internal fun TextPromptDialog(
    title: String,
    hint: String,
    initial: String,
    numeric: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        repeat(10) {
            if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(50)
        }
    }
    AppDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .width(440.dp)
                .background(Cm.Surface, RoundedCornerShape(16.dp))
                .border(1.dp, Cm.Cyan.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .padding(20.dp),
        ) {
            Text(title, color = Cm.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(hint, color = Cm.TextMuted, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            RemoteTextField(
                value = value,
                onValueChange = { text -> value = if (numeric) text.filter { it.isDigit() }.take(5) else text.take(80) },
                modifier = Modifier.fillMaxWidth().focusRequester(first),
                placeholder = if (numeric) "Numéro" else "Nom",
                keyboardOptions = if (numeric) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
                clearable = true,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("Valider", selected = true) { onConfirm(value) }
                Pill("Annuler", selected = false, onClick = onDismiss)
            }
        }
    }
}

/** Ce qu'on peut faire sur une chaîne de la liste (appui long ou touche Menu). */
@Composable
internal fun ChannelEditMenu(
    model: BrowserModel,
    channel: Channel,
    heldOk: Boolean,
    onDismiss: () -> Unit,
    onMove: () -> Unit,
) {
    var prompt by remember { mutableStateOf<String?>(null) } // "name" ou "number"
    when (prompt) {
        "name" -> TextPromptDialog(
            title = "Renommer la chaîne",
            hint = "Laisse vide pour reprendre le nom d'origine",
            initial = channel.name,
            numeric = false,
            onDismiss = onDismiss,
            onConfirm = { name ->
                model.renameChannel(channel, name)
                onDismiss()
            },
        )
        "number" -> TextPromptDialog(
            title = "Numéro de la chaîne",
            hint = "Sert aussi au zapping par numéro. Laisse vide pour le numéro d'origine",
            initial = if (model.hasCustomNumber(channel)) channel.number?.toString().orEmpty() else "",
            numeric = true,
            onDismiss = onDismiss,
            onConfirm = { text ->
                model.setChannelNumber(channel, text.toIntOrNull())
                onDismiss()
            },
        )
        else -> EditMenu(title = channel.name, subtitle = "CHAÎNE", heldOk = heldOk, onDismiss = onDismiss) {
            val favorite = model.isFavorite(channel)
            Item(if (favorite) "★  Retirer des favoris" else "☆  Ajouter aux favoris", accent = true) {
                model.toggleFavorite(channel)
                onDismiss()
            }
            Item("✎  Renommer") { prompt = "name" }
            Item("#  Changer le numéro") { prompt = "number" }
            if (model.canReorder()) {
                Item("↕  Déplacer dans la liste") {
                    onDismiss()
                    onMove()
                }
            }
            Item("⊘  Masquer cette chaîne") {
                model.hideChannel(channel)
                onDismiss()
            }
            if (model.isRenamed(channel)) {
                Item("↺  Reprendre le nom d'origine") {
                    model.renameChannel(channel, null)
                    onDismiss()
                }
            }
        }
    }
}

/** Ce qu'on peut faire sur une catégorie du fournisseur (appui long ou touche Menu). */
@Composable
internal fun CategoryEditMenu(
    model: BrowserModel,
    category: Category,
    heldOk: Boolean,
    onDismiss: () -> Unit,
    onMove: () -> Unit,
) {
    var renaming by remember { mutableStateOf(false) }
    if (renaming) {
        TextPromptDialog(
            title = "Renommer la catégorie",
            hint = "Laisse vide pour reprendre le nom d'origine",
            initial = category.name,
            numeric = false,
            onDismiss = onDismiss,
            onConfirm = { name ->
                model.renameCategory(category, name)
                onDismiss()
            },
        )
        return
    }
    EditMenu(title = category.name, subtitle = "CATÉGORIE", heldOk = heldOk, onDismiss = onDismiss) {
        Item("✎  Renommer", accent = true) { renaming = true }
        Item("↕  Déplacer dans la liste") {
            onDismiss()
            onMove()
        }
        Item("⊘  Masquer cette catégorie") {
            model.hideCategory(category)
            onDismiss()
        }
        if (model.isCategoryRenamed(category)) {
            Item("↺  Reprendre le nom d'origine") {
                model.renameCategory(category, null)
                onDismiss()
            }
        }
    }
}

/** Bandeau affiché pendant un déplacement. */
@Composable
internal fun MoveHint(modifier: Modifier = Modifier) {
    Text(
        "▲ ▼ pour déplacer · OK pour terminer",
        style = MonoLabel,
        color = Cm.Cyan,
        modifier = modifier.padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

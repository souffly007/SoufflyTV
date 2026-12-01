package fr.bonobo.soufflytv.ui.theme

import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import fr.bonobo.soufflytv.data.AppTheme
import fr.bonobo.soufflytv.data.ThemePrefs
import kotlin.math.abs

/** Fonds, cadres et textes d'un thème (le cyan reste le même partout). */
private class Palette(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val surfaceHigher: Color,
    val outline: Color,
    val text: Color,
    val textMuted: Color,
)

/** Thème d'origine, façon CyanogenMod : noir profond. */
private val BlackPalette = Palette(
    background = Color(0xFF05080A),
    surface = Color(0xFF0B1115),
    surfaceHigh = Color(0xFF111A1F),
    surfaceHigher = Color(0xFF18242B),
    outline = Color(0xFF1E323A),
    text = Color(0xFFE2F3F6),
    textMuted = Color(0xFF7D959D),
)

/** Gris foncé (anthracite) : cadres #808080, textes éclaircis pour rester lisibles. */
private val GreyPalette = Palette(
    background = Color(0xFF2B2B2B),
    surface = Color(0xFF333333),
    surfaceHigh = Color(0xFF3B3B3B),
    surfaceHigher = Color(0xFF464646),
    outline = Color(0xFF808080),
    text = Color(0xFFEDEDED),
    textMuted = Color(0xFFA6A6A6),
)

/**
 * Palette de l'appli : cyan électrique, texte clair, sur fond noir ou gris foncé (réglage).
 * Les fonds et textes suivent le thème choisi : tout l'écran se redessine quand il change.
 */
object Cm {
    private val palette: Palette
        get() = if (ThemePrefs.theme == AppTheme.GREY) GreyPalette else BlackPalette

    val Background: Color get() = palette.background
    val Surface: Color get() = palette.surface
    val SurfaceHigh: Color get() = palette.surfaceHigh
    val SurfaceHigher: Color get() = palette.surfaceHigher
    val Outline: Color get() = palette.outline

    val Cyan = Color(0xFF00D4EC)
    val CyanDeep = Color(0xFF00838F)
    val CyanGlow = Color(0x2600D4EC)
    val OnCyan = Color(0xFF00252A)

    val Text: Color get() = palette.text
    val TextMuted: Color get() = palette.textMuted
    val Error = Color(0xFFFF5C7A)
    val Success = Color(0xFF3DDC97)
}

/** Style « terminal » pour les petites étiquettes techniques. */
val MonoLabel = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    letterSpacing = 1.sp,
)

/** Couleurs des composants Material (menus, boutons, champs…), d'après le thème en cours. */
private fun cyanogenScheme() = darkColorScheme(
    primary = Cm.Cyan,
    onPrimary = Cm.OnCyan,
    primaryContainer = Cm.CyanDeep,
    onPrimaryContainer = Cm.Text,
    secondary = Cm.CyanDeep,
    onSecondary = Cm.Text,
    tertiary = Cm.Cyan,
    background = Cm.Background,
    onBackground = Cm.Text,
    surface = Cm.Surface,
    onSurface = Cm.Text,
    surfaceVariant = Cm.SurfaceHigh,
    onSurfaceVariant = Cm.TextMuted,
    surfaceContainerLowest = Cm.Background,
    surfaceContainerLow = Cm.Surface,
    surfaceContainer = Cm.Surface,
    surfaceContainerHigh = Cm.SurfaceHigh,
    surfaceContainerHighest = Cm.SurfaceHigher,
    outline = Cm.Outline,
    outlineVariant = Cm.Outline,
    error = Cm.Error,
    onError = Color.Black,
)

/**
 * Défilement minimal quand un élément prend le focus : on ne bouge que s'il sort de l'écran.
 * (Sur Android TV, Compose place par défaut l'élément au tiers de la hauteur : l'en-tête des séries
 * et le bandeau « À la une » se retrouvaient coupés.)
 */
@OptIn(ExperimentalFoundationApi::class)
private val MinimalBringIntoView = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val trailingEdge = offset + size
        return when {
            offset >= 0f && trailingEdge <= containerSize -> 0f // déjà visible
            offset < 0f && trailingEdge > containerSize -> 0f // plus grand que la zone : on ne bouge pas
            abs(offset) < abs(trailingEdge - containerSize) -> offset
            else -> trailingEdge - containerSize
        }
    }
}

/** Couleur du « curseur » de la télécommande (réglable). */
val LocalFocusColor = staticCompositionLocalOf { Color(0xFFFFD600) }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SoufflyTheme(focusColor: Color = Color(0xFFFFD600), textScale: Float = 1f, content: @Composable () -> Unit) {
    // Taille du texte (réglage) : tous les textes en sp suivent, les marges et icônes ne bougent pas
    val density = LocalDensity.current
    val theme = ThemePrefs.theme
    val scheme = remember(theme) { cyanogenScheme() }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalDensity provides Density(density.density, density.fontScale * textScale),
            LocalFocusColor provides focusColor,
            LocalBringIntoViewSpec provides MinimalBringIntoView,
            // Boutons Material (Lecture, icônes du lecteur…) : fond bien visible quand ils ont le focus
            LocalRippleConfiguration provides RippleConfiguration(
                color = focusColor,
                rippleAlpha = RippleAlpha(
                    draggedAlpha = 0.16f,
                    focusedAlpha = 0.42f,
                    hoveredAlpha = 0.10f,
                    pressedAlpha = 0.30f,
                ),
            ),
            content = content,
        )
    }
}

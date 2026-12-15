package io.github.yhzion.velo.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

private val LocalSurface = staticCompositionLocalOf { VeloPalettes.dark.chrome }
private val LocalRadii = staticCompositionLocalOf { VeloRadii() }
private val LocalSizes = staticCompositionLocalOf { VeloSizes() }
private val LocalType = staticCompositionLocalOf { VeloType() }
private val LocalSpace = staticCompositionLocalOf { VeloSpace() }
private val LocalUiSize = staticCompositionLocalOf { UiSize.Large }
/** The colour chosen for the focused pane's edge (Appearance → Active pane), or null for the palette's. Not static: only its readers recompose when it changes. */
private val LocalPaneHighlight = compositionLocalOf<Color?> { null }

/** The tokens, as the screens read them. */
object VeloTheme {
    /**
     * The palette of the appearance chosen (Appearance → Theme, [AppTheme]), with the phone's accent where it has one
     * ([follow]). Dark until [follow] is called.
     */
    var colors: VeloColors by mutableStateOf(VeloPalettes.dark)
        private set

    /** The [dark] or the light palette, with [accent] on every surface, or the palette's own for null ([systemAccent]). Main thread. */
    fun follow(dark: Boolean, accent: Color?) {
        val palette = if (dark) VeloPalettes.dark else VeloPalettes.light
        if (colors.dark == dark && accent == (colors.chrome.accent.takeIf { colors !== palette })) return
        colors = if (accent == null) palette else palette.withAccent(accent)
    }

    /** [follow] in the appearance shown now: for a test, or a caller that changes only the accent. */
    fun followAccent(accent: Color?) = follow(colors.dark, accent)

    /** The colours of the surface this part of the screen sits on ([VeloSurface]); chrome unless set. */
    val surface: SurfaceColors @Composable @ReadOnlyComposable get() = LocalSurface.current
    val radii: VeloRadii @Composable @ReadOnlyComposable get() = LocalRadii.current
    val sizes: VeloSizes @Composable @ReadOnlyComposable get() = LocalSizes.current
    /** The size the user chose, which [sizes] are drawn at. */
    val uiSize: UiSize @Composable @ReadOnlyComposable get() = LocalUiSize.current
    val type: VeloType @Composable @ReadOnlyComposable get() = LocalType.current
    /** The redesign's spacing steps, 4 to 24 at Medium. */
    val space: VeloSpace @Composable @ReadOnlyComposable get() = LocalSpace.current

    /** A length a redesign board gives at Medium, at the current size ([mediumAt]): for a board's number that no token holds. */
    @Composable @ReadOnlyComposable
    fun medium(value: Dp): Dp = mediumAt(LocalUiSize.current, value)

    /** The edge of the pane that takes the keys, and its split handles: the chosen colour at the palette's strength. */
    val paneFocus: Color @Composable get() = LocalPaneHighlight.current?.copy(alpha = colors.paneFocus.alpha) ?: colors.paneFocus

    /** The selected tab's edge in the overview, which the focused pane's edge turns into: the chosen colour, else the backdrop's accent. */
    val selectedCardEdge: Color @Composable get() = LocalPaneHighlight.current ?: colors.backdrop.accent
}

/**
 * Provides the tokens of the chosen appearance ([VeloTheme.colors]) at the chosen [size]. Content starts on chrome.
 * Material components inside pick them up through a colour scheme, a typography and
 * shapes made from the tokens. [paneHighlight], when set, replaces the palette's colour of
 * the focused pane's edge ([VeloTheme.paneFocus], [VeloTheme.selectedCardEdge]).
 */
@Composable
fun VeloTheme(size: UiSize = UiSize.Large, paneHighlight: Color? = null, content: @Composable () -> Unit) {
    val sizes = remember(size) { veloSizes(size) }
    val density = LocalDensity.current
    val type = remember(size, density) { veloType(size).onPixels(density) }
    val radii = remember(size) { veloRadii(size) }
    val space = remember(size) { veloSpace(size) }
    CompositionLocalProvider(
        LocalSizes provides sizes, LocalType provides type, LocalRadii provides radii, LocalPaneHighlight provides paneHighlight,
        LocalSpace provides space, LocalUiSize provides size,
    ) {
        VeloSurface(VeloTheme.colors.chrome, content)
    }
}

/**
 * [content] sits on the surface whose colours are [colors]: one of the five groups of
 * [VeloTheme.colors]. Components read their colours from it ([VeloTheme.surface]), and so do
 * Material components.
 */
@Composable
fun VeloSurface(colors: SurfaceColors, content: @Composable () -> Unit) {
    val scrim = VeloTheme.colors.scrim
    val type = VeloTheme.type
    val radii = VeloTheme.radii
    MaterialTheme(
        colorScheme = remember(colors, scrim) { materialColors(colors, scrim) },
        typography = remember(type) { materialTypography(type) },
        shapes = remember(radii) { materialShapes(radii) },
    ) {
        CompositionLocalProvider(
            LocalSurface provides colors,
            LocalContentColor provides colors.text,
            LocalTextStyle provides type.body,
            content = content,
        )
    }
}

/**
 * The accent Android makes from the wallpaper or the colour picked in its settings (Material You), in the tone it
 * gives a [dark] theme (light, so that it reads on the dark surfaces) or a light one (dark, for the light surfaces).
 * Null before Android 12, which has none.
 */
fun systemAccent(context: Context, dark: Boolean = true): Color? = when {
    Build.VERSION.SDK_INT >= 34 -> Color(context.getColor(if (dark) android.R.color.system_primary_dark else android.R.color.system_primary_light))
    Build.VERSION.SDK_INT >= 31 -> Color(context.getColor(if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600))
    else -> null
}

/**
 * Appearance → Theme: the app's palette follows the phone's dark theme ([System]), or is [Light] or [Dark] whatever
 * the phone's is.
 */
enum class AppTheme(
    /** The value kept in the settings. */
    val saved: String,
) {
    System("system"), Light("light"), Dark("dark");

    /** Whether this choice is dark where the phone's own theme is [systemDark]. */
    fun dark(systemDark: Boolean): Boolean = when (this) {
        System -> systemDark
        Light -> false
        Dark -> true
    }

    companion object {
        /** The choice a saved value stands for; a missing or unknown one is [System]. */
        fun parse(saved: String?): AppTheme = entries.firstOrNull { it.saved == saved } ?: System
    }
}

/** Whether [config] is in night mode: the phone's dark theme, or the app's own night mode where Android was told one. */
fun systemDark(config: android.content.res.Configuration): Boolean =
    config.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES

/** A rounded rectangle of a radius token. */
fun rounded(radius: Dp): Shape = RoundedCornerShape(radius)

/** A disc, or a rectangle whose short sides are half circles. */
val Capsule: Shape = RoundedCornerShape(percent = 50)

/**
 * The Material 3 colour scheme of a surface group: what a Material component that remains
 * (a switch, a slider, a chip, a button, a snackbar) draws with on that surface. Containers
 * that hold text take the selected-row fill, not glass: text is readable on it in every group,
 * while the backdrop's glass is a mid grey that only carries a glyph.
 */
fun materialColors(s: SurfaceColors, scrim: Color): ColorScheme {
    return (if (s.surface.luminance() > 0.5f) lightColorScheme() else darkColorScheme()).copy(
        primary = s.accent, onPrimary = s.onAccent,
        primaryContainer = s.glassSelected, onPrimaryContainer = s.onGlass,
        inversePrimary = s.accent,
        secondary = s.accent, onSecondary = s.onAccent,
        secondaryContainer = s.glassSelected, onSecondaryContainer = s.onGlass,
        tertiary = s.accent, onTertiary = s.onAccent,
        tertiaryContainer = s.glassSelected, onTertiaryContainer = s.onGlass,
        background = s.surface, onBackground = s.text,
        surface = s.surface, onSurface = s.text,
        surfaceVariant = s.selected, onSurfaceVariant = s.secondary,
        surfaceTint = s.surface,
        inverseSurface = s.text, inverseOnSurface = s.surface,
        error = s.danger, onError = s.onDanger,
        errorContainer = s.selected, onErrorContainer = s.text,
        outline = s.secondary, outlineVariant = s.divider,
        scrim = scrim.copy(alpha = 1f),
        surfaceBright = s.selected, surfaceDim = s.surface,
        surfaceContainerLowest = s.surface, surfaceContainerLow = s.surface,
        surfaceContainer = s.selected, surfaceContainerHigh = s.selected, surfaceContainerHighest = s.selected,
    )
}

private fun materialTypography(t: VeloType) = Typography(
    displayLarge = t.wordmark, displayMedium = t.wordmark, displaySmall = t.wordmark,
    headlineLarge = t.screenTitle, headlineMedium = t.screenTitle, headlineSmall = t.overlayTitle,
    titleLarge = t.overlayTitle, titleMedium = t.title, titleSmall = t.header,
    bodyLarge = t.body, bodyMedium = t.body, bodySmall = t.caption,
    labelLarge = t.bodyStrong, labelMedium = t.caption, labelSmall = t.caption,
)

private fun materialShapes(r: VeloRadii) = Shapes(
    extraSmall = RoundedCornerShape(r.tile), small = RoundedCornerShape(r.tile),
    medium = RoundedCornerShape(r.card), large = RoundedCornerShape(r.card), extraLarge = RoundedCornerShape(r.overlay),
)

package app.falseheat.clips

// Design tokens adapted from OpenMemeBand cee9eec048529736d842c415d21ecf5612049f84.
// Copyright (c) 2026 TouchTechClub and OpenMemeBand contributors, MIT.
// See assets/licenses/OpenMemeBand-LICENSE.txt and Fonts-OFL-LICENSE.txt.

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import android.app.Activity
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * The app's colours. Besides the usual surface / primary roles there are three accent containers
 * (sun, mint, rose) that the health tiles and quick actions use, each with its "on" colour.
 */
@Immutable
data class OmbColors(
    val surface: Color,
    val surfaceContainer: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val text: Color,
    val textSecondary: Color,
    val inverseSurface: Color,
    val inverseOnSurface: Color,
    /** The action colour on an inverse surface (snackbar actions). */
    val inversePrimary: Color,
    val sunContainer: Color,
    val onSunContainer: Color,
    val mintContainer: Color,
    val onMintContainer: Color,
    val roseContainer: Color,
    val onRoseContainer: Color,
    val violetContainer: Color,
    val onVioletContainer: Color,
    val peachContainer: Color,
    val onPeachContainer: Color,
    val error: Color,
    val isDark: Boolean,
)

val LightOmbColors = OmbColors(
    surface = Color(0xFFF7F8FF),
    surfaceContainer = Color(0xFFEBEEF9),
    primary = Color(0xFF2C57CF),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDAE2FF),
    onPrimaryContainer = Color(0xFF001849),
    text = Color(0xFF191C22),
    textSecondary = Color(0xFF44474F),
    inverseSurface = Color(0xFF2E3036),
    inverseOnSurface = Color(0xFFEFF0F7),
    inversePrimary = Color(0xFFB3C5FF),
    sunContainer = Color(0xFFFFE27A),
    onSunContainer = Color(0xFF231B00),
    mintContainer = Color(0xFFB8F0DA),
    onMintContainer = Color(0xFF002117),
    roseContainer = Color(0xFFFFD9E2),
    onRoseContainer = Color(0xFF3E0019),
    violetContainer = Color(0xFFE9DDFB),
    onVioletContainer = Color(0xFF351561),
    peachContainer = Color(0xFFFFDCC7),
    onPeachContainer = Color(0xFF4B210A),
    error = Color(0xFFBA1A1A),
    isDark = false,
)

val DarkOmbColors = OmbColors(
    surface = Color(0xFF111318),
    surfaceContainer = Color(0xFF1E2128),
    primary = Color(0xFFB3C5FF),
    onPrimary = Color(0xFF0E2A6E),
    primaryContainer = Color(0xFF26408A),
    onPrimaryContainer = Color(0xFFDAE2FF),
    text = Color(0xFFE2E2E9),
    textSecondary = Color(0xFFC4C6D0),
    inverseSurface = Color(0xFFE2E2E9),
    inverseOnSurface = Color(0xFF2E3036),
    inversePrimary = Color(0xFF2C57CF),
    sunContainer = Color(0xFF4F3F00),
    onSunContainer = Color(0xFFFFE27A),
    mintContainer = Color(0xFF00483A),
    onMintContainer = Color(0xFFB8F0DA),
    roseContainer = Color(0xFF6E2440),
    onRoseContainer = Color(0xFFFFD9E2),
    violetContainer = Color(0xFF493076),
    onVioletContainer = Color(0xFFECDFFF),
    peachContainer = Color(0xFF643419),
    onPeachContainer = Color(0xFFFFDBC5),
    error = Color(0xFFFFB4AB),
    isDark = true,
)

val LocalOmbColors = staticCompositionLocalOf { LightOmbColors }

/** Shorthand: `Omb.colors.primary`, `Omb.text.title`. */
object Omb {
    val colors: OmbColors
        @Composable @ReadOnlyComposable
        get() = LocalOmbColors.current
    val text: OmbType get() = OmbType
}

private fun nunito(weight: Int) = Font(
    R.font.nunito,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

private fun bricolage(weight: Int) = Font(
    R.font.bricolage_grotesque,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

/** Body and UI text. */
val Nunito = FontFamily(nunito(400), nunito(600), nunito(700), nunito(800), nunito(900))

/** Big numbers (steps, bpm, times). */
val Bricolage = FontFamily(bricolage(400), bricolage(600), bricolage(700), bricolage(800))

private fun style(size: Int, weight: Int, lineHeight: TextUnit = TextUnit.Unspecified, tracking: Float = 0f, family: FontFamily = Nunito) =
    TextStyle(
        fontFamily = family,
        fontSize = size.sp,
        fontWeight = FontWeight(weight),
        lineHeight = lineHeight,
        letterSpacing = if (tracking == 0f) TextUnit.Unspecified else tracking.sp,
    )

/**
 * The text styles the designs use, by role. Sizes and weights come from the design file
 * (Nunito for text, Bricolage Grotesque ExtraBold for figures).
 */
object OmbType {
    /** Screen titles on tab roots ("Thursday", "Band"): 30 / 800. */
    val screenTitle = style(30, 800, 1.2.em, -0.75f)

    /** Titles in a top app bar with a back arrow ("Sleep", "Alerts & calls"): 22 / 800. */
    val barTitle = style(22, 800, 1.2.em, -0.3f)

    /** Hero sentences on primary cards: 24 / 800. */
    val hero = style(24, 800, 1.21.em, -0.6f)

    /** Sheet and permission titles: 26 / 800. */
    val sheetTitle = style(26, 800, 1.19.em, -0.65f)

    /** Card titles: 16 / 800. */
    val cardTitle = style(16, 800)

    /** Tile labels ("Steps", "Heart"): 15 / 800. */
    val tileLabel = style(15, 800)

    /** List row titles: 15 / 800. */
    val rowTitle = style(15, 800)

    /** List row subtitles: 13 / 600. */
    val rowSub = style(13, 600)

    /** Body copy: 15 / 600. */
    val body = style(15, 600, 1.47.em)

    /** Small meta lines under figures: 12 / 700. */
    val meta = style(12, 700)

    /** Section eyebrows ("WHEN TO BUZZ"): 13 / 800, tracked, upper-case at the call site. */
    val eyebrow = style(13, 800, tracking = 1.2f)

    /** Button labels: 15 / 800. */
    val button = style(15, 800)

    /** Small button / chip labels: 14 / 800. */
    val chip = style(14, 800)

    /** Navigation bar labels: 12 / 700 (800 when selected). */
    val navLabel = style(12, 700)

    /** Hero figure (steps on Today): 40 / Bricolage 800. */
    val figureXL = style(40, 800, 1.05.em, -1f, Bricolage)

    /** Large figure (sleep duration hero): 48 / Bricolage 800. */
    val figureHero = style(48, 800, 1.0.em, -1.4f, Bricolage)

    /** Tile figure ("72", "97%"): 30 / Bricolage 800. */
    val figureL = style(30, 800, 1.07.em, -0.75f, Bricolage)

    /** Row figure ("6h 43m"): 20 / Bricolage 800. */
    val figureM = style(20, 800, 1.1.em, -0.4f, Bricolage)

    /** Small figures in stat grids: 17 / Bricolage 800. */
    val figureS = style(17, 800, 1.15.em, -0.2f, Bricolage)
}

private val AppTypography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
        displayMedium = t.displayMedium.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
        displaySmall = t.displaySmall.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
        headlineLarge = t.headlineLarge.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
        headlineMedium = t.headlineMedium.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
        headlineSmall = t.headlineSmall.copy(fontFamily = Nunito, fontWeight = FontWeight.ExtraBold),
        titleLarge = OmbType.barTitle,
        titleMedium = OmbType.cardTitle,
        titleSmall = OmbType.rowTitle,
        bodyLarge = OmbType.body,
        bodyMedium = OmbType.body,
        bodySmall = OmbType.rowSub,
        labelLarge = OmbType.button,
        labelMedium = OmbType.chip,
        labelSmall = OmbType.meta,
    )
}

private fun OmbColors.toMaterial() = if (isDark) {
    darkColorScheme(
        primary = primary, onPrimary = onPrimary, primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
        secondary = primary, onSecondary = onPrimary, secondaryContainer = mintContainer, onSecondaryContainer = onMintContainer,
        tertiary = onSunContainer, tertiaryContainer = sunContainer, onTertiaryContainer = onSunContainer,
        background = surface, onBackground = text, surface = surface, onSurface = text,
        surfaceVariant = surfaceContainer, onSurfaceVariant = textSecondary,
        surfaceContainerLowest = surface, surfaceContainerLow = surfaceContainer, surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainer, surfaceContainerHighest = surfaceContainer,
        inverseSurface = inverseSurface, inverseOnSurface = inverseOnSurface, inversePrimary = inversePrimary,
        outline = textSecondary, outlineVariant = textSecondary.copy(alpha = 0.3f), error = error,
    )
} else {
    lightColorScheme(
        primary = primary, onPrimary = onPrimary, primaryContainer = primaryContainer, onPrimaryContainer = onPrimaryContainer,
        secondary = primary, onSecondary = onPrimary, secondaryContainer = mintContainer, onSecondaryContainer = onMintContainer,
        tertiary = onSunContainer, tertiaryContainer = sunContainer, onTertiaryContainer = onSunContainer,
        background = surface, onBackground = text, surface = surface, onSurface = text,
        surfaceVariant = surfaceContainer, onSurfaceVariant = textSecondary,
        surfaceContainerLowest = surface, surfaceContainerLow = surfaceContainer, surfaceContainer = surfaceContainer,
        surfaceContainerHigh = surfaceContainer, surfaceContainerHighest = surfaceContainer,
        inverseSurface = inverseSurface, inverseOnSurface = inverseOnSurface, inversePrimary = inversePrimary,
        outline = textSecondary, outlineVariant = textSecondary.copy(alpha = 0.3f), error = error,
    )
}

/** Same OpenMemeBand palette and typography with Klips' independent theme preference. */
@Composable
internal fun KlipsTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val preferred by remember(context) { ThemePrefs.flow(context) }.collectAsStateWithLifecycle()
    val dark = when (preferred) {
        ClipTheme.SYSTEM -> isSystemInDarkTheme()
        ClipTheme.LIGHT -> false
        ClipTheme.DARK -> true
    }
    val colors = if (dark) DarkOmbColors else LightOmbColors
    SideEffect {
        (context as? Activity)?.window?.let { window ->
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalOmbColors provides colors) {
        MaterialTheme(
            colorScheme = colors.toMaterial(),
            typography = AppTypography,
            shapes = Shapes(extraSmall = KlipsShapes.small, small = KlipsShapes.inner, medium = KlipsShapes.banner,
                large = KlipsShapes.group, extraLarge = KlipsShapes.hero),
            content = content,
        )
    }
}

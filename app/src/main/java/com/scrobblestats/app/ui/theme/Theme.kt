package com.scrobblestats.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.scrobblestats.app.domain.AccentScheme

/** All colours of one theme (dark AMOLED or light). */
data class Palette(
    val light: Boolean,
    val background: Color,
    val card: Color,
    val cardRaised: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val other: Color,
    /** Text / icons on an accent-coloured surface (buttons, switch thumbs). */
    val onAccent: Color,
    /** Categorical slots (validated for CVD separation & contrast on the card colour). */
    val series: List<Color>,
)

val DarkPalette = Palette(
    light = false,
    background = Color(0xFF000000),
    card = Color(0xFF0A0A0D),
    cardRaised = Color(0xFF111116),
    outline = Color(0xFF18181F),
    textPrimary = Color(0xFFF2F2F5),
    textSecondary = Color(0xFF9A9AA8),
    textMuted = Color(0xFF5E5E6B),
    other = Color(0xFF4A4A55),
    onAccent = Color.Black,
    series = listOf(
        Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05),
        Color(0xFFE24D8B), Color(0xFF0AAC23), Color(0xFF9887EF), Color(0xFFEB6263),
    ),
)

val LightPalette = Palette(
    light = true,
    background = Color(0xFFF4F4F7),
    card = Color(0xFFFFFFFF),
    cardRaised = Color(0xFFECECF1),
    outline = Color(0xFFDCDCE4),
    textPrimary = Color(0xFF15151A),
    textSecondary = Color(0xFF4E4E58),
    textMuted = Color(0xFF6A6A75),
    other = Color(0xFFA3A3AD),
    onAccent = Color.White,
    series = listOf(
        Color(0xFF2F6FD0), Color(0xFFC4561C), Color(0xFF00866C), Color(0xFF9A6600),
        Color(0xFFC23B74), Color(0xFF0A8A1F), Color(0xFF6F5BD8), Color(0xFFCF4546),
    ),
)

/**
 * Colours of the current theme. The getters read a snapshot state, so composables and Canvas
 * draw blocks that use them are redrawn automatically when the user switches dark ↔ light.
 */
object Amoled {
    private val palette = mutableStateOf(DarkPalette)

    val current: Palette get() = palette.value
    val isLight: Boolean get() = palette.value.light

    fun use(light: Boolean) {
        val p = if (light) LightPalette else DarkPalette
        if (palette.value != p) palette.value = p
    }

    val Background: Color get() = palette.value.background
    val Card: Color get() = palette.value.card
    val CardRaised: Color get() = palette.value.cardRaised
    val Outline: Color get() = palette.value.outline
    val TextPrimary: Color get() = palette.value.textPrimary
    val TextSecondary: Color get() = palette.value.textSecondary
    val TextMuted: Color get() = palette.value.textMuted
    val Other: Color get() = palette.value.other
    val OnAccent: Color get() = palette.value.onAccent
    val Series: List<Color> get() = palette.value.series

    val NeonBlue = Color(0xFF00A8FF)
    val LastFmRed = Color(0xFFFF2A4B)
}

val LocalAccent = staticCompositionLocalOf { Amoled.NeonBlue }

fun AccentScheme.color(light: Boolean = Amoled.isLight): Color = Color(if (light) lightArgb else argb)

private val AppTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    )
}

@Composable
fun ScrobbleTheme(accent: AccentScheme, light: Boolean = false, content: @Composable () -> Unit) {
    SideEffect { Amoled.use(light) }
    val p = if (light) LightPalette else DarkPalette
    val animated by animateColorAsState(accent.color(light), tween(450), label = "accent")
    val scheme = if (light) lightColorScheme(
        primary = animated,
        onPrimary = p.onAccent,
        primaryContainer = animated.copy(alpha = 0.14f),
        onPrimaryContainer = animated,
        secondary = animated,
        secondaryContainer = animated.copy(alpha = 0.12f),
        onSecondaryContainer = p.textPrimary,
        background = p.background,
        onBackground = p.textPrimary,
        surface = p.background,
        onSurface = p.textPrimary,
        surfaceVariant = p.card,
        onSurfaceVariant = p.textSecondary,
        surfaceContainerLowest = p.card,
        surfaceContainerLow = p.card,
        surfaceContainer = p.card,
        surfaceContainerHigh = p.cardRaised,
        surfaceContainerHighest = p.cardRaised,
        outline = p.outline,
        outlineVariant = p.outline,
        error = Color(0xFFC62839),
    ) else darkColorScheme(
        primary = animated,
        onPrimary = p.onAccent,
        primaryContainer = animated.copy(alpha = 0.18f),
        onPrimaryContainer = animated,
        secondary = animated,
        secondaryContainer = animated.copy(alpha = 0.16f),
        onSecondaryContainer = p.textPrimary,
        background = p.background,
        onBackground = p.textPrimary,
        surface = p.background,
        onSurface = p.textPrimary,
        surfaceVariant = p.card,
        onSurfaceVariant = p.textSecondary,
        surfaceContainerLowest = p.background,
        surfaceContainerLow = p.card,
        surfaceContainer = p.card,
        surfaceContainerHigh = p.cardRaised,
        surfaceContainerHighest = p.cardRaised,
        outline = p.outline,
        outlineVariant = p.outline,
        error = Color(0xFFFF5A6E),
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalAccent provides animated) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}

/** WCAG contrast ratio of two opaque colours (unit tested for every accent). */
fun contrastRatio(a: Color, b: Color): Double {
    fun lum(c: Color): Double {
        fun ch(v: Float): Double = if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        return 0.2126 * ch(c.red) + 0.7152 * ch(c.green) + 0.0722 * ch(c.blue)
    }
    val (hi, lo) = listOf(lum(a), lum(b)).sortedDescending()
    return (hi + 0.05) / (lo + 0.05)
}

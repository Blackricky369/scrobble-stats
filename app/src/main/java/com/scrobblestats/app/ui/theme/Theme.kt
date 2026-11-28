package com.scrobblestats.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.scrobblestats.app.domain.AccentScheme

object Amoled {
    val Background = Color(0xFF000000)
    val Card = Color(0xFF0A0A0D)
    val CardRaised = Color(0xFF111116)
    val Outline = Color(0xFF18181F)
    val TextPrimary = Color(0xFFF2F2F5)
    val TextSecondary = Color(0xFF9A9AA8)
    val TextMuted = Color(0xFF5E5E6B)
    val Other = Color(0xFF4A4A55)

    val NeonBlue = Color(0xFF00A8FF)
    val LastFmRed = Color(0xFFFF2A4B)

    /** Categorical slots (validated for CVD separation & contrast on #0A0A0D). */
    val Series = listOf(
        Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05),
        Color(0xFFE24D8B), Color(0xFF0AAC23), Color(0xFF9887EF), Color(0xFFEB6263),
    )
}

val LocalAccent = staticCompositionLocalOf { Amoled.NeonBlue }

fun AccentScheme.color(): Color = when (this) {
    AccentScheme.NEON_BLUE -> Amoled.NeonBlue
    AccentScheme.LASTFM_RED -> Amoled.LastFmRed
}

private val AppTypography = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    )
}

@Composable
fun ScrobbleTheme(accent: AccentScheme, content: @Composable () -> Unit) {
    val animated by animateColorAsState(accent.color(), tween(450), label = "accent")
    val scheme = darkColorScheme(
        primary = animated,
        onPrimary = Color.Black,
        primaryContainer = animated.copy(alpha = 0.18f),
        onPrimaryContainer = animated,
        secondary = animated,
        secondaryContainer = animated.copy(alpha = 0.16f),
        onSecondaryContainer = Amoled.TextPrimary,
        background = Amoled.Background,
        onBackground = Amoled.TextPrimary,
        surface = Amoled.Background,
        onSurface = Amoled.TextPrimary,
        surfaceVariant = Amoled.Card,
        onSurfaceVariant = Amoled.TextSecondary,
        surfaceContainerLowest = Amoled.Background,
        surfaceContainerLow = Amoled.Card,
        surfaceContainer = Amoled.Card,
        surfaceContainerHigh = Amoled.CardRaised,
        surfaceContainerHighest = Amoled.CardRaised,
        outline = Amoled.Outline,
        outlineVariant = Amoled.Outline,
        error = Color(0xFFFF5A6E),
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalAccent provides animated) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}

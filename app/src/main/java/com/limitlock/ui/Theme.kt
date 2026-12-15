package com.limitlock.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.limitlock.R

val Onest = FontFamily(
    Font(R.font.onest_regular, FontWeight.Normal),
    Font(R.font.onest_medium, FontWeight.Medium),
    Font(R.font.onest_semibold, FontWeight.SemiBold),
    Font(R.font.onest_bold, FontWeight.Bold),
)

@Immutable
data class Palette(
    val bg: Color,
    val surface: Color,
    val track: Color,
    val line: Color,
    val ink: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val watch: Color,
    val remind: Color,
    val block: Color,
    val dark: Boolean,
) {
    fun level(level: Int) = when (level) { 1 -> watch; 2 -> remind; else -> block }
}

val LightPalette = Palette(
    bg = Color(0xFFF3F1EC), surface = Color(0xFFFFFFFF), track = Color(0xFFE9E6DF),
    line = Color(0xFFE6E2DA), ink = Color(0xFF16181D), muted = Color(0xFF6B6F77),
    accent = Color(0xFF1D6A51), onAccent = Color(0xFFFFFFFF),
    watch = Color(0xFF4F6482), remind = Color(0xFFB0740A), block = Color(0xFFBF3B2C),
    dark = false,
)

val DarkPalette = Palette(
    bg = Color(0xFF0D0E11), surface = Color(0xFF17191D), track = Color(0xFF25282E),
    line = Color(0xFF24272D), ink = Color(0xFFEDEEF0), muted = Color(0xFF8E939C),
    accent = Color(0xFF63C9A2), onAccent = Color(0xFF07110D),
    watch = Color(0xFF93A8C6), remind = Color(0xFFE8B14A), block = Color(0xFFF06B5D),
    dark = true,
)

val LocalPalette = staticCompositionLocalOf { LightPalette }

/** Tabular figures so times like 1h 11m don't jitter as they count. */
val Numbers = TextStyle(fontFamily = Onest, fontFeatureSettings = "tnum")

private fun typography(): Typography {
    val t = Typography()
    fun TextStyle.o() = copy(fontFamily = Onest)
    return Typography(
        displayLarge = t.displayLarge.o(), displayMedium = t.displayMedium.o(), displaySmall = t.displaySmall.o(),
        headlineLarge = t.headlineLarge.o().copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.o().copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        headlineSmall = t.headlineSmall.o().copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.o().copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.o().copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.o().copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.o(), bodyMedium = t.bodyMedium.o(), bodySmall = t.bodySmall.o(),
        labelLarge = t.labelLarge.o().copy(fontWeight = FontWeight.SemiBold),
        labelMedium = t.labelMedium.o().copy(fontWeight = FontWeight.SemiBold),
        labelSmall = t.labelSmall.o().copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
    )
}

@Composable
fun LimitTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val p = if (dark) DarkPalette else LightPalette
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = p.accent, onPrimary = p.onAccent,
        background = p.bg, onBackground = p.ink,
        surface = p.surface, onSurface = p.ink,
        surfaceVariant = p.track, onSurfaceVariant = p.muted,
        surfaceContainerLowest = p.surface, surfaceContainerLow = p.surface,
        surfaceContainer = p.surface, surfaceContainerHigh = p.surface, surfaceContainerHighest = p.track,
        outline = p.line, outlineVariant = p.line,
        secondaryContainer = p.track, onSecondaryContainer = p.ink,
        error = p.block,
    )
    MaterialTheme(colorScheme = scheme, typography = typography()) {
        CompositionLocalProvider(LocalPalette provides p, content = content)
    }
}

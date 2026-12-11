package org.galplayer.launcher.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.galplayer.launcher.model.ThemeMode
import org.galplayer.launcher.model.ThemePalette

/**
 * Shared shape scale. Material's defaults are tuned for dense desktop forms;
 * Shiori is a touch-first bookshelf, so corners are rounder and consistent
 * with [Radius].
 */
private val ShioriShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(Radius.chip),
    small = androidx.compose.foundation.shape.RoundedCornerShape(Radius.artwork),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(Radius.card),
    large = androidx.compose.foundation.shape.RoundedCornerShape(Radius.hero),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(Radius.pill),
)

/**
 * Tightens Material's default type scale for long Chinese labels.
 *
 * The stock line heights leave multi-line titles floating apart, and the
 * label sizes are too small to read on a phone held at arm's length. Only the
 * roles Shiori actually uses are overridden, so anything else keeps the
 * Material defaults.
 */
private val ShioriTypography = Typography().let { base ->
    base.copy(
        headlineSmall = base.headlineSmall.copy(
            fontWeight = FontWeight.Bold,
            lineHeight = 30.sp,
        ),
        titleLarge = base.titleLarge.copy(
            fontWeight = FontWeight.Bold,
            lineHeight = 26.sp,
        ),
        titleMedium = base.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            lineHeight = 22.sp,
        ),
        bodyLarge = base.bodyLarge.copy(lineHeight = 22.sp),
        bodyMedium = base.bodyMedium.copy(lineHeight = 20.sp),
        bodySmall = base.bodySmall.copy(lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(fontWeight = FontWeight.Medium),
        labelMedium = base.labelMedium.copy(fontWeight = FontWeight.Medium),
    )
}

/** Section heading style used by cards, dialogs and sheets alike. */
val SectionTitleStyle: TextStyle
    @Composable get() = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)

/** Supporting copy under a heading or control label. */
val SupportingTextStyle: TextStyle
    @Composable get() = MaterialTheme.typography.bodySmall

@Composable
fun LauncherTheme(mode: ThemeMode, palette: ThemePalette, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val primary = Color(if (dark) palette.darkPrimary else palette.lightPrimary)
    val secondary = Color(palette.secondary)
    val tertiary = Color(palette.tertiary)

    // Neutral ramp tinted very slightly toward the accent hue. A fixed
    // blue-grey page fought every warm palette: amber and mocha surfaces ended
    // up olive-brown on a cold background. Tinting the neutrals keeps the page
    // and the accent in the same family while staying close to neutral, so
    // cards remain a calm resting surface and body text keeps its contrast.
    val background = if (dark) {
        lerp(Color(0xFF0D0F13), primary, 0.05f)
    } else {
        lerp(Color(0xFFF6F7FA), primary, 0.035f)
    }
    val surface = if (dark) {
        lerp(Color(0xFF171A20), primary, 0.05f)
    } else {
        lerp(Color(0xFFFFFFFF), primary, 0.015f)
    }
    val surfaceVariant = if (dark) {
        lerp(Color(0xFF22262E), primary, 0.07f)
    } else {
        lerp(Color(0xFFEEF0F4), primary, 0.06f)
    }
    val surfaceContainer = if (dark) {
        lerp(Color(0xFF1D2027), primary, 0.06f)
    } else {
        lerp(Color(0xFFF2F3F7), primary, 0.05f)
    }
    // Outline / muted text used to inherit Material's default purple-grey,
    // which is why hairlines and captions drifted off-palette.
    val outline = if (dark) Color(0xFF4A505B) else Color(0xFFB4BAC6)
    val outlineVariant = if (dark) Color(0xFF2E333C) else Color(0xFFDDE1E9)
    val onSurface = if (dark) Color(0xFFEDEFF3) else Color(0xFF14171C)
    val onSurfaceVariant = if (dark) Color(0xFFA3AAB7) else Color(0xFF555C69)

    val colorScheme = if (dark) darkColorScheme(
        primary = primary,
        onPrimary = lerp(primary, Color.Black, 0.82f),
        primaryContainer = lerp(primary, surface, 0.78f),
        onPrimaryContainer = lerp(primary, Color.White, 0.55f),
        secondary = secondary,
        onSecondary = lerp(secondary, Color.Black, 0.82f),
        secondaryContainer = lerp(secondary, surface, 0.78f),
        onSecondaryContainer = lerp(secondary, Color.White, 0.55f),
        tertiary = tertiary,
        tertiaryContainer = lerp(tertiary, surface, 0.78f),
        onTertiaryContainer = lerp(tertiary, Color.White, 0.55f),
        background = background,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainer = surfaceContainer,
        outline = outline,
        outlineVariant = outlineVariant,
    ) else lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = lerp(primary, Color.White, 0.86f),
        onPrimaryContainer = lerp(primary, Color.Black, 0.55f),
        secondary = secondary,
        onSecondary = Color.White,
        secondaryContainer = lerp(secondary, Color.White, 0.86f),
        onSecondaryContainer = lerp(secondary, Color.Black, 0.55f),
        tertiary = tertiary,
        tertiaryContainer = lerp(tertiary, Color.White, 0.86f),
        onTertiaryContainer = lerp(tertiary, Color.Black, 0.55f),
        background = background,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = onSurfaceVariant,
        surfaceContainer = surfaceContainer,
        outline = outline,
        outlineVariant = outlineVariant,
    )
    MaterialTheme(
        colorScheme = colorScheme,
        shapes = ShioriShapes,
        typography = ShioriTypography,
        content = content,
    )
}

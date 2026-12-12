package org.galplayer.launcher.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

@Composable
internal fun windowSize(): DpSize {
    val bounds = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { DpSize(bounds.width.toDp(), bounds.height.toDp()) }
}

/**
 * Single source of truth for spacing, radius and surface tones.
 *
 * Every screen used to hardcode its own dp values, which made the same visual
 * role (page gutter, card padding, stacked rows) drift apart between the
 * library, settings and per-game sheets. These tokens keep the hierarchy
 * readable: [Space] grows with the importance of the gap, [Radius] grows with
 * the size of the surface, and [ShioriTones] keeps elevation/hairline contrast
 * consistent in both colour schemes.
 */
object Space {
    /** Hairline gaps inside a single control (icon to label). */
    val xs: Dp = 4.dp

    /** Tight gaps between related rows. */
    val sm: Dp = 8.dp

    /** Default gap between sibling cards and stacked rows. */
    val md: Dp = 12.dp

    /** Card inner padding and grid gutters. */
    val lg: Dp = 16.dp

    /** Page gutter on phones. */
    val xl: Dp = 20.dp

    /** Section separation and tablet gutters. */
    val xxl: Dp = 24.dp
}

object Radius {
    /** Small inline chips and badges. */
    val chip: Dp = 8.dp

    /** Artwork and nested surfaces. */
    val artwork: Dp = 12.dp

    /** Standard cards and buttons. */
    val card: Dp = 16.dp

    /** Hero surfaces such as the continue-playing banner. */
    val hero: Dp = 22.dp

    /** Navigation rail / bar pills. */
    val pill: Dp = 28.dp
}

/** Minimum comfortable touch target, applied to every tappable row. */
val MinTouchTarget: Dp = 48.dp

/**
 * Horizontal page gutter shared by every screen.
 *
 * The library page used three different left edges — header and search box at
 * 20dp, filter chips and the grid at 16dp — so nothing lined up when you
 * scanned down the page. Every block now starts at this value.
 */
val PageGutter: Dp = Space.xl

/** Consistent card shape so every Surface shares one corner language. */
val CardShape = RoundedCornerShape(Radius.card)

/**
 * Derived surface tones. Reading them through this object keeps the alpha and
 * hairline values identical across screens instead of re-deriving them with
 * slightly different numbers in each file.
 *
 * Every tone that is used as a `Surface` colour must stay **opaque and equal
 * to a scheme colour**. Material 3 resolves `contentColorFor()` by exact colour
 * equality, so a tone like `surface.copy(alpha = 0.88f)` matches nothing,
 * `contentColor` falls back to `Color.Unspecified` and every default-coloured
 * `Text` inside the card renders black — invisible on a dark card. Tones are
 * therefore opaque, and the depth that used to come from alpha now comes from
 * the neutral ramp in [LauncherTheme] plus the card shadow.
 */
object ShioriTones {
    /** Resting card fill. Opaque so cards stay clean over the ambient tint. */
    val card: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surface

    /** Secondary / inset surface, one step down from [card]. */
    val inset: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceVariant

    /** Hairline border shared by every card. */
    val hairline: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant

    /** Stronger border for selected or focused surfaces. */
    val hairlineStrong: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)

    /** Tinted fill used behind selected navigation entries and active chips. */
    val accentSoft: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primaryContainer
}

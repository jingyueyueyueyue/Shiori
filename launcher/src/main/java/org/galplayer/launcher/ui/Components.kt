package org.galplayer.launcher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.galplayer.launcher.model.EngineType

/**
 * Ambient page backdrop.
 *
 * The old gradient stacked primary, secondary and tertiary at low alpha, which
 * mixed three unrelated hues into a muddy wash — amber's olive plus its
 * blue-grey secondary plus a brown tertiary read as dirty grey. The backdrop
 * now stays in one hue family: a soft accent glow at the top, the plain page
 * colour through the body, and only a whisper of the accent at the bottom.
 */
@Composable
fun AmbientBackground(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to lerp(colors.background, colors.primary, 0.105f),
                    0.38f to lerp(colors.background, colors.primary, 0.025f),
                    0.72f to colors.background,
                    1f to lerp(colors.background, colors.primary, 0.04f),
                ),
            ),
        content = { content() },
    )
}

/**
 * The one card used everywhere.
 *
 * Previously each screen passed its own alpha / shadow / corner values, so the
 * same "card" role looked different in the library, settings and per-game
 * sheet. Card fill, hairline and corner now come from [ShioriTones] and
 * [Radius] so they stay identical.
 *
 * Depth comes from the shadow rather than from a translucent fill: an opaque
 * card keeps its content colour resolvable (see [ShioriTones]) and keeps body
 * text legible over the ambient backdrop in both colour schemes.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(Space.lg),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.border(1.dp, ShioriTones.hairline, CardShape),
        shape = CardShape,
        color = ShioriTones.card,
        tonalElevation = 0.dp,
        shadowElevation = 1.dp,
        content = {
            Column(
                Modifier.padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(Space.sm),
                content = content,
            )
        },
    )
}

/**
 * A card with a heading.
 *
 * `subtitle` gives the heading a second level of hierarchy, and `trailing`
 * reserves the heading row for a small action, so screens no longer stack a
 * bare bold line above unrelated content.
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassCard(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = SectionTitleStyle)
                if (subtitle != null) {
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        subtitle,
                        style = SupportingTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(Space.sm))
                trailing()
            }
        }
        Spacer(Modifier.height(Space.xs))
        content()
    }
}

/**
 * Switch row.
 *
 * The whole row is now the touch target (at least [MinTouchTarget] tall)
 * instead of only the switch thumb, and title/subtitle spacing is tokenised.
 * Tapping the text toggles the switch, which matters on a phone where the
 * 52dp switch alone is easy to miss.
 */
@Composable
fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MinTouchTarget)
            .toggleable(checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    subtitle,
                    style = SupportingTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(Space.md))
        Switch(checked, onCheckedChange = null)
    }
}

data class Choice<T>(val value: T, val label: String)

/**
 * Label + dropdown row.
 *
 * The dropdown trigger now has a visible container and a minimum touch height,
 * so the current value reads as an interactive control rather than plain text,
 * and the selected entry is marked inside the menu.
 */
@Composable
fun <T> ChoiceRow(
    title: String,
    value: T,
    choices: List<Choice<T>>,
    onSelect: (T) -> Unit,
    subtitle: String? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.value == value }?.label ?: value.toString()
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MinTouchTarget)
            .clickable(role = Role.Button) { expanded = true }
            .padding(vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Spacer(Modifier.height(Space.xs))
                Text(
                    subtitle,
                    style = SupportingTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.width(Space.md))
        Box {
            Surface(
                shape = RoundedCornerShape(Radius.chip),
                color = if (expanded) ShioriTones.accentSoft else ShioriTones.inset,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (expanded) ShioriTones.hairlineStrong else ShioriTones.hairline,
                ),
                modifier = Modifier.widthIn(max = 154.dp).defaultMinSize(minHeight = 40.dp),
            ) {
                Text(
                    "$selected  ▾",
                    Modifier.padding(horizontal = Space.md, vertical = Space.sm),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = if (expanded) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            }
            DropdownMenu(expanded, { expanded = false }) {
                choices.forEach { choice ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                choice.label,
                                fontWeight = if (choice.value == value) FontWeight.Bold else FontWeight.Normal,
                                color = if (choice.value == value) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        },
                        onClick = {
                            expanded = false
                            onSelect(choice.value)
                        },
                    )
                }
            }
        }
    }
}

/**
 * Engine tag drawn on top of artwork.
 *
 * The fill is the plain accent colour, not an alpha copy of it: a translucent
 * colour cannot resolve a content colour, and a solid tag keeps its label
 * readable over a bright poster instead of washing out.
 */
@Composable
fun EngineBadge(engine: EngineType, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(Radius.pill), color = MaterialTheme.colorScheme.primary) {
        Text(
            if (engine == EngineType.CATSYSTEM2) "CS2" else engine.displayName,
            Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * Corner shape shared by every button.
 *
 * Buttons used to inherit whatever Material default shape the component had,
 * so a filled action, an outlined secondary action and a quiet text action
 * each had a different silhouette on the same screen.
 */
val ButtonShape = RoundedCornerShape(Radius.card)

/**
 * Shrinks a control slightly while it is held.
 *
 * The press reads immediately even on actions that dismiss their container,
 * and it makes the whole button feel like the target rather than just its label.
 */
@Composable
private fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "button-press")
    return this.graphicsLayer { scaleX = scale; scaleY = scale }
}

/**
 * Filled primary action.
 *
 * Use for the one action a screen is built around. The accent fill, the shared
 * [ButtonShape] and the [MinTouchTarget] height come from one place, so the
 * primary action looks the same in the library, the settings and the per-game
 * sheet. [icon] is laid out with a fixed gap before the label, so an
 * icon-and-text button lines up with a text-only one.
 */
@Composable
fun ShioriButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = MinTouchTarget).pressScale(interaction),
        shape = ButtonShape,
        interactionSource = interaction,
        contentPadding = PaddingValues(horizontal = Space.xl, vertical = Space.sm),
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(Space.sm))
        }
        content()
    }
}

/**
 * Tinted secondary action.
 *
 * Sits between the filled primary action and the outlined one: it carries the
 * accent hue without the full accent fill, so two of these never out-shout the
 * primary action on the same screen.
 */
@Composable
fun ShioriTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = MinTouchTarget).pressScale(interaction),
        shape = ButtonShape,
        color = colors.primaryContainer,
        contentColor = colors.onPrimaryContainer,
        interactionSource = interaction,
    ) {
        Row(
            Modifier.padding(horizontal = Space.xl, vertical = Space.sm),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                icon()
                Spacer(Modifier.width(Space.sm))
            }
            content()
        }
    }
}

/**
 * Outlined secondary action.
 *
 * Keeps the hairline border and the same silhouette as [ShioriButton], so a
 * row of these next to a filled action reads as one family. [contentColor]
 * allows the destructive variant without a separate component.
 */
@Composable
fun ShioriOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = MaterialTheme.colorScheme.primary,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = MinTouchTarget).pressScale(interaction),
        shape = ButtonShape,
        interactionSource = interaction,
        border = BorderStroke(1.dp, if (enabled) ShioriTones.hairlineStrong else ShioriTones.hairline),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = contentColor),
        contentPadding = PaddingValues(horizontal = Space.xl, vertical = Space.sm),
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(Space.sm))
        }
        content()
    }
}

/**
 * Quiet tertiary action.
 *
 * No container, but it still gets the shared height and the press feedback, so
 * it does not look like plain text next to the other buttons.
 */
@Composable
fun ShioriTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = MaterialTheme.colorScheme.primary,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.defaultMinSize(minHeight = MinTouchTarget).pressScale(interaction),
        shape = ButtonShape,
        interactionSource = interaction,
        colors = ButtonDefaults.textButtonColors(contentColor = contentColor),
        contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.sm),
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(Space.sm))
        }
        content()
    }
}

/** Consistent "no results" / "nothing here yet" block. */
@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().padding(vertical = Space.xxl, horizontal = Space.xl),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

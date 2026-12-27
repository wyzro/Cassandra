package com.wyzro.cassandra.ui

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.ui.theme.CassandraSpacing

/**
 * Standalone icon button for top-bar and secondary actions: no idle
 * container, 48dp touch target, ripple only while pressed.
 */
@Composable
fun AccentIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier,
        content = content,
    )
}

/**
 * Plain leading list icon with no container. The fixed 40dp column keeps
 * row text on one alignment grid; accent stays reserved for selected
 * states and primary actions, so list icons stay quiet. The icon is tinted
 * as supporting content so the row title stays the primary element.
 */
@Composable
fun AccentLeadingIcon(icon: ImageVector, toneSeed: String = "", tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(
        modifier = Modifier.size(40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = tint,
        )
    }
}

/**
 * Section header. The label style and primary color separate it from the
 * row titles below, which use the larger body style. [action] is an optional
 * compact control aligned with the header, such as an add button.
 */
@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    action: (@Composable () -> Unit)? = null,
) {
    val header: @Composable () -> Unit = {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (action == null) {
        Column(
            modifier = modifier.padding(
                top = CassandraSpacing.sectionTop,
                bottom = CassandraSpacing.sectionBottom,
            ),
        ) {
            header()
        }
        return
    }
    Row(
        // The action button is 40dp tall, so the padding shrinks by the
        // extra height to keep the header text on the same rhythm as plain headers.
        modifier = modifier
            .fillMaxWidth()
            .padding(top = CassandraSpacing.sectionTop - CassandraSpacing.inlineGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            header()
        }
        Spacer(Modifier.width(CassandraSpacing.inlineGap))
        action()
    }
}

@Composable
fun SettingsGroup(content: @Composable () -> Unit) {
    // Tonal group: one stock elevated card in the low container tier
    // holds the rows, which stay transparent so the group reads as a
    // single surface against the page background.
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
        ) {
            content()
        }
    }
}

@Composable
fun FloatingActionSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    // Flat action row on the background; emphasis comes from the actions.
    Box(modifier = modifier) {
        content()
    }
}

/** Widest a trailing value may get, so it never squeezes the row title. */
private val RowValueMaxWidth = 168.dp

/** Leading inset shared by every row in a group: text starts after the icon column. */
private val RowTextStart = 56.dp

/** Opacity of text and icons in a disabled row. */
private const val DISABLED_ALPHA = 0.38f

/**
 * Trailing value or state text of a row. Kept to the body style in the
 * supporting color so the title stays the primary element.
 */
@Composable
private fun RowValueText(text: String, enabled: Boolean = true) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
            alpha = if (enabled) 1f else DISABLED_ALPHA,
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = RowValueMaxWidth),
    )
}

@Composable
private fun RowChevron(enabled: Boolean = true) {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        modifier = Modifier.size(20.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
            alpha = if (enabled) 1f else DISABLED_ALPHA,
        ),
    )
}

/**
 * One list row in a settings group: body-large title, body-medium
 * description in the supporting color, a leading icon on the alignment
 * grid, and the caller's trailing control.
 */
@Composable
fun SettingListRow(
    title: String,
    subtitle: String = "",
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    role: Role? = Role.Button,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    stackedValue: String = "",
    trailing: @Composable () -> Unit,
) {
    // Disabled rows dim their text so the state is visible beyond the control.
    val headline = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = DISABLED_ALPHA)
    }
    val supporting = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DISABLED_ALPHA)
    }
    ListItem(
        headlineContent = {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        supportingContent = if (subtitle.isBlank() && stackedValue.isBlank()) {
            null
        } else {
            {
                Column {
                    // A value moved under the title so the title keeps the full row width.
                    if (stackedValue.isNotBlank()) {
                        Text(
                            stackedValue,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary.copy(
                                alpha = if (enabled) 1f else DISABLED_ALPHA,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        leadingContent = leading ?: { AccentLeadingIcon(checkNotNull(icon), tint = supporting) },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = headline,
            supportingColor = supporting,
        ),
        modifier = if (onClick != null) {
            Modifier.clickable(enabled = enabled, role = role, onClick = onClick)
        } else {
            Modifier
        },
    )
}

@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    value: String = "",
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    chevron: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
) {
    // With an enlarged system font the trailing value would squeeze the
    // title into a column too narrow for its words, so it moves under it.
    val stackValue = value.isNotBlank() && LocalDensity.current.fontScale >= 1.3f
    SettingListRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        onClick = onClick,
        enabled = enabled,
        stackedValue = if (stackValue) value else "",
        trailing = {
            if (trailing != null) {
                trailing()
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CassandraSpacing.inlineGap),
                ) {
                    if (value.isNotBlank() && !stackValue) RowValueText(value, enabled = enabled)
                    if (onClick != null && chevron) RowChevron(enabled = enabled)
                }
            }
        },
    )
}

@Composable
fun SettingSwitch(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    SettingListRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        onClick = { onCheckedChange(!checked) },
        role = Role.Switch,
        enabled = enabled,
    ) {
        // The row already exposes the switch semantics; clearing the
        // thumb's own semantics avoids a second TalkBack stop.
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

/**
 * Single-choice setting as a list row: the current value is the trailing
 * text and the options open in a menu anchored to the row. Form input
 * keeps [DropdownField]; this is the row form used inside settings groups.
 * [leading] replaces the row icon (for a color swatch) and [optionLeading]
 * replaces the selection check in the menu. [valueLabel] overrides the text
 * shown for the current value and [isSelected] decides which options are
 * marked, for when the setting can be in a state outside [options].
 */
@Composable
fun <T> SettingDropdown(
    title: String,
    value: T,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    onValueChange: (T) -> Unit,
    icon: ImageVector? = null,
    leading: (@Composable () -> Unit)? = null,
    optionLeading: (@Composable (T) -> Unit)? = null,
    subtitle: String = "",
    enabled: Boolean = true,
    valueLabel: String? = null,
    isSelected: (T) -> Boolean = { it == value },
) {
    var expanded by remember { mutableStateOf(false) }
    val rowLeading = leading ?: {
        Box(
            modifier = Modifier.size(40.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                checkNotNull(icon),
                contentDescription = null,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DISABLED_ALPHA)
                },
            )
        }
    }
    val valueColor = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DISABLED_ALPHA)
    }
    val currentLabel = valueLabel ?: optionLabel(value)
    // An enlarged system font moves the value under the title, as in [SettingRow].
    val stackValue = LocalDensity.current.fontScale >= 1.3f
    Box {
        SettingListRow(
            title = title,
            subtitle = subtitle,
            onClick = { expanded = true },
            role = Role.DropdownList,
            enabled = enabled,
            leading = rowLeading,
            stackedValue = if (stackValue) currentLabel else "",
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(CassandraSpacing.inlineGap),
            ) {
                if (!stackValue) {
                    Text(
                        text = currentLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = valueColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = RowValueMaxWidth),
                    )
                }
                Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = valueColor,
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { option ->
                val selected = isSelected(option)
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    // A fixed slot keeps every option label on one edge whether or not it is selected.
                    leadingIcon = {
                        if (optionLeading != null) {
                            optionLeading(option)
                        } else {
                            Box(
                                modifier = Modifier.size(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(Icons.Filled.Check, contentDescription = null)
                                }
                            }
                        }
                    },
                    trailingIcon = if (optionLeading != null && selected) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        onValueChange(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

/**
 * Step-valued setting as a title row with its current value, followed by a
 * slider that spans the group so the track stays aligned with the text.
 */
@Composable
fun SettingSlider(
    icon: ImageVector,
    title: String,
    valueLabel: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    subtitle: String = "",
    enabled: Boolean = true,
) {
    val stackValue = LocalDensity.current.fontScale >= 1.3f
    Column {
        // The header is laid out by hand instead of as a list row: a list
        // row adds 16dp below its text, which pushes the track too far down.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccentLeadingIcon(
                icon,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (enabled) 1f else DISABLED_ALPHA,
                ),
            )
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(
                    alpha = if (enabled) 1f else DISABLED_ALPHA,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!stackValue) {
                Spacer(Modifier.width(16.dp))
                StackedValue(valueLabel, enabled)
            }
        }
        // An enlarged system font moves the value under the title, as in [SettingRow].
        if (stackValue) {
            StackedValue(
                valueLabel,
                enabled,
                modifier = Modifier.padding(start = RowTextStart, top = 2.dp),
            )
        }
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (enabled) 1f else DISABLED_ALPHA,
                ),
                modifier = Modifier.padding(start = RowTextStart, end = 16.dp, top = 2.dp),
            )
        }
        // Stock track and thumb without the stop dot, tick dots, and the gap
        // around the thumb: a continuous bar reads cleaner inside a list row.
        val interactionSource = remember { MutableInteractionSource() }
        val sliderState = rememberSliderState(
            value = value,
            steps = steps,
            trackRange = valueRange,
        )
        // Follow the setting when it changes from elsewhere, such as a restored backup.
        LaunchedEffect(value) {
            if (sliderState.value != value) sliderState.value = value
        }
        Slider(
            state = sliderState,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            enabled = enabled,
            interactionSource = interactionSource,
            thumb = {
                SliderDefaults.Thumb(
                    interactionSource = interactionSource,
                    enabled = enabled,
                    thumbSize = DpSize(20.dp, 20.dp),
                )
            },
            track = { state ->
                SliderDefaults.Track(
                    sliderState = state,
                    enabled = enabled,
                    drawStopIndicator = null,
                    drawTick = { _, _ -> },
                    thumbTrackGapSize = 0.dp,
                )
            },
        )
    }
}

/** The slider's live value: the accent color, because it changes while dragging. */
@Composable
private fun StackedValue(text: String, enabled: Boolean, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.primary.copy(
            alpha = if (enabled) 1f else DISABLED_ALPHA,
        ),
        maxLines = 1,
        modifier = modifier,
    )
}

/**
 * Explanatory paragraph that belongs to the rows above it inside a group.
 * Indented to the row text column so it reads as supporting content.
 */
@Composable
fun SettingNote(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = modifier.padding(start = RowTextStart, end = 16.dp, bottom = 16.dp),
    )
}

/** Form control, such as a text field, inset to the row padding inside a group. */
@Composable
fun SettingField(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 0.dp, bottom = 12.dp),
    ) {
        content()
    }
}

/** Receiver for [SettingActions] that sizes each button for the current layout. */
class SettingActionsScope internal constructor(private val buttonModifier: Modifier) {
    /** Lays out one button so it shares the row with its siblings. */
    @Composable
    fun action(button: @Composable (modifier: Modifier) -> Unit) {
        button(buttonModifier)
    }
}

/**
 * Buttons that belong to a settings group. Pairs share the row at normal
 * text sizes; once a large font scale would clip the labels, each button
 * takes the full row instead.
 */
@Composable
fun SettingActions(
    modifier: Modifier = Modifier,
    content: @Composable SettingActionsScope.() -> Unit,
) {
    val stacked = LocalDensity.current.fontScale > 1.3f
    val inset = modifier
        .fillMaxWidth()
        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
    if (stacked) {
        Column(
            modifier = inset,
            verticalArrangement = Arrangement.spacedBy(CassandraSpacing.inlineGap),
        ) {
            SettingActionsScope(Modifier.fillMaxWidth()).content()
        }
    } else {
        Row(
            modifier = inset,
            horizontalArrangement = Arrangement.spacedBy(CassandraSpacing.inlineGap),
        ) {
            SettingActionsScope(Modifier.weight(1f)).content()
        }
    }
}

/** Spacing between multi-line entries that share one group. */
@Composable
fun SettingDivider() {
    Spacer(Modifier.height(8.dp))
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    primaryActionLabel: String? = null,
    onPrimaryAction: (() -> Unit)? = null,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (message.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 340.dp),
            )
        }
        if (primaryActionLabel != null && onPrimaryAction != null) {
            Spacer(Modifier.height(24.dp))
            Button(onClick = onPrimaryAction) {
                Text(primaryActionLabel, maxLines = 1)
            }
        }
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(
                onClick = onSecondaryAction,
                ) {
                Text(secondaryActionLabel, maxLines = 1)
            }
        }
    }
}

@Composable
fun StatusChip(text: String, modifier: Modifier = Modifier) {
    FilterChip(
        border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            labelColor = MaterialTheme.colorScheme.onSurface,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        selected = true,
        onClick = {},
        label = { Text(text, maxLines = 1) },
        // A status label is not an action: expose only its text.
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(text) },
    )
}

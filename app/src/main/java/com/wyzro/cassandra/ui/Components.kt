package com.wyzro.cassandra.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wyzro.cassandra.ui.theme.CassandraSpacing
import kotlinx.coroutines.delay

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
 * Plain leading list icon with no container. The fixed 48dp column keeps
 * row text on one alignment grid; accent stays reserved for selected
 * states and primary actions, so list icons stay quiet. The icon is tinted
 * as supporting content so the row title stays the primary element.
 */
@Composable
fun AccentLeadingIcon(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(
        modifier = Modifier.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(26.dp),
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
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 22.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { heading() },
        )
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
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
                .padding(vertical = 8.dp),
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
private val RowValueMaxWidth = 144.dp

/** Leading inset shared by every row in a group: text starts after the icon column. */
private val RowTextStart = 80.dp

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
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
            alpha = if (enabled) 1f else DISABLED_ALPHA,
        ),
        textAlign = TextAlign.End,
        modifier = Modifier.widthIn(max = RowValueMaxWidth),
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
    toggleChecked: Boolean? = null,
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
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 24.sp),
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
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
                            color = MaterialTheme.colorScheme.primary.copy(
                                alpha = if (enabled) 1f else DISABLED_ALPHA,
                            ),
                        )
                    }
                    if (subtitle.isNotBlank()) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
                        )
                    }
                }
            }
        },
        leadingContent = leading ?: icon?.let { { AccentLeadingIcon(it, tint = supporting) } },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = headline,
            supportingColor = supporting,
        ),
        modifier = Modifier
            .heightIn(min = 72.dp)
            .then(
                when {
                    // toggleable exposes the checked state to TalkBack;
                    // a plain clickable with Role.Switch does not.
                    onClick != null && toggleChecked != null -> Modifier.toggleable(
                        value = toggleChecked,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = { onClick() },
                    )
                    onClick != null ->
                        Modifier.clickable(enabled = enabled, role = role, onClick = onClick)
                    else -> Modifier
                },
            ),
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
    info: FeatureInfo? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    // With an enlarged system font the trailing value would squeeze the
    // title into a column too narrow for its words, so it moves under it.
    val stackValue = value.isNotBlank() && LocalDensity.current.fontScale >= 1.15f
    SettingListRow(
        title = title,
        subtitle = subtitle,
        icon = icon,
        onClick = onClick,
        enabled = enabled,
        stackedValue = if (stackValue) value else "",
        trailing = {
            if (trailing != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CassandraSpacing.inlineGap),
                ) {
                    if (info != null) FeatureInfoButton(info)
                    trailing()
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(CassandraSpacing.inlineGap),
                ) {
                    if (info != null) FeatureInfoButton(info)
                    if (value.isNotBlank() && !stackValue) RowValueText(value, enabled = enabled)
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
    info: FeatureInfo? = null,
) {
    SettingListRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        onClick = { onCheckedChange(!checked) },
        role = Role.Switch,
        enabled = enabled,
        toggleChecked = checked,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(CassandraSpacing.inlineGap),
        ) {
            if (info != null) FeatureInfoButton(info)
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
}

/**
 * Single-choice setting as a list row: the current value is the trailing
 * text and the options open in a menu anchored to the row. Form input
 * keeps [DropdownField]; this is the row form used inside settings groups.
 * [valueLabel] overrides the text shown for the current value and
 * [isSelected] decides which options are marked, for when the setting can
 * be in a state outside [options].
 */
@Composable
fun <T> SettingDropdown(
    title: String,
    value: T,
    options: List<T>,
    optionLabel: @Composable (T) -> String,
    onValueChange: (T) -> Unit,
    icon: ImageVector? = null,
    subtitle: String = "",
    enabled: Boolean = true,
    valueLabel: String? = null,
    isSelected: (T) -> Boolean = { it == value },
    info: FeatureInfo? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    // Rows without an icon keep the same text edge as icon rows.
    val rowLeading: (@Composable () -> Unit) = icon?.let { rowIcon ->
        {
            AccentLeadingIcon(
                rowIcon,
                tint = if (enabled) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DISABLED_ALPHA)
                },
            )
        }
    } ?: { Box(modifier = Modifier.size(48.dp)) }
    val valueColor = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = DISABLED_ALPHA)
    }
    val currentLabel = valueLabel ?: optionLabel(value)
    // An enlarged system font moves the value under the title, as in [SettingRow].
    val stackValue = LocalDensity.current.fontScale >= 1.15f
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
                if (info != null) FeatureInfoButton(info)
                if (!stackValue) {
                    Text(
                        text = currentLabel,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
                        color = valueColor,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(max = RowValueMaxWidth),
                    )
                }
                Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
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
                    modifier = Modifier.semantics { this.selected = selected },
                    text = { Text(optionLabel(option)) },
                    // A fixed slot keeps every option label on one edge whether or not it is selected.
                    leadingIcon = {
                        Box(
                            modifier = Modifier.size(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(Icons.Filled.Check, contentDescription = null)
                            }
                        }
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
 * Local value of a settings slider while it moves. Writing settings on
 * every step serializes the whole settings file per step, so the draft
 * only commits when the drag ends. A short settle delay also commits
 * adjustments that never report an end, such as accessibility steps,
 * and leaving the page flushes a pending value. The draft clears once
 * the stored value catches up, or when the stored value changes
 * elsewhere (reset, restored backup) before the draft commits.
 */
internal class SliderDraft<T> {
    var value by mutableStateOf<T?>(null)

    /** True only during a physical drag, from the interaction source. */
    var dragging by mutableStateOf(false)
    var committed by mutableStateOf<T?>(null)

    fun moveTo(newValue: T) {
        if (newValue != committed) committed = null
        value = newValue
    }

    fun finish(stored: T, onCommit: (T) -> Unit) {
        val current = value ?: return
        if (current != stored && current != committed) {
            committed = current
            onCommit(current)
        }
    }
}

@Composable
internal fun <T> rememberSliderDraft(
    stored: T,
    onCommit: (T) -> Unit,
): SliderDraft<T> {
    val draft = remember { SliderDraft<T>() }
    val currentStored by rememberUpdatedState(stored)
    val currentCommit by rememberUpdatedState(onCommit)
    LaunchedEffect(stored) {
        // External change before commit (reset, restore) wins over a
        // pending draft; a committed draft waits for its own write to
        // land instead of snapping back to the previous value.
        if (!draft.dragging &&
            (draft.value == stored || draft.committed == null)
        ) {
            draft.value = null
            draft.committed = null
        }
    }
    LaunchedEffect(draft.value, draft.dragging) {
        val current = draft.value ?: return@LaunchedEffect
        if (draft.dragging ||
            current == currentStored ||
            current == draft.committed
        ) {
            return@LaunchedEffect
        }
        delay(SLIDER_COMMIT_DELAY_MILLIS)
        if (draft.value == current && !draft.dragging) {
            draft.finish(currentStored, currentCommit)
        }
    }
    // A commit that never lands (failed write) must not leave the
    // slider showing a value that was never stored.
    LaunchedEffect(draft.committed) {
        val pending = draft.committed ?: return@LaunchedEffect
        delay(SLIDER_COMMIT_EXPIRY_MILLIS)
        if (draft.committed == pending &&
            draft.value == pending &&
            currentStored != pending &&
            !draft.dragging
        ) {
            draft.value = null
            draft.committed = null
        }
    }
    DisposableEffect(draft) {
        onDispose { draft.finish(currentStored, currentCommit) }
    }
    return draft
}

/** Interaction source that tracks physical dragging on [draft]. */
@Composable
internal fun <T> rememberSliderInteraction(
    draft: SliderDraft<T>,
): MutableInteractionSource {
    val source = remember { MutableInteractionSource() }
    LaunchedEffect(source, draft) {
        source.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> draft.dragging = true
                is DragInteraction.Stop,
                is DragInteraction.Cancel,
                -> draft.dragging = false
            }
        }
    }
    return source
}

private const val SLIDER_COMMIT_DELAY_MILLIS = 600L
private const val SLIDER_COMMIT_EXPIRY_MILLIS = 2_000L

/**
 * Step-valued setting as a title row with its current value, followed by a
 * slider that spans the group so the track stays aligned with the text.
 * The label follows the draft while dragging; [onValueCommit] runs once
 * when the value settles, not on every step.
 */
@Composable
fun SettingSlider(
    icon: ImageVector,
    title: String,
    valueLabel: (Float) -> String,
    value: Float,
    onValueCommit: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    subtitle: String = "",
    enabled: Boolean = true,
) {
    val draft = rememberSliderDraft(value, onValueCommit)
    val shownValue = draft.value ?: value
    val shownLabel = valueLabel(shownValue)
    val stackValue = LocalDensity.current.fontScale >= 1.15f
    Column {
        // The header is laid out by hand instead of as a list row: a list
        // row adds 16dp below its text, which pushes the track too far down.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AccentLeadingIcon(
                icon,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (enabled) 1f else DISABLED_ALPHA,
                ),
            )
            Spacer(Modifier.width(16.dp))
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 24.sp),
                color = MaterialTheme.colorScheme.onSurface.copy(
                    alpha = if (enabled) 1f else DISABLED_ALPHA,
                ),
                modifier = Modifier.weight(1f),
            )
            if (!stackValue) {
                Spacer(Modifier.width(16.dp))
                StackedValue(shownLabel, enabled)
            }
        }
        // An enlarged system font moves the value under the title, as in [SettingRow].
        if (stackValue) {
            StackedValue(
                shownLabel,
                enabled,
                modifier = Modifier.padding(start = RowTextStart, top = 2.dp),
            )
        }
        if (subtitle.isNotBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = if (enabled) 1f else DISABLED_ALPHA,
                ),
                modifier = Modifier.padding(start = RowTextStart, end = 16.dp, top = 2.dp),
            )
        }
        // Stock track and thumb without the stop dot, tick dots, and the gap
        // around the thumb: a continuous bar reads cleaner inside a list row.
        val interactionSource = rememberSliderInteraction(draft)
        val sliderState = rememberSliderState(
            value = shownValue,
            steps = steps,
            trackRange = valueRange,
        )
        // Follow the draft while dragging and the setting when it
        // changes from elsewhere, such as a restored backup.
        LaunchedEffect(shownValue) {
            if (sliderState.value != shownValue) {
                sliderState.value = shownValue
            }
        }
        Slider(
            state = sliderState,
            onValueChange = { draft.moveTo(it) },
            onValueChangeFinished = {
                draft.finish(value, onValueCommit)
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                // Title and value are separate text stops; bind both
                // to the control so its announcement is complete.
                .semantics {
                    contentDescription = title
                    stateDescription = shownLabel
                },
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
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
        color = MaterialTheme.colorScheme.primary.copy(
            alpha = if (enabled) 1f else DISABLED_ALPHA,
        ),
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
        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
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
    fun Action(button: @Composable (modifier: Modifier) -> Unit) {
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
    tertiaryActionLabel: String? = null,
    onTertiaryAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(40.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
                Text(primaryActionLabel, textAlign = TextAlign.Center)
            }
        }
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(
                onClick = onSecondaryAction,
                ) {
                Text(secondaryActionLabel, textAlign = TextAlign.Center)
            }
        }
        if (tertiaryActionLabel != null && onTertiaryAction != null) {
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(onClick = onTertiaryAction) {
                Text(tertiaryActionLabel, textAlign = TextAlign.Center)
            }
        }
    }
}

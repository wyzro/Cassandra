package com.wyzro.cassandra.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.settings.AppearanceSettings
import com.wyzro.cassandra.core.settings.withAppearance
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.SliderDraft
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.icons.filled.Palette
import com.wyzro.cassandra.ui.icons.filled.Visibility
import com.wyzro.cassandra.ui.rememberSliderDraft
import com.wyzro.cassandra.ui.rememberSliderInteraction
import com.wyzro.cassandra.ui.theme.CustomThemeLimits
import com.wyzro.cassandra.ui.theme.clampedCustomTheme
import com.wyzro.cassandra.ui.theme.contrastingOnColor
import com.wyzro.cassandra.ui.theme.customShapes
import com.wyzro.cassandra.ui.theme.customTypography
import com.wyzro.cassandra.ui.theme.exportCustomTheme
import com.wyzro.cassandra.ui.theme.formatHexColor
import com.wyzro.cassandra.ui.theme.importCustomTheme
import com.wyzro.cassandra.ui.theme.parseHexColor
import com.wyzro.cassandra.ui.theme.withCustomColors
import kotlin.math.roundToInt

private val CustomThemeSwatches = listOf(
    0xFF6750A4, 0xFF0B57D0, 0xFF006A63, 0xFF4A6B00,
    0xFF9C4368, 0xFFB3261E, 0xFF8A5A00, 0xFF37474F,
    0xFFFFFFFF, 0xFFF2F0F7, 0xFF1C1B1F, 0xFF000000,
)

/**
 * Custom theme controls with a live preview on the same page.
 * Color controls write settings immediately. Sliders keep a local
 * draft while dragging so each step does not rewrite the whole
 * settings file; the preview renders the draft tokens live and the
 * value commits when the drag ends. The preview uses the real
 * stock components each control affects.
 */
@Composable
internal fun CustomThemeSection(
    appearance: AppearanceSettings,
    actions: SettingsActions,
) {
    val clipboard = LocalClipboardManager.current
    val copiedMessage = stringResource(R.string.custom_theme_copied)
    val importInvalidMessage =
        stringResource(R.string.custom_theme_import_invalid)
    var showImport by remember { mutableStateOf(false) }

    fun update(transform: (AppearanceSettings) -> AppearanceSettings) {
        actions.updateSettings { settings ->
            settings.withAppearance(transform)
        }
    }

    val radiusDraft = rememberSliderDraft(appearance.customRadiusDp) { value ->
        update { it.copy(customRadiusDp = value) }
    }
    val titleDraft = rememberSliderDraft(
        appearance.customTitleScalePercent,
    ) { value ->
        update { it.copy(customTitleScalePercent = value) }
    }
    val bodyDraft = rememberSliderDraft(
        appearance.customBodyScalePercent,
    ) { value ->
        update { it.copy(customBodyScalePercent = value) }
    }
    val previewAppearance = appearance.copy(
        customRadiusDp = radiusDraft.value ?: appearance.customRadiusDp,
        customTitleScalePercent = titleDraft.value
            ?: appearance.customTitleScalePercent,
        customBodyScalePercent = bodyDraft.value
            ?: appearance.customBodyScalePercent,
    ).clampedCustomTheme()

    Column(modifier = Modifier.fillMaxWidth()) {
        SettingSwitch(
            icon = Icons.Filled.Palette,
            title = stringResource(R.string.custom_theme),
            subtitle = stringResource(R.string.custom_theme_sub),
            checked = appearance.customThemeEnabled,
            onCheckedChange = { checked ->
                update { it.copy(customThemeEnabled = checked) }
            },
        )
        if (!appearance.customThemeEnabled) return@Column

        MaterialTheme(
            colorScheme = MaterialTheme.colorScheme
                .withCustomColors(previewAppearance),
            shapes = customShapes(previewAppearance.customRadiusDp),
            typography = customTypography(
                previewAppearance.customTitleScalePercent,
                previewAppearance.customBodyScalePercent,
            ),
        ) {
            CustomThemePreview(
                onReset = {
                    update {
                        it.copy(
                            customPrimaryArgb = 0,
                            customSurfaceArgb = 0,
                            customTextArgb = 0,
                            customRadiusDp = 16,
                            customTitleScalePercent = 100,
                            customBodyScalePercent = 100,
                        )
                    }
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        CustomThemeColorRow(
            label = stringResource(R.string.custom_theme_primary),
            subtitle = stringResource(R.string.custom_theme_primary_sub),
            argb = appearance.customPrimaryArgb,
            onSelect = { value ->
                update { it.copy(customPrimaryArgb = value) }
            },
        )
        CustomThemeColorRow(
            label = stringResource(R.string.custom_theme_surface),
            subtitle = stringResource(R.string.custom_theme_surface_sub),
            argb = appearance.customSurfaceArgb,
            onSelect = { value ->
                update { it.copy(customSurfaceArgb = value) }
            },
        )
        CustomThemeColorRow(
            label = stringResource(R.string.custom_theme_text),
            subtitle = stringResource(R.string.custom_theme_text_sub),
            argb = appearance.customTextArgb,
            onSelect = { value ->
                update { it.copy(customTextArgb = value) }
            },
        )
        CustomThemeSlider(
            label = stringResource(R.string.custom_theme_radius),
            subtitle = stringResource(R.string.custom_theme_radius_sub),
            value = previewAppearance.customRadiusDp,
            range = CustomThemeLimits.MIN_RADIUS_DP..CustomThemeLimits.MAX_RADIUS_DP,
            valueLabel = "${previewAppearance.customRadiusDp} dp",
            draft = radiusDraft,
            onValueChangeFinished = {
                radiusDraft.finish(appearance.customRadiusDp) { value ->
                    update { it.copy(customRadiusDp = value) }
                }
            },
        )
        RadiusPresets(
            selected = previewAppearance.customRadiusDp,
            onSelect = { value ->
                update { it.copy(customRadiusDp = value) }
            },
        )
        CustomThemeSlider(
            label = stringResource(R.string.custom_theme_title_size),
            value = previewAppearance.customTitleScalePercent,
            range = CustomThemeLimits.MIN_SCALE_PERCENT..CustomThemeLimits.MAX_SCALE_PERCENT,
            valueLabel = "${previewAppearance.customTitleScalePercent}%",
            draft = titleDraft,
            onValueChangeFinished = {
                titleDraft.finish(
                    appearance.customTitleScalePercent,
                ) { value ->
                    update { it.copy(customTitleScalePercent = value) }
                }
            },
        )
        CustomThemeSlider(
            label = stringResource(R.string.custom_theme_body_size),
            value = previewAppearance.customBodyScalePercent,
            range = CustomThemeLimits.MIN_SCALE_PERCENT..CustomThemeLimits.MAX_SCALE_PERCENT,
            valueLabel = "${previewAppearance.customBodyScalePercent}%",
            draft = bodyDraft,
            onValueChangeFinished = {
                bodyDraft.finish(
                    appearance.customBodyScalePercent,
                ) { value ->
                    update { it.copy(customBodyScalePercent = value) }
                }
            },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    clipboard.setText(
                        AnnotatedString(appearance.exportCustomTheme()),
                    )
                    actions.showMessage(copiedMessage)
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.custom_theme_export))
            }
            OutlinedButton(
                onClick = { showImport = true },
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.custom_theme_import))
            }
        }
        TextButton(
            onClick = {
                update {
                    it.copy(
                        customPrimaryArgb = 0,
                        customSurfaceArgb = 0,
                        customTextArgb = 0,
                        customRadiusDp = 16,
                        customTitleScalePercent = 100,
                        customBodyScalePercent = 100,
                    )
                }
            },
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Text(stringResource(R.string.ui_reset))
        }
    }

    if (showImport) {
        var importText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImport = false },
            title = {
                Text(stringResource(R.string.custom_theme_import_title))
            },
            text = {
                OptionTextField(
                    label = stringResource(R.string.custom_theme_import),
                    value = importText,
                    onValueChange = { importText = it },
                    singleLine = false,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val imported = appearance.importCustomTheme(importText)
                        if (imported == null) {
                            actions.showMessage(importInvalidMessage)
                        } else {
                            update { imported }
                            showImport = false
                        }
                    },
                ) {
                    Text(stringResource(R.string.custom_theme_import))
                }
            },
            dismissButton = {
                TextButton(onClick = { showImport = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CustomThemePreview(onReset: () -> Unit) {
    // A clear card boundary: everything inside reacts to the draft
    // tokens, everything outside is the real settings page.
    OutlinedCard(
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Visibility,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.custom_theme_preview),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        stringResource(R.string.custom_theme_preview_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = onReset,
                    contentPadding = ButtonDefaults.ContentPadding,
                    modifier = Modifier.height(36.dp),
                ) {
                    Text(stringResource(R.string.ui_reset))
                }
            }
            Column(
                modifier = Modifier.clearAndSetSemantics {},
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                StockSearchField(
                    value = "",
                    onValueChange = {},
                    placeholder = stringResource(
                        R.string.custom_theme_preview_search,
                    ),
                    leadingIcon = {
                        Icon(Icons.Filled.Search, contentDescription = null)
                    },
                    readOnly = true,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = true,
                        onClick = {},
                        label = {
                            Text(
                                stringResource(
                                    R.string.custom_theme_preview_chip,
                                ),
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Filled.Check, contentDescription = null)
                        },
                    )
                    FilterChip(
                        selected = false,
                        onClick = {},
                        label = {
                            Text(
                                stringResource(
                                    R.string.custom_theme_preview_chip_music,
                                ),
                            )
                        },
                    )
                    FilterChip(
                        selected = false,
                        onClick = {},
                        label = {
                            Text(
                                stringResource(
                                    R.string.custom_theme_preview_chip_sound,
                                ),
                            )
                        },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(width = 88.dp, height = 50.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.PlayArrow,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.custom_theme_preview_title),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.custom_theme_preview_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val segments = listOf(
                        R.string.custom_theme_preview_video,
                        R.string.custom_theme_preview_audio,
                        R.string.subtitles,
                    )
                    segments.forEachIndexed { index, label ->
                        SegmentedButton(
                            selected = index == 0,
                            onClick = {},
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = segments.size,
                            ),
                        ) {
                            Text(stringResource(label))
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.custom_theme_preview_wifi),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            stringResource(
                                R.string.custom_theme_preview_wifi_sub,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(checked = true, onCheckedChange = null)
                }
                Slider(
                    value = 0.6f,
                    onValueChange = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(36.dp),
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            stringResource(R.string.custom_theme_preview_dialog),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(
                                R.string.custom_theme_preview_dialog_body,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(onClick = {}) {
                                Text(stringResource(R.string.cancel))
                            }
                            TextButton(onClick = {}) {
                                Text(
                                    stringResource(
                                        R.string.custom_theme_preview_button,
                                    ),
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {},
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            stringResource(
                                R.string.custom_theme_preview_customize,
                            ),
                        )
                    }
                    Button(onClick = {}, modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.custom_theme_preview_button),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun CustomThemeColorRow(
    label: String,
    subtitle: String? = null,
    argb: Long,
    onSelect: (Long) -> Unit,
) {
    var hexText by remember(argb) {
        mutableStateOf(if (argb == 0L) "" else formatHexColor(argb))
    }
    var hexInvalid by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyRow(
            modifier = Modifier.selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(CustomThemeSwatches) { swatch ->
                val selected = swatch == argb
                val swatchLabel = "$label ${formatHexColor(swatch)}"
                // The outer box is the radio button: a 48dp target that
                // announces the color and selected state together. The
                // visible swatch stays 40dp inside it.
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.small)
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                        ) { onSelect(swatch) }
                        .semantics { contentDescription = swatchLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(Color(swatch))
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = MaterialTheme.shapes.small,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = contrastingOnColor(Color(swatch)),
                            )
                        }
                    }
                }
            }
        }
        OptionTextField(
            label = label,
            value = hexText,
            onValueChange = { value ->
                hexText = value
                val parsed = parseHexColor(value)
                hexInvalid = value.isNotBlank() && parsed == null
                if (parsed != null) onSelect(parsed)
                if (value.isBlank()) onSelect(0)
            },
            placeholder = stringResource(R.string.custom_theme_hex_hint),
            isError = hexInvalid,
            supportingText = if (hexInvalid) {
                stringResource(R.string.custom_theme_hex_invalid)
            } else {
                ""
            },
        )
    }
}

@Composable
private fun CustomThemeSlider(
    label: String,
    subtitle: String? = null,
    value: Int,
    range: IntRange,
    valueLabel: String,
    draft: SliderDraft<Int>,
    onValueChangeFinished: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                valueLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { raw ->
                val rounded = raw.roundToInt()
                if (rounded != value) draft.moveTo(rounded)
            },
            onValueChangeFinished = onValueChangeFinished,
            interactionSource = rememberSliderInteraction(draft),
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first - 1).coerceAtLeast(0),
        )
    }
}

@Composable
private fun RadiusPresets(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(4, 8, 12, 16, 24).forEach { preset ->
            val isSelected = preset == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(MaterialTheme.shapes.medium)
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                    )
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = MaterialTheme.shapes.medium,
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                    ) { onSelect(preset) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = RoundedCornerShape(preset.dp),
                        ),
                )
                Text(
                    "$preset dp",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

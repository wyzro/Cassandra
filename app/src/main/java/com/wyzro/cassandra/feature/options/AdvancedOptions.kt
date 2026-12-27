package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ElevatedFilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.StockSearchField

/**
 * Flat section header for a group of advanced fields. Groups are shown
 * directly; the category chips and search above them do the narrowing,
 * so there is no accordion to open first.
 */
@Composable
internal fun AdvancedGroup(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    visible: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!visible) return
    Column {
        SectionTitle(title)
        Column(
            modifier = Modifier.padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
        }
    }
}

/**
 * Search-first advanced options: options changed from their stock
 * value are listed first with a reset, category chips narrow the flat
 * field list, and search matches plain labels and technical flags.
 */
@Composable
internal fun AdvancedOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    whenContent: (@Composable () -> Unit)? = null,
    accountContent: (@Composable () -> Unit)? = null,
    exactFormatContent: (@Composable () -> Unit)? = null,
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<AdvancedCategory?>(null) }
    val labels = advancedFields.associateWith { stringResource(it.labelRes) }
    val needle = query.trim().lowercase()
    val activeFields = advancedFields.filter { it.isActive(options) }
    val matchingFields = if (needle.isBlank()) {
        emptyList()
    } else {
        advancedFields.filter { field ->
            labels.getValue(field).lowercase().contains(needle) ||
                field.flag.lowercase().contains(needle)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StockSearchField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = stringResource(R.string.adv_search_options),
            leadingIcon = {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = null,
                )
            },
        )

        if (needle.isNotBlank()) {
            if (matchingFields.isEmpty()) {
                Text(
                    stringResource(R.string.settings_no_results, query.trim()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            matchingFields.forEach { field ->
                AdvancedFieldRow(
                    field = field,
                    label = labels.getValue(field),
                    options = options,
                    onOptionsChange = onOptionsChange,
                    onOpenCategory = {
                        category = field.category
                        query = ""
                    },
                )
            }
            return@Column
        }

        if (activeFields.isNotEmpty() && category == null) {
            SectionTitle(
                stringResource(R.string.adv_active_count, activeFields.size),
            )
            activeFields.forEach { field ->
                AdvancedFieldRow(
                    field = field,
                    label = labels.getValue(field),
                    options = options,
                    onOptionsChange = onOptionsChange,
                    onOpenCategory = { category = field.category },
                )
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
        ) {
            item {
                AdvancedCategoryChip(
                    label = stringResource(R.string.adv_category_all),
                    selected = category == null,
                    onClick = { category = null },
                )
            }
            items(AdvancedCategory.entries) { entry ->
                AdvancedCategoryChip(
                    label = stringResource(entry.labelRes),
                    selected = category == entry,
                    onClick = { category = entry },
                )
            }
        }

        if (whenContent != null && category == null) {
            SectionTitle(stringResource(R.string.preview_when))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                whenContent()
            }
        }
        if (accountContent != null && category == null) {
            accountContent()
        }

        AdvancedFormatSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == null || category == AdvancedCategory.FORMAT,
            expanded = true,
            onToggle = {},
            exactFormatContent = exactFormatContent,
        )
        AdvancedPlaylistSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == null || category == AdvancedCategory.PLAYLIST,
            expanded = true,
            onToggle = {},
        )
        AdvancedSubtitlesSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == null || category == AdvancedCategory.METADATA,
            expanded = true,
            onToggle = {},
        )
        AdvancedEditingSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == null || category == AdvancedCategory.EDITING,
            expanded = true,
            onToggle = {},
        )
        AdvancedSponsorBlockSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == null || category == AdvancedCategory.SPONSORBLOCK,
            expanded = true,
            onToggle = {},
        )
        AdvancedFilesSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == null || category == AdvancedCategory.FILE,
            expanded = true,
            onToggle = {},
        )
        AdvancedNetworkSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == null || category == AdvancedCategory.NETWORK,
            expanded = true,
            onToggle = {},
        )
        AdvancedExtractorSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == null || category == AdvancedCategory.EXTRACTOR,
            expanded = true,
            onToggle = {},
        )
        AdvancedCustomSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == null || category == AdvancedCategory.CUSTOM,
            expanded = true,
            onToggle = {},
        )
    }
}

@Composable
private fun AdvancedCategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ElevatedFilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, maxLines = 1) },
        colors = FilterChipDefaults.elevatedFilterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            labelColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

@Composable
private fun AdvancedFieldRow(
    field: AdvancedField,
    label: String,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    onOpenCategory: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(label) },
        supportingContent = {
            Text(
                field.summary(options),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = {
            if (field.isActive(options)) {
                TextButton(
                    onClick = { onOptionsChange(field.reset(options)) },
                ) {
                    Text(stringResource(R.string.ui_reset))
                }
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable { onOpenCategory() },
    )
}

@Composable
internal fun SwitchOption(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = if (subtitle.isBlank()) {
            null
        } else {
            { Text(subtitle) }
        },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.clickable(enabled = enabled, role = Role.Switch) {
            onCheckedChange(!checked)
        },
    )
}

@Composable
internal fun NumberField(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    OptionTextField(
        label = label,
        value = value.toString(),
        onValueChange = { onValueChange(it.filter { char -> char.isDigit() }.toIntOrNull() ?: 0) },
        modifier = modifier,
        keyboardType = KeyboardType.Number,
    )
}

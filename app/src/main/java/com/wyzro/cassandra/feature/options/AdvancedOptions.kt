package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.ui.AccentLeadingIcon
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.FeatureInfo
import com.wyzro.cassandra.ui.FeatureInfoButton
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.PredictiveBack
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.icons.filled.Bolt
import com.wyzro.cassandra.ui.icons.filled.FolderOpen
import com.wyzro.cassandra.ui.icons.filled.Link
import com.wyzro.cassandra.ui.icons.filled.Movie
import com.wyzro.cassandra.ui.icons.filled.Subtitles
import com.wyzro.cassandra.ui.icons.filled.Terminal
import com.wyzro.cassandra.ui.icons.filled.ViewAgenda
import com.wyzro.cassandra.ui.icons.filled.Wifi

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
    var query by rememberSaveable { mutableStateOf("") }
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val category = AdvancedCategory.entries.firstOrNull { it.name == categoryName }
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
        if (category == null) StockSearchField(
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
                        categoryName = field.category.name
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
                    onOpenCategory = { categoryName = field.category.name },
                )
            }
        }

        if (category == null) {
            AdvancedCategory.entries.forEach { entry ->
                val activeCount = activeFields.count { it.category == entry }
                SettingRow(
                    icon = advancedCategoryIcon(entry),
                    title = stringResource(entry.labelRes),
                    value = if (activeCount > 0) activeCount.toString() else "",
                    onClick = { categoryName = entry.name },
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

    }
    if (category != null) {
        PredictiveBack { categoryName = null }
        Dialog(
            onDismissRequest = { categoryName = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    PageTopBar(
                        title = stringResource(category.labelRes),
                        subtitle = stringResource(R.string.preview_advanced),
                        navigationIcon = {
                            IconButton(onClick = { categoryName = null }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.ui_back),
                                )
                            }
                        },
                    )
                },
            ) { padding ->
                AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = layout.pagePadding, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
        AdvancedFormatSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == AdvancedCategory.FORMAT,
            expanded = true,
            onToggle = {},
            exactFormatContent = exactFormatContent,
        )
        AdvancedPlaylistSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == AdvancedCategory.PLAYLIST,
            expanded = true,
            onToggle = {},
        )
        AdvancedSubtitlesSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == AdvancedCategory.METADATA,
            expanded = true,
            onToggle = {},
        )
        AdvancedEditingSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == AdvancedCategory.EDITING,
            expanded = true,
            onToggle = {},
        )
        AdvancedSponsorBlockSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == AdvancedCategory.SPONSORBLOCK,
            expanded = true,
            onToggle = {},
        )
        AdvancedFilesSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == AdvancedCategory.FILE,
            expanded = true,
            onToggle = {},
        )
        AdvancedNetworkSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == AdvancedCategory.NETWORK,
            expanded = true,
            onToggle = {},
        )
        AdvancedExtractorSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == AdvancedCategory.EXTRACTOR,
            expanded = true,
            onToggle = {},
        )
        AdvancedCustomSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = category == AdvancedCategory.CUSTOM,
            expanded = true,
            onToggle = {},
        )
                    }
                }
            }
        }
    }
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
        headlineContent = {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 24.sp),
            )
        },
        leadingContent = { AccentLeadingIcon(advancedCategoryIcon(field.category)) },
        supportingContent = {
            Text(
                field.summary(options),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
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
        modifier = Modifier.heightIn(min = 72.dp).clickable { onOpenCategory() },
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
    info: FeatureInfo? = null,
) {
    ListItem(
        headlineContent = {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 24.sp),
            )
        },
        supportingContent = if (subtitle.isBlank()) {
            null
        } else {
            {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
                )
            }
        },
        trailingContent = {
            Row {
                if (info != null) FeatureInfoButton(info)
                Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = modifier.heightIn(min = 72.dp).clickable(enabled = enabled, role = Role.Switch) {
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

private fun advancedCategoryIcon(category: AdvancedCategory) = when (category) {
    AdvancedCategory.FORMAT -> Icons.Filled.Movie
    AdvancedCategory.PLAYLIST -> Icons.Filled.ViewAgenda
    AdvancedCategory.METADATA -> Icons.Filled.Subtitles
    AdvancedCategory.EDITING -> Icons.Filled.Edit
    AdvancedCategory.SPONSORBLOCK -> Icons.Filled.Bolt
    AdvancedCategory.FILE -> Icons.Filled.FolderOpen
    AdvancedCategory.NETWORK -> Icons.Filled.Wifi
    AdvancedCategory.EXTRACTOR -> Icons.Filled.Link
    AdvancedCategory.CUSTOM -> Icons.Filled.Terminal
}

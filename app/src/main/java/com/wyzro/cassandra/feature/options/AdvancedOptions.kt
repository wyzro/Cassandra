package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.res.stringResource
import com.wyzro.cassandra.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.StockSearchField
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role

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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .padding(horizontal = 0.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier.padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
internal fun AdvancedOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    whenContent: (@Composable () -> Unit)? = null,
    accountContent: (@Composable () -> Unit)? = null,
    exactFormatContent: (@Composable () -> Unit)? = null,
) {
    var openGroup by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    fun matches(keywords: String): Boolean {
        val needle = query.trim().lowercase()
        return needle.isBlank() || keywords.lowercase().contains(needle)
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
        if (whenContent != null) {
            AdvancedGroup(
                title = stringResource(R.string.preview_when),
                expanded = query.isNotBlank() || openGroup == "preview_when",
                onToggle = {
                openGroup = if (openGroup == "preview_when") null else "preview_when"
            },
            ) {
                whenContent()
            }
        }
        if (accountContent != null) {
            accountContent()
        }
        AdvancedFormatSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches(
                "format sort merge remux recode audio streams video streams free check hls keep video",
            ),
            expanded = query.isNotBlank() || openGroup == "ui_format_and_processing",
            onToggle = {
                openGroup = if (openGroup == "ui_format_and_processing") null else "ui_format_and_processing"
            },
            exactFormatContent = exactFormatContent,
        )
        AdvancedPlaylistSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches(
                "playlist reverse random items max date views title filter break errors lazy archive selection",
            ),
            expanded = query.isNotBlank() || openGroup == "adv_playlist",
            onToggle = {
                openGroup = if (openGroup == "adv_playlist") null else "adv_playlist"
            },
        )
        AdvancedSubtitlesSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches(
                "subtitle caption metadata thumbnail description info json comments link convert " +
                    "fixup watched parse replace embed music lyrics artist album cover title",
            ),
            expanded = query.isNotBlank() || openGroup == "ui_subtitles_and_metadata",
            onToggle = {
                openGroup = if (openGroup == "ui_subtitles_and_metadata") null else "ui_subtitles_and_metadata"
            },
        )
        AdvancedEditingSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches(
                "editing crop aspect trim range cut burn subtitle dearrow sponsorblock preview segment keyframe",
            ),
            expanded = query.isNotBlank() || openGroup == "edit_section",
            onToggle = {
                openGroup = if (openGroup == "edit_section") null else "edit_section"
            },
        )
        AdvancedSponsorBlockSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches(
                "sponsorblock chapter split remove",
            ),
            expanded = query.isNotBlank() || openGroup == "ui_sponsorblock_clips_and_chapters",
            onToggle = {
                openGroup = if (openGroup == "ui_sponsorblock_clips_and_chapters") {
                    null
                } else {
                    "ui_sponsorblock_clips_and_chapters"
                }
            },
        )
        AdvancedFilesSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches(
                "file filename template restrict trim archive overwrite " +
                    "resume windows mtime fragments size playlist metafiles",
            ),
            expanded = query.isNotBlank() || openGroup == "ui_files",
            onToggle = {
                openGroup = if (openGroup == "ui_files") null else "ui_files"
            },
        )
        AdvancedNetworkSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches(
                "network aria2c fragment rate proxy ipv4 ipv6 timeout " +
                    "retries sleep chunk certificate source address extractor file access",
            ),
            expanded = query.isNotBlank() || openGroup == "ui_network_and_downloader",
            onToggle = {
                openGroup = if (openGroup == "ui_network_and_downloader") null else "ui_network_and_downloader"
            },
        )
        AdvancedExtractorSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches(
                "extractor match filter po token javascript impersonate user agent referer header geo age live wait",
            ),
            expanded = query.isNotBlank() || openGroup == "ui_extractor_and_request",
            onToggle = {
                openGroup = if (openGroup == "ui_extractor_and_request") null else "ui_extractor_and_request"
            },
        )
        AdvancedCustomSection(
            options = options,
            onOptionsChange = onOptionsChange,
            visible = matches(
                "custom arguments command yt-dlp",
            ),
            expanded = query.isNotBlank() || openGroup == "ui_custom_arguments",
            onToggle = {
                openGroup = if (openGroup == "ui_custom_arguments") null else "ui_custom_arguments"
            },
        )
    }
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

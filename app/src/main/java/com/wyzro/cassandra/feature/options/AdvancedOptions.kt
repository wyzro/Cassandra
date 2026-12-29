package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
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
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.ui.AccentLeadingIcon
import com.wyzro.cassandra.ui.ConfigFieldMeta
import com.wyzro.cassandra.ui.ConfigPopup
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
 * Search-first advanced options menu. The menu itself is a standalone
 * submenu; editing one category happens in a controlled popup with a
 * local draft, or inline when the caller already owns a popup.
 */
@Composable
internal fun AdvancedOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    whenContent: (@Composable () -> Unit)? = null,
    accountContent: (@Composable () -> Unit)? = null,
    exactFormatContent: (@Composable () -> Unit)? = null,
    defaultOptions: DownloadOptions = DownloadOptions(),
    onSaveOptions: (DownloadOptions) -> Unit = onOptionsChange,
    inlineCategory: Boolean = false,
    controlledCategoryName: String? = null,
    onCategoryNameChange: ((String?) -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var internalCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val categoryName = if (onCategoryNameChange != null) {
        controlledCategoryName
    } else {
        internalCategoryName
    }
    fun setCategoryName(value: String?) {
        if (onCategoryNameChange != null) {
            onCategoryNameChange(value)
        } else {
            internalCategoryName = value
        }
    }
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

    if (category != null && inlineCategory) {
        AdvancedCategoryEditor(
            category = category,
            options = options,
            defaultOptions = defaultOptions,
            exactFormatContent = exactFormatContent,
            onCancel = { setCategoryName(null) },
            onSave = { saved ->
                onSaveOptions(saved)
                setCategoryName(null)
            },
        )
        return
    }

    if (category != null && !inlineCategory) {
        AdvancedCategoryPage(
            category = category,
            options = options,
            defaultOptions = defaultOptions,
            exactFormatContent = exactFormatContent,
            standalone = false,
            onBack = { setCategoryName(null) },
            onSaveOptions = onSaveOptions,
        )
        return
    }

    DownloadOptionsDefaultScope(
        defaults = defaultOptions,
        current = options,
        onCurrentChange = onSaveOptions,
    ) {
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
                        defaultOptions = defaultOptions,
                        onOptionsChange = onSaveOptions,
                        onOpenCategory = {
                            setCategoryName(field.category.name)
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
                        defaultOptions = defaultOptions,
                        onOptionsChange = onSaveOptions,
                        onOpenCategory = { setCategoryName(field.category.name) },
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
                        onClick = { setCategoryName(entry.name) },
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
    }
}

/** One bounded config group inside a category page. */
internal class AdvancedConfigGroup(
    val titleRes: Int,
    val fieldLabels: Set<Int>,
)

internal fun advancedConfigGroups(
    category: AdvancedCategory,
): List<AdvancedConfigGroup> = when (category) {
    AdvancedCategory.FORMAT -> listOf(
        AdvancedConfigGroup(
            R.string.adv_group_format_selection,
            setOf(R.string.ui_format_selector, R.string.ui_format_sort),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_container,
            setOf(
                R.string.ui_merge_container,
                R.string.ui_remux_to,
                R.string.ui_recode_video_to,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_streams,
            setOf(
                R.string.ui_multiple_audio_streams,
                R.string.adv_video_multistreams,
                R.string.adv_prefer_free,
                R.string.adv_format_sort_force,
                R.string.adv_check_formats,
                R.string.adv_keep_video,
                R.string.adv_hls_mpegts,
            ),
        ),
    )
    AdvancedCategory.PLAYLIST -> listOf(
        AdvancedConfigGroup(
            R.string.adv_group_playlist_order,
            setOf(
                R.string.adv_playlist_reverse,
                R.string.adv_playlist_random,
                R.string.adv_playlist_items,
                R.string.adv_max_downloads,
                R.string.adv_skip_after_errors,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_playlist_filters,
            setOf(
                R.string.adv_date_after,
                R.string.adv_date_before,
                R.string.adv_min_views,
                R.string.adv_max_views,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_playlist_matching,
            setOf(
                R.string.adv_match_title,
                R.string.adv_reject_title,
                R.string.adv_break_on_filter,
                R.string.adv_lazy_playlist,
                R.string.adv_break_on_existing,
            ),
        ),
    )
    AdvancedCategory.METADATA -> listOf(
        AdvancedConfigGroup(
            R.string.adv_group_subtitles,
            setOf(
                R.string.music_lyrics,
                R.string.music_album,
                R.string.music_cover_url,
                R.string.download_subtitles,
                R.string.ui_download_automatic_captions,
                R.string.ui_embed_subtitles,
                R.string.ui_subtitle_languages,
                R.string.ui_subtitle_format,
                R.string.ui_convert_subtitles,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_embedded,
            setOf(
                R.string.ui_embed_metadata,
                R.string.ui_embed_thumbnail,
                R.string.ui_embed_chapters,
                R.string.ui_save_thumbnail_file,
                R.string.ui_save_description,
                R.string.ui_save_info_json,
                R.string.adv_write_comments,
                R.string.adv_embed_info_json,
                R.string.adv_write_playlist_metafiles,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_metadata_rules,
            setOf(
                R.string.adv_link_file,
                R.string.adv_convert_thumbnails,
                R.string.adv_fixup,
                R.string.adv_mark_watched,
                R.string.adv_parse_metadata,
                R.string.adv_replace_metadata_fields,
                R.string.adv_replace_metadata_regex,
                R.string.adv_replace_metadata_with,
            ),
        ),
    )
    AdvancedCategory.EDITING -> listOf(
        AdvancedConfigGroup(
            R.string.adv_group_crop_trim,
            setOf(
                R.string.edit_crop,
                R.string.edit_trim_ranges,
                R.string.ui_force_keyframes_at_cuts,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_editing_extras,
            setOf(
                R.string.edit_burn_subtitles,
                R.string.edit_preview_segments,
                R.string.edit_dearrow,
            ),
        ),
    )
    AdvancedCategory.SPONSORBLOCK -> listOf(
        AdvancedConfigGroup(
            R.string.adv_group_sponsorblock,
            setOf(
                R.string.ui_sponsorblock,
                R.string.ui_sponsorblock_categories,
                R.string.ui_sponsorblock_api,
                R.string.adv_sponsorblock_chapter_title,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_chapters,
            setOf(
                R.string.ui_split_by_chapters,
                R.string.ui_remove_chapters,
            ),
        ),
    )
    AdvancedCategory.FILE -> listOf(
        AdvancedConfigGroup(
            R.string.adv_group_filenames,
            setOf(
                R.string.ui_filename_template,
                R.string.ui_restrict_filenames_to_ascii,
                R.string.ui_trim_filename_length,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_file_handling,
            setOf(
                R.string.ui_use_download_archive,
                R.string.ui_do_not_overwrite_files,
                R.string.ui_resume_partial_files,
                R.string.adv_force_overwrites,
                R.string.adv_windows_filenames,
                R.string.adv_no_mtime,
                R.string.adv_keep_fragments,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_file_size,
            setOf(
                R.string.adv_min_file_size,
                R.string.adv_max_file_size,
            ),
        ),
    )
    AdvancedCategory.NETWORK -> listOf(
        AdvancedConfigGroup(
            R.string.adv_group_downloader,
            setOf(
                R.string.ui_use_aria2c,
                R.string.ui_aria2c_connections,
                R.string.ui_concurrent_fragments,
                R.string.ui_rate_limit,
                R.string.ui_throttled_rate,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_connection,
            setOf(
                R.string.ui_proxy,
                R.string.ui_force_ipv4,
                R.string.ui_force_ipv6,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_retries,
            setOf(
                R.string.ui_socket_timeout,
                R.string.ui_retries,
                R.string.ui_fragment_retries,
                R.string.ui_sleep_requests,
                R.string.ui_sleep_interval,
                R.string.ui_max_sleep,
                R.string.adv_extractor_retries,
                R.string.adv_file_access_retries,
                R.string.adv_retry_sleep,
                R.string.adv_http_chunk_size,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_connection_safety,
            setOf(
                R.string.adv_source_address,
                R.string.adv_abort_unavailable_fragments,
                R.string.adv_no_check_certificates,
            ),
        ),
    )
    AdvancedCategory.EXTRACTOR -> listOf(
        AdvancedConfigGroup(
            R.string.adv_group_filters,
            setOf(
                R.string.ui_match_filters,
                R.string.ui_break_match_filters,
                R.string.ui_extractor_arguments,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_access,
            setOf(
                R.string.ui_po_token,
                R.string.ui_javascript_runtime,
                R.string.ui_tls_impersonation_target,
            ),
        ),
        AdvancedConfigGroup(
            R.string.adv_group_request,
            setOf(
                R.string.ui_user_agent,
                R.string.ui_referer,
                R.string.ui_http_headers,
                R.string.ui_geo_bypass_country,
                R.string.ui_age_limit,
                R.string.ui_live_from_start,
                R.string.ui_wait_for_video_seconds,
            ),
        ),
    )
    AdvancedCategory.CUSTOM -> listOf(
        AdvancedConfigGroup(
            R.string.ui_custom_arguments,
            setOf(
                R.string.ui_additional_yt_dlp_arguments,
                R.string.ui_custom_command_arguments,
            ),
        ),
    )
}

internal fun advancedGroupFields(
    category: AdvancedCategory,
    group: AdvancedConfigGroup,
): List<AdvancedField> = advancedFields.filter {
    it.category == category && it.labelRes in group.fieldLabels
}

/**
 * One advanced category as its own page: a short list of bounded
 * config groups. Editing a group opens the controlled popup form;
 * the category itself is never a drawer or sheet.
 */
@Composable
internal fun AdvancedCategoryPage(
    category: AdvancedCategory,
    options: DownloadOptions,
    defaultOptions: DownloadOptions,
    exactFormatContent: (@Composable () -> Unit)? = null,
    standalone: Boolean = true,
    onBack: () -> Unit,
    onSaveOptions: (DownloadOptions) -> Unit,
) {
    var groupIndex by rememberSaveable(category) { mutableStateOf(-1) }
    val groups = advancedConfigGroups(category)
    PredictiveBack(enabled = groupIndex < 0) { onBack() }
    val content: @Composable (Modifier, androidx.compose.ui.unit.Dp) -> Unit =
        { modifier, horizontalPadding ->
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = horizontalPadding, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!standalone) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.ui_back),
                        )
                    }
                    Text(
                        stringResource(category.labelRes),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
            }
            Text(
                stringResource(
                    R.string.config_modified_count,
                    modifiedFieldCount(
                        configFieldsFor(category),
                        defaultOptions,
                        options,
                    ),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
            )
            groups.forEachIndexed { index, group ->
                val fields = advancedGroupFields(category, group)
                val modified = modifiedFieldCount(fields, defaultOptions, options)
                SettingRow(
                    icon = advancedCategoryIcon(category),
                    title = stringResource(group.titleRes),
                    subtitle = buildString {
                        append(
                            fields.take(3).joinToString(", ") {
                                stringResource(it.labelRes)
                            },
                        )
                        if (fields.size > 3) {
                            append(" · +")
                            append(fields.size - 3)
                        }
                    },
                    value = if (modified > 0) modified.toString() else "",
                    onClick = { groupIndex = index },
                )
            }
        }
    }
    if (standalone) {
        Scaffold(
            topBar = {
                PageTopBar(
                    title = stringResource(category.labelRes),
                    subtitle = stringResource(R.string.preview_advanced),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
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
                content(Modifier, layout.pagePadding)
            }
        }
    } else {
        content(Modifier, 0.dp)
    }
    if (groupIndex in groups.indices) {
        AdvancedGroupPopup(
            category = category,
            group = groups[groupIndex],
            groupIndex = groupIndex,
            options = options,
            defaultOptions = defaultOptions,
            exactFormatContent = exactFormatContent,
            onCancel = { groupIndex = -1 },
            onSave = { saved ->
                onSaveOptions(saved)
                groupIndex = -1
            },
        )
    }
}

@Composable
private fun AdvancedGroupPopup(
    category: AdvancedCategory,
    group: AdvancedConfigGroup,
    groupIndex: Int,
    options: DownloadOptions,
    defaultOptions: DownloadOptions,
    exactFormatContent: (@Composable () -> Unit)?,
    onCancel: () -> Unit,
    onSave: (DownloadOptions) -> Unit,
) {
    // Keyed by the baseline options and reset on close, so a
    // discarded draft cannot resurrect on the next open and a
    // baseline changed elsewhere is never shown stale.
    var draft by rememberSaveable(
        category,
        groupIndex,
        options,
        stateSaver = DownloadOptionsSaver,
    ) { mutableStateOf(options) }
    val fields = advancedGroupFields(category, group)
    ConfigPopup(
        title = stringResource(group.titleRes),
        subtitle = stringResource(category.labelRes),
        dirty = draft != options,
        modifiedCount = modifiedFieldCount(fields, defaultOptions, draft),
        validationError = validateFullOptions(draft, options),
        onReset = { draft = resetFields(fields, defaultOptions, draft) },
        onCancel = {
            draft = options
            onCancel()
        },
        onSave = {
            val saved = draft
            draft = options
            onSave(saved)
        },
    ) {
        AdvancedCategoryFields(
            category = category,
            group = groupIndex,
            options = draft,
            defaultOptions = defaultOptions,
            onOptionsChange = { draft = it },
            exactFormatContent = exactFormatContent,
        )
    }
}

@Composable
private fun AdvancedCategoryEditor(
    category: AdvancedCategory,
    options: DownloadOptions,
    defaultOptions: DownloadOptions,
    exactFormatContent: (@Composable () -> Unit)?,
    onCancel: () -> Unit,
    onSave: (DownloadOptions) -> Unit,
) {
    var draft by rememberSaveable(
        category,
        options,
        stateSaver = DownloadOptionsSaver,
    ) { mutableStateOf(options) }
    val fields = configFieldsFor(category)
    val validationError = validateFullOptions(draft, options)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            stringResource(category.labelRes),
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            stringResource(
                R.string.config_modified_count,
                modifiedFieldCount(fields, defaultOptions, draft),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AdvancedCategoryFields(
            category = category,
            options = draft,
            defaultOptions = defaultOptions,
            onOptionsChange = { draft = it },
            exactFormatContent = exactFormatContent,
        )
        if (validationError != null) {
            Text(
                validationError,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(
                onClick = { draft = resetFields(fields, defaultOptions, draft) },
            ) {
                Text(stringResource(R.string.config_reset_group))
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    draft = options
                    onCancel()
                },
            ) {
                Text(stringResource(R.string.cancel))
            }
            Button(
                onClick = {
                    val saved = draft
                    draft = options
                    onSave(saved)
                },
                enabled = validationError == null,
            ) {
                Text(stringResource(R.string.ui_save))
            }
        }
    }
}

@Composable
private fun AdvancedCategoryFields(
    category: AdvancedCategory,
    group: Int = -1,
    options: DownloadOptions,
    defaultOptions: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    exactFormatContent: (@Composable () -> Unit)?,
) {
    DownloadOptionsDefaultScope(
        defaults = defaultOptions,
        current = options,
        onCurrentChange = onOptionsChange,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AdvancedFormatSection(
                group = group,
                options = options,
                onOptionsChange = onOptionsChange,
                visible = category == AdvancedCategory.FORMAT,
                expanded = true,
                onToggle = {},
                exactFormatContent = exactFormatContent,
            )
            AdvancedPlaylistSection(
                group = group,
                options = options,
                onOptionsChange = onOptionsChange,
                visible = category == AdvancedCategory.PLAYLIST,
                expanded = true,
                onToggle = {},
            )
            AdvancedSubtitlesSection(
                group = group,
                options = options,
                onOptionsChange = onOptionsChange,
                visible = category == AdvancedCategory.METADATA,
                expanded = true,
                onToggle = {},
            )
            AdvancedEditingSection(
                group = group,
                options = options,
                onOptionsChange = onOptionsChange,
                visible = category == AdvancedCategory.EDITING,
                expanded = true,
                onToggle = {},
            )
            AdvancedSponsorBlockSection(
                group = group,
                options = options,
                onOptionsChange = onOptionsChange,
                visible = category == AdvancedCategory.SPONSORBLOCK,
                expanded = true,
                onToggle = {},
            )
            AdvancedFilesSection(
                group = group,
                options = options,
                onOptionsChange = onOptionsChange,
                visible = category == AdvancedCategory.FILE,
                expanded = true,
                onToggle = {},
            )
            AdvancedNetworkSection(
                group = group,
                options = options,
                onOptionsChange = onOptionsChange,
                visible = category == AdvancedCategory.NETWORK,
                expanded = true,
                onToggle = {},
            )
            AdvancedExtractorSection(
                group = group,
                options = options,
                onOptionsChange = onOptionsChange,
                visible = category == AdvancedCategory.EXTRACTOR,
                expanded = true,
                onToggle = {},
            )
            AdvancedCustomSection(
                group = group,
                options = options,
                onOptionsChange = onOptionsChange,
                visible = category == AdvancedCategory.CUSTOM,
                expanded = true,
                onToggle = {},
            )
        }
    }
}

@Composable
private fun AdvancedFieldRow(
    field: AdvancedField,
    label: String,
    options: DownloadOptions,
    defaultOptions: DownloadOptions,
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
            if (field.value(options) != field.value(defaultOptions)) {
                TextButton(
                    onClick = { onOptionsChange(field.copyFrom(defaultOptions, options)) },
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
    Column(modifier = modifier) {
        ListItem(
            headlineContent = {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 17.sp,
                        lineHeight = 24.sp,
                    ),
                )
            },
            supportingContent = if (subtitle.isBlank()) {
                null
            } else {
                {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                        ),
                    )
                }
            },
            trailingContent = {
                Row {
                    if (info != null) FeatureInfoButton(info)
                    Switch(
                        checked = checked,
                        onCheckedChange = onCheckedChange,
                        enabled = enabled,
                    )
                }
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.heightIn(min = 72.dp)
                .clickable(enabled = enabled, role = Role.Switch) {
                    onCheckedChange(!checked)
                },
        )
        ConfigFieldMeta(label = title)
    }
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

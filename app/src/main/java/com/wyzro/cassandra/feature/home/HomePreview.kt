package com.wyzro.cassandra.feature.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DeArrowBranding
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.SponsorSegment
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.StockSearchField
import java.util.Calendar
import kotlinx.coroutines.delay
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreviewContent(
    url: String,
    metadata: MediaMetadata,
    initialOptions: DownloadOptions,
    cookieProfiles: List<com.wyzro.cassandra.core.model.CookieProfileUi>,
    templates: List<com.wyzro.cassandra.core.model.TemplateUi>,
    reduceMotion: Boolean = false,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    communityVideoId: (String, String, String) -> String? = { _, _, _ -> null },
    communitySegments: suspend (String, String, String) -> List<SponsorSegment> =
        { _, _, _ -> emptyList() },
    communityBranding: suspend (String, String) -> DeArrowBranding? = { _, _ -> null },
    onDownload: (
        List<PlaylistEntry>,
        DownloadOptions,
        Long,
        Boolean?,
        Boolean?,
        MediaMetadata,
        Map<String, DownloadOptions>,
    ) -> Unit,
) {
    val optionsState = rememberSaveable(metadata.id, url, stateSaver = DownloadOptionsSaver) {
        mutableStateOf(initialOptions)
    }
    var options by optionsState
    val selectedIds = rememberSaveable(
        metadata.id,
        url,
        saver = androidx.compose.runtime.saveable.listSaver(
            save = { it.toList() },
            restore = { mutableStateListOf<String>().apply { addAll(it) } },
        ),
    ) {
        mutableStateListOf<String>().apply {
            addAll(metadata.playlistEntries.map { it.id.ifBlank { it.url } })
        }
    }
    val playlistSearchState = rememberSaveable(metadata.id, url) { mutableStateOf("") }
    var playlistSearch by playlistSearchState
    val scheduledAtState = rememberSaveable(metadata.id, url) { mutableStateOf(0L) }
    var scheduledAt by scheduledAtState
    val wifiChoiceState = rememberSaveable(metadata.id, url) { mutableStateOf("") }
    var wifiChoice by wifiChoiceState
    val chargingChoiceState = rememberSaveable(metadata.id, url) { mutableStateOf("") }
    var chargingChoice by chargingChoiceState
    val wifiOnly: Boolean? = wifiChoice.toBooleanStrictOrNull()
    val chargingOnly: Boolean? = chargingChoice.toBooleanStrictOrNull()
    val showDatePickerState = rememberSaveable(metadata.id, url) { mutableStateOf(false) }
    var showDatePicker by showDatePickerState
    val showTimePickerState = rememberSaveable(metadata.id, url) { mutableStateOf(false) }
    var showTimePicker by showTimePickerState
    val pendingDateMillisState = rememberSaveable(metadata.id, url) { mutableStateOf(0L) }
    var pendingDateMillis by pendingDateMillisState
    val scheduleChoiceState = rememberSaveable(metadata.id, url) { mutableStateOf("now") }
    var scheduleChoice by scheduleChoiceState
    var playlistSortName by rememberSaveable(metadata.id, url) {
        mutableStateOf(PlaylistSort.INDEX_ASC.name)
    }
    var overridesEncoded by rememberSaveable(metadata.id, url) {
        mutableStateOf<List<String>>(emptyList())
    }
    var editingKey by rememberSaveable(metadata.id, url) {
        mutableStateOf<String?>(null)
    }
    val itemOverrides = PerItemOverride.decodeAll(overridesEncoded)

    // Community metadata is preview-only and fail-soft: it is fetched
    // only while the matching option is on, for a single YouTube
    // video, and any failure keeps the original title and segments.
    val youtubeVideoId = remember(url, metadata.id, metadata.extractor, metadata.isPlaylist) {
        if (metadata.isPlaylist) {
            null
        } else {
            communityVideoId(url, metadata.extractor, metadata.id)
        }
    }
    var sponsorSegments by remember(youtubeVideoId) {
        mutableStateOf<List<SponsorSegment>>(emptyList())
    }
    var deArrowBranding by remember(youtubeVideoId) {
        mutableStateOf<DeArrowBranding?>(null)
    }
    LaunchedEffect(
        youtubeVideoId,
        options.previewSegments,
        options.deArrow,
        options.sponsorBlockApi,
        options.sponsorBlockCategories,
    ) {
        val videoId = youtubeVideoId ?: return@LaunchedEffect
        if (!options.previewSegments && !options.deArrow) return@LaunchedEffect
        delay(400)
        if (options.previewSegments) {
            sponsorSegments = communitySegments(
                videoId,
                options.sponsorBlockCategories,
                options.sponsorBlockApi,
            )
        }
        if (options.deArrow) {
            deArrowBranding = communityBranding(videoId, options.sponsorBlockApi)
        }
    }
    val effectiveMetadata = if (options.deArrow && deArrowBranding != null) {
        metadata.copy(
            title = deArrowBranding?.title ?: metadata.title,
            thumbnailUrl = deArrowBranding?.thumbnailUrl ?: metadata.thumbnailUrl,
        )
    } else {
        metadata
    }

    val visibleEntries = remember(metadata.playlistEntries, playlistSearch) {
        metadata.playlistEntries.filter {
            playlistSearch.isBlank() || it.title.contains(playlistSearch, ignoreCase = true)
        }
    }
    val selectedIdSet = selectedIds.toSet()
    val entriesByKey = remember(metadata.playlistEntries) {
        metadata.playlistEntries.associateBy { it.id.ifBlank { it.url } }
    }
    val selectedEntries = selectedIds.mapNotNull { entriesByKey[it] }

    Column(
        modifier = Modifier
            .widthIn(max = 720.dp)
            .fillMaxWidth()
            .heightIn(max = 780.dp),
    ) {
    Column(
        modifier = Modifier
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PreviewHeader(
            metadata = effectiveMetadata,
            onDismiss = onDismiss,
        )

        if (options.previewSegments) {
            SponsorSegmentPreview(
                segments = sponsorSegments,
                durationSeconds = metadata.durationSeconds,
            )
        }

        PreviewPlaylistSection(
            metadata = metadata,
            selectedIds = selectedIds,
            playlistSearch = playlistSearch,
            onPlaylistSearchChange = { playlistSearch = it },
            visibleEntries = visibleEntries,
            selectedIdSet = selectedIdSet,
            selectedEntries = selectedEntries,
            overrides = itemOverrides,
            sort = PlaylistSort.entries.firstOrNull {
                it.name == playlistSortName
            } ?: PlaylistSort.INDEX_ASC,
            onSortChange = { sort ->
                playlistSortName = sort.name
                // Sorting reorders the selection itself, which is the
                // order downloads are enqueued in.
                val sorted = sortPlaylistEntries(selectedEntries, sort)
                selectedIds.clear()
                selectedIds.addAll(sorted.map { it.id.ifBlank { it.url } })
            },
            onEditItem = { entry -> editingKey = entry.id.ifBlank { entry.url } },
        )

        PreviewOptionsSection(
            metadata = metadata,
            cookieProfiles = cookieProfiles,
            templates = templates,
            reduceMotion = reduceMotion,
            onMessage = onMessage,
            state = PreviewOptionsState(
                options = options,
                onOptionsChange = { options = it },
                scheduledAt = scheduledAt,
                onScheduledAtChange = { scheduledAt = it },
                onWifiChoiceChange = { wifiChoice = it },
                onChargingChoiceChange = { chargingChoice = it },
                onShowDatePickerChange = { showDatePicker = it },
                scheduleChoice = scheduleChoice,
                onScheduleChoiceChange = { scheduleChoice = it },
            ),
            wifiOnly = wifiOnly,
            chargingOnly = chargingOnly,
        )
        Spacer(Modifier.height(8.dp))
    }
    PreviewDownloadButton(
        metadata = effectiveMetadata,
        options = options,
        scheduledAt = scheduledAt,
        wifiOnly = wifiOnly,
        chargingOnly = chargingOnly,
        selectedEntries = selectedEntries,
        perItemOptions = perItemOptions(options, itemOverrides),
        onDownload = onDownload,
    )
    Spacer(Modifier.height(12.dp))
    }

    editingKey?.let { key ->
        val entry = entriesByKey[key]
        if (entry != null) {
            PerItemOverrideDialog(
                title = entry.title,
                override = itemOverrides[key] ?: PerItemOverride(),
                showPresetAndAudio = true,
                onSave = { updated ->
                    val next = itemOverrides.toMutableMap()
                    if (updated.isEmpty) next.remove(key) else next[key] = updated
                    overridesEncoded = PerItemOverride.encodeAll(next)
                    editingKey = null
                },
                onDismiss = { editingKey = null },
            )
        }
    }

    PreviewSchedulePickers(
        state = PreviewScheduleState(
            scheduledAt = scheduledAt,
            onScheduledAtChange = { scheduledAt = it },
            showDatePicker = showDatePicker,
            onShowDatePickerChange = { showDatePicker = it },
            showTimePicker = showTimePicker,
            onShowTimePickerChange = { showTimePicker = it },
            pendingDateMillis = pendingDateMillis,
            onPendingDateMillisChange = { pendingDateMillis = it },
        ),
    )
}

@Composable
internal fun PreviewHeader(
    metadata: MediaMetadata,
    onDismiss: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (metadata.isPlaylist) stringResource(R.string.preview_playlist) else stringResource(R.string.preview_media),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.preview_close))
        }
    }

    // Prominent tonal header: the thumbnail leads at full card width,
    // title and metadata sit on the container tier above the sheet.
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column {
            if (metadata.thumbnailUrl.isNotBlank()) {
                MediaThumbnail(
                    url = metadata.thumbnailUrl,
                    contentDescription = metadata.title,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .padding(start = 12.dp, end = 12.dp, top = 12.dp),
                )
            }
            Column(
                modifier = Modifier.padding(
                    start = 16.dp,
                    end = 16.dp,
                    top = 14.dp,
                    bottom = 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    metadata.title,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildList {
                        if (metadata.uploader.isNotBlank()) add(metadata.uploader)
                        if (metadata.channel.isNotBlank() && metadata.channel != metadata.uploader) add(metadata.channel)
                        if (metadata.durationSeconds > 0) add(Formatting.duration(metadata.durationSeconds))
                        if (metadata.viewCount > 0) add(stringResource(R.string.views_count, Formatting.compactCount(metadata.viewCount)))
                        if (metadata.isLive) add(stringResource(R.string.live))
                        if (metadata.extractor.isNotBlank()) add(metadata.extractor)
                    }.joinToString(" \u00b7 "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (metadata.description.isNotBlank()) {
                    Text(
                        metadata.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
internal fun PreviewPlaylistSection(
    metadata: MediaMetadata,
    selectedIds: MutableList<String>,
    playlistSearch: String,
    onPlaylistSearchChange: (String) -> Unit,
    visibleEntries: List<PlaylistEntry>,
    selectedIdSet: Set<String>,
    selectedEntries: List<PlaylistEntry>,
    overrides: Map<String, PerItemOverride> = emptyMap(),
    sort: PlaylistSort = PlaylistSort.INDEX_ASC,
    onSortChange: (PlaylistSort) -> Unit = {},
    onEditItem: (PlaylistEntry) -> Unit = {},
) {
    if (metadata.isPlaylist) {
        SectionTitle(
            stringResource(R.string.preview_items),
            subtitle = stringResource(
                R.string.preview_selected_of,
                selectedEntries.size,
                metadata.playlistEntries.size,
            ),
        )
        StockSearchField(
            value = playlistSearch,
            onValueChange = onPlaylistSearchChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = stringResource(R.string.preview_search_playlist),
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                    selectedIds.clear()
                    selectedIds.addAll(metadata.playlistEntries.map { it.id.ifBlank { it.url } })
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.select_all), maxLines = 1) }
            FilledTonalButton(onClick = { selectedIds.clear() },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.select_none), maxLines = 1) }
            FilledTonalButton(onClick = {
                    val reversed = selectedEntries.reversed()
                    selectedIds.clear()
                    selectedIds.addAll(reversed.map { it.id.ifBlank { it.url } })
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.reverse), maxLines = 1) }
        }
        val sortLabels = PlaylistSort.entries.associateWith {
            playlistSortLabel(it)
        }
        DropdownField(
            label = stringResource(R.string.playlist_sort),
            value = sort,
            options = PlaylistSort.entries,
            optionLabel = { sortLabels.getValue(it) },
            onValueChange = onSortChange,
        )
        Column(
            modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            visibleEntries.forEach { entry ->
                val key = entry.id.ifBlank { entry.url }
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = if (selectedIdSet.contains(key)) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        contentColor = if (selectedIdSet.contains(key)) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (selectedIdSet.contains(key)) {
                                    selectedIds.remove(key)
                                } else if (!selectedIds.contains(key)) {
                                    selectedIds.add(key)
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = selectedIdSet.contains(key),
                            onCheckedChange = { checked ->
                                if (checked) { if (!selectedIds.contains(key)) selectedIds.add(key) } else selectedIds.remove(key)
                            },
                        )
                        MediaThumbnail(
                            url = entry.thumbnailUrl,
                            contentDescription = null,
                            modifier = Modifier.size(width = 76.dp, height = 46.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                entry.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                buildList {
                                    add("#${entry.index}")
                                    if (entry.durationSeconds > 0) add(Formatting.duration(entry.durationSeconds))
                                    if (entry.uploader.isNotBlank()) add(entry.uploader)
                                    overrides[key]?.let { override ->
                                        if (!override.isEmpty) {
                                            add(perItemOverrideSummary(override))
                                        }
                                    }
                                }.joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (selectedIdSet.contains(key)) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        if (selectedIdSet.contains(key)) {
                            IconButton(onClick = { onEditItem(entry) }) {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = stringResource(
                                        R.string.per_item_edit,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal class PreviewOptionsState(
    val options: DownloadOptions,
    val onOptionsChange: (DownloadOptions) -> Unit,
    val scheduledAt: Long,
    val onScheduledAtChange: (Long) -> Unit,
    val onWifiChoiceChange: (String) -> Unit,
    val onChargingChoiceChange: (String) -> Unit,
    val onShowDatePickerChange: (Boolean) -> Unit,
    val scheduleChoice: String,
    val onScheduleChoiceChange: (String) -> Unit,
)

internal class PreviewScheduleState(
    val scheduledAt: Long,
    val onScheduledAtChange: (Long) -> Unit,
    val showDatePicker: Boolean,
    val onShowDatePickerChange: (Boolean) -> Unit,
    val showTimePicker: Boolean,
    val onShowTimePickerChange: (Boolean) -> Unit,
    val pendingDateMillis: Long,
    val onPendingDateMillisChange: (Long) -> Unit,
)

@Composable
internal fun PreviewOptionsSection(
    metadata: MediaMetadata,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    reduceMotion: Boolean,
    onMessage: (String) -> Unit,
    state: PreviewOptionsState,
    wifiOnly: Boolean?,
    chargingOnly: Boolean?,
) {
    val options = state.options
    val scheduledAt = state.scheduledAt
    val scheduleChoice = state.scheduleChoice
    val previewContext = LocalContext.current
    val metered = remember {
        previewContext.getSystemService(android.net.ConnectivityManager::class.java)
            ?.isActiveNetworkMetered == true
    }
    if (metered) {
        Text(
            stringResource(R.string.metered_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }

    DownloadOptionsEditor(
        options = options,
        onOptionsChange = state.onOptionsChange,
        metadata = metadata,
        cookieProfiles = cookieProfiles,
        templates = templates,
        summaryFirst = true,
        reduceMotion = reduceMotion,
        onApplyTemplate = { template ->
            val candidate = options.applyTemplate(template)
            val error = Arguments.validateOptions(candidate)
            if (error != null) {
                onMessage(error)
            } else {
                state.onOptionsChange(candidate)
            }
        },
        advancedContent = {
            val scheduleLabels = mapOf(
                "now" to stringResource(R.string.schedule_now),
                "hour" to stringResource(R.string.schedule_in_hour),
                "pick" to stringResource(R.string.schedule_pick),
            )
            DropdownField(
                label = stringResource(R.string.schedule),
                value = scheduleChoice,
                options = scheduleLabels.keys.toList(),
                optionLabel = { scheduleLabels.getValue(it) },
                onValueChange = { choice ->
                    state.onScheduleChoiceChange(choice)
                    when (choice) {
                        "now" -> state.onScheduledAtChange(0)
                        "hour" -> state.onScheduledAtChange(
                            System.currentTimeMillis() + 60 * 60 * 1000,
                        )
                        "pick" -> state.onShowDatePickerChange(true)
                    }
                },
            )
            if (scheduledAt > 0) {
                Text(
                    stringResource(R.string.scheduled_for, Formatting.dateTime(scheduledAt)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.wifi_only)) },
                supportingContent = { Text(stringResource(R.string.wifi_only_sub)) },
                trailingContent = {
                    Switch(
                        checked = wifiOnly == true,
                        onCheckedChange = { state.onWifiChoiceChange(it.toString()) },
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(role = Role.Switch) {
                    state.onWifiChoiceChange((wifiOnly != true).toString())
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.charging_only)) },
                supportingContent = { Text(stringResource(R.string.charging_only_sub)) },
                trailingContent = {
                    Switch(
                        checked = chargingOnly == true,
                        onCheckedChange = { state.onChargingChoiceChange(it.toString()) },
                    )
                },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(role = Role.Switch) {
                    state.onChargingChoiceChange((chargingOnly != true).toString())
                },
            )
        },
    )
}

@Composable
internal fun PreviewDownloadButton(
    metadata: MediaMetadata,
    options: DownloadOptions,
    scheduledAt: Long,
    wifiOnly: Boolean?,
    chargingOnly: Boolean?,
    selectedEntries: List<PlaylistEntry>,
    perItemOptions: Map<String, DownloadOptions> = emptyMap(),
    onDownload: (
        List<PlaylistEntry>,
        DownloadOptions,
        Long,
        Boolean?,
        Boolean?,
        MediaMetadata,
        Map<String, DownloadOptions>,
    ) -> Unit,
) {
    Button(
        onClick = {
            onDownload(
                selectedEntries, options, scheduledAt, wifiOnly, chargingOnly,
                metadata, perItemOptions,
            )
        },
        enabled = !metadata.isPlaylist || selectedEntries.isNotEmpty(),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .heightIn(min = 52.dp),
    ) {
        Icon(Icons.Filled.Download, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(
            when {
                scheduledAt > 0 -> stringResource(R.string.schedule_download)
                metadata.isPlaylist -> stringResource(R.string.download_items, selectedEntries.size)
                options.mode == DownloadMode.AUDIO -> stringResource(R.string.download_audio)
                options.mode == DownloadMode.SUBTITLES -> stringResource(R.string.download_subtitles)
                options.mode == DownloadMode.CUSTOM -> stringResource(R.string.download_custom)
                else -> stringResource(R.string.download_action)
            },
        )
    }
}

@Composable
internal fun PreviewSchedulePickers(
    state: PreviewScheduleState,
) {
    val showDatePicker = state.showDatePicker
    val showTimePicker = state.showTimePicker
    val pendingDateMillis = state.pendingDateMillis
    if (showDatePicker) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = System.currentTimeMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { state.onShowDatePickerChange(false) },
            confirmButton = {
                TextButton(onClick = {
                        state.onPendingDateMillisChange(
                            dateState.selectedDateMillis ?: System.currentTimeMillis(),
                        )
                        state.onShowDatePickerChange(false)
                        state.onShowTimePickerChange(true)
                    },
                ) { Text(stringResource(R.string.next)) }
            },
            dismissButton = {
                TextButton(onClick = { state.onShowDatePickerChange(false) }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            DatePicker(state = dateState)
        }
    }

    if (showTimePicker) {
        val calendar = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1) }
        val timeState = rememberTimePickerState(
            initialHour = calendar.get(Calendar.HOUR_OF_DAY),
            initialMinute = calendar.get(Calendar.MINUTE),
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { state.onShowTimePickerChange(false) },
            title = { Text(stringResource(R.string.choose_time)) },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(onClick = {
                        val selected = Calendar.getInstance().apply {
                            timeInMillis = pendingDateMillis
                            set(Calendar.HOUR_OF_DAY, timeState.hour)
                            set(Calendar.MINUTE, timeState.minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        state.onScheduledAtChange(selected.timeInMillis)
                        state.onShowTimePickerChange(false)
                    },
                ) { Text(stringResource(R.string.schedule)) }
            },
            dismissButton = {
                TextButton(onClick = { state.onShowTimePickerChange(false) }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

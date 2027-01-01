package com.wyzro.cassandra.feature.home

import androidx.compose.foundation.ScrollState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import com.wyzro.cassandra.core.model.activeAdvancedDefaultCount
import com.wyzro.cassandra.core.model.withAdvancedDefaults
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.CustomizePage
import com.wyzro.cassandra.feature.options.CustomizeRow
import com.wyzro.cassandra.feature.options.DownloadFlowPage
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.feature.options.FormatPickerPage
import com.wyzro.cassandra.feature.options.FormatSummaryRow
import com.wyzro.cassandra.feature.options.ModeSegmentedControl
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.icons.filled.Download
import java.util.Calendar
import kotlinx.coroutines.delay

/**
 * Media preview and its two full-page steps. The preview itself only
 * asks for the decisions that matter now: mode, format summary, and
 * download. Format choices and per-download customization are their
 * own pages with a back arrow; advanced options live in Settings
 * defaults and are only counted here as a badge.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PreviewContent(
    url: String,
    metadata: MediaMetadata,
    initialOptions: DownloadOptions,
    defaultOptions: DownloadOptions,
    destinationLabels: Map<DownloadMode, String>,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    page: DownloadFlowPage,
    onPageChange: (DownloadFlowPage) -> Unit,
    onOpenAdvancedOptions: () -> Unit = {},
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
        String,
    ) -> Unit,
) {
    val optionsState = rememberSaveable(metadata.id, url, stateSaver = DownloadOptionsSaver) {
        mutableStateOf(
            initialOptions.withAdvancedDefaults(defaultOptions, defaultsWin = true),
        )
    }
    var options by optionsState
    val selectedIds = rememberSaveable(
        metadata.id,
        url,
        saver = androidx.compose.runtime.saveable.listSaver(
            save = { it.toList() },
            restore = { mutableStateListOf<String>().apply { addAll(it.distinct()) } },
        ),
    ) {
        mutableStateListOf<String>().apply {
            addAll(playlistSelectionKeys(metadata.playlistEntries))
        }
    }
    val playlistSearchState = rememberSaveable(metadata.id, url) { mutableStateOf("") }
    var playlistSearch by playlistSearchState
    val scheduledAtState = rememberSaveable(metadata.id, url) { mutableLongStateOf(0L) }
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
    val pendingDateMillisState = rememberSaveable(metadata.id, url) { mutableLongStateOf(0L) }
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
    var destinationOverride by rememberSaveable(metadata.id, url) {
        mutableStateOf("")
    }
    var destinationLabel by rememberSaveable(metadata.id, url) {
        mutableStateOf("")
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
    val selectedIdSet by remember(selectedIds) {
        derivedStateOf { selectedIds.toSet() }
    }
    val entriesByKey = remember(metadata.playlistEntries) {
        buildMap {
            metadata.playlistEntries.forEach { entry ->
                putIfAbsent(entry.id.ifBlank { entry.url }, entry)
            }
        }
    }
    val selectedEntries by remember(selectedIds, entriesByKey) {
        derivedStateOf { selectedIds.mapNotNull { entriesByKey[it] } }
    }
    val folderLabel = destinationLabel.ifBlank {
        destinationLabels[options.mode]
            ?: destinationLabels[DownloadMode.VIDEO]
            ?: "Download/Cassandra"
    }

    val downloadButton: @Composable () -> Unit = {
        PreviewDownloadButton(
            metadata = effectiveMetadata,
            options = options,
            scheduledAt = scheduledAt,
            wifiOnly = wifiOnly,
            chargingOnly = chargingOnly,
            selectedEntries = selectedEntries,
            perItemOptions = perItemOptions(options, itemOverrides),
            destinationUri = destinationOverride,
            onDownload = onDownload,
        )
    }

    when (page) {
        DownloadFlowPage.FORMAT -> FormatPickerPage(
            metadata = effectiveMetadata,
            options = options,
            onOptionsChange = { options = it },
            defaultOptions = defaultOptions,
            onBack = { onPageChange(DownloadFlowPage.PREVIEW) },
            onClose = onDismiss,
            downloadButton = downloadButton,
        )
        DownloadFlowPage.CUSTOMIZE -> CustomizePage(
            metadata = effectiveMetadata,
            options = options,
            onOptionsChange = { options = it },
            defaultOptions = defaultOptions,
            folderLabel = folderLabel,
            onFolderPicked = { uri, label ->
                destinationOverride = uri
                destinationLabel = label
            },
            cookieProfiles = cookieProfiles,
            templates = templates,
            onApplyTemplate = { template ->
                val candidate = options.applyTemplate(template)
                val error = Arguments.validateFormOptions(candidate)
                if (error != null) {
                    onMessage(error)
                } else {
                    options = candidate
                }
            },
            whenContent = {
                PreviewWhenContent(
                    scheduledAt = scheduledAt,
                    scheduleChoice = scheduleChoice,
                    wifiOnly = wifiOnly,
                    chargingOnly = chargingOnly,
                    onScheduledAtChange = { scheduledAt = it },
                    onScheduleChoiceChange = { scheduleChoice = it },
                    onWifiChoiceChange = { wifiChoice = it },
                    onChargingChoiceChange = { chargingChoice = it },
                    onShowDatePickerChange = { showDatePicker = it },
                )
            },
            onBack = { onPageChange(DownloadFlowPage.PREVIEW) },
            onClose = onDismiss,
            onOpenFormat = { onPageChange(DownloadFlowPage.FORMAT) },
            onOpenAdvancedOptions = onOpenAdvancedOptions,
            stateKey = "$url|${metadata.id}",
            downloadButton = downloadButton,
        )
        DownloadFlowPage.PREVIEW -> ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = rememberModalBottomSheetState(
                skipPartiallyExpanded = true,
            ),
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .heightIn(max = 780.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(
                        rememberSaveable(
                            metadata.id,
                            url,
                            saver = ScrollState.Saver,
                        ) { ScrollState(0) },
                    )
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

                ModeSegmentedControl(
                    options = options,
                    onOptionsChange = { options = it },
                )

                FormatSummaryRow(
                    options = options,
                    metadata = effectiveMetadata,
                    onOptionsChange = { options = it },
                    onChange = { onPageChange(DownloadFlowPage.FORMAT) },
                )

                CustomizeRow(
                    defaultsActiveCount =
                        defaultOptions.activeAdvancedDefaultCount(),
                    onClick = { onPageChange(DownloadFlowPage.CUSTOMIZE) },
                )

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
                        // Sorting reorders the selection itself, which is
                        // the order downloads are enqueued in.
                        val sorted = sortPlaylistEntries(selectedEntries, sort)
                        selectedIds.clear()
                        selectedIds.addAll(playlistSelectionKeys(sorted))
                    },
                    onEditItem = { entry -> editingKey = entry.id.ifBlank { entry.url } },
                )
                Spacer(Modifier.height(8.dp))
            }
            Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                downloadButton()
            }
            Spacer(Modifier.height(12.dp))
        }
        }
    }

    editingKey?.let { key ->
        val entry = entriesByKey[key]
        if (entry != null) {
            PerItemOverridePage(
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
            if (metadata.isPlaylist) {
                stringResource(R.string.preview_playlist)
            } else {
                stringResource(R.string.preview_media)
            },
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDismiss) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.preview_close),
            )
        }
    }

    if (metadata.thumbnailUrl.isNotBlank()) {
        Box {
            MediaThumbnail(
                url = metadata.thumbnailUrl,
                contentDescription = metadata.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp)
                    .clip(MaterialTheme.shapes.large),
            )
            if (metadata.durationSeconds > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                ) {
                    Text(
                        Formatting.duration(metadata.durationSeconds),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(
                            horizontal = 8.dp,
                            vertical = 4.dp,
                        ),
                    )
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            metadata.title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            buildList {
                if (metadata.uploader.isNotBlank()) add(metadata.uploader)
                if (
                    metadata.channel.isNotBlank() &&
                    metadata.channel != metadata.uploader
                ) {
                    add(metadata.channel)
                }
                if (metadata.durationSeconds > 0) {
                    add(Formatting.duration(metadata.durationSeconds))
                }
                if (metadata.viewCount > 0) {
                    add(
                        stringResource(
                            R.string.views_count,
                            Formatting.compactCount(metadata.viewCount),
                        ),
                    )
                }
                if (metadata.isLive) add(stringResource(R.string.live))
                if (metadata.extractor.isNotBlank()) add(metadata.extractor)
            }.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun PreviewWhenContent(
    scheduledAt: Long,
    scheduleChoice: String,
    wifiOnly: Boolean?,
    chargingOnly: Boolean?,
    onScheduledAtChange: (Long) -> Unit,
    onScheduleChoiceChange: (String) -> Unit,
    onWifiChoiceChange: (String) -> Unit,
    onChargingChoiceChange: (String) -> Unit,
    onShowDatePickerChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val metered = remember {
        context.getSystemService(android.net.ConnectivityManager::class.java)
            ?.isActiveNetworkMetered == true
    }
    if (metered) {
        Text(
            stringResource(R.string.metered_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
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
            onScheduleChoiceChange(choice)
            when (choice) {
                "now" -> onScheduledAtChange(0)
                "hour" -> onScheduledAtChange(
                    System.currentTimeMillis() + 60 * 60 * 1000,
                )
                "pick" -> onShowDatePickerChange(true)
            }
        },
    )
    if (scheduledAt > 0) {
        Text(
            stringResource(
                R.string.scheduled_for,
                Formatting.dateTime(scheduledAt),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    PreviewWhenSwitch(
        title = stringResource(R.string.wifi_only),
        subtitle = stringResource(R.string.wifi_only_sub),
        checked = wifiOnly == true,
        onCheckedChange = { onWifiChoiceChange(it.toString()) },
    )
    PreviewWhenSwitch(
        title = stringResource(R.string.charging_only),
        subtitle = stringResource(R.string.charging_only_sub),
        checked = chargingOnly == true,
        onCheckedChange = { onChargingChoiceChange(it.toString()) },
    )
}

@Composable
private fun PreviewWhenSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(16.dp))
        // The row owns the toggle; a second handler on the switch
        // would toggle twice when the switch itself is tapped.
        Switch(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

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
internal fun PreviewDownloadButton(
    metadata: MediaMetadata,
    options: DownloadOptions,
    scheduledAt: Long,
    wifiOnly: Boolean?,
    chargingOnly: Boolean?,
    selectedEntries: List<PlaylistEntry>,
    perItemOptions: Map<String, DownloadOptions> = emptyMap(),
    destinationUri: String = "",
    onDownload: (
        List<PlaylistEntry>,
        DownloadOptions,
        Long,
        Boolean?,
        Boolean?,
        MediaMetadata,
        Map<String, DownloadOptions>,
        String,
    ) -> Unit,
) {
    Button(
        onClick = {
            onDownload(
                selectedEntries, options, scheduledAt, wifiOnly, chargingOnly,
                metadata, perItemOptions, destinationUri,
            )
        },
        enabled = !metadata.isPlaylist || selectedEntries.isNotEmpty(),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        scheduledAt > 0 ->
                            stringResource(R.string.schedule_download)
                        metadata.isPlaylist -> pluralStringResource(
                            R.plurals.download_items,
                            selectedEntries.size,
                            selectedEntries.size,
                        )
                        options.mode == DownloadMode.AUDIO ->
                            stringResource(R.string.download_audio)
                        options.mode == DownloadMode.SUBTITLES ->
                            stringResource(R.string.download_subtitles)
                        options.mode == DownloadMode.CUSTOM ->
                            stringResource(R.string.download_custom)
                        else -> stringResource(R.string.download_action)
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

/**
 * Height cap for the playlist rows: one row is about 76 dp (two title
 * lines plus metadata and padding) with 8 dp between rows, capped at
 * 360 dp so a short playlist does not leave a tall blank area inside
 * the scrolling sheet.
 */
internal fun playlistPreviewHeightDp(entryCount: Int): Int = when {
    entryCount <= 0 -> 0
    else -> minOf(360, entryCount * 76 + (entryCount - 1) * 8)
}

/**
 * Stable row keys: playlist position plus entry identity, so sorting
 * or searching keeps each row's identity and duplicate entries at
 * different positions stay distinct. A repeated position and identity
 * pair gets an occurrence suffix instead of colliding.
 */
internal fun playlistEntryKeys(entries: List<PlaylistEntry>): List<String> {
    val seen = mutableMapOf<String, Int>()
    return entries.map { entry ->
        val base = "${entry.index}:${entry.id.ifBlank { entry.url }}"
        val occurrence = seen.getOrDefault(base, 0)
        seen[base] = occurrence + 1
        if (occurrence == 0) base else "$base#$occurrence"
    }
}

/**
 * Selection identity for playlist entries. Duplicate entries share one
 * selection key, so the initial selection, select-all, sorting, and
 * reversing never count or enqueue the same entry more than once.
 */
internal fun playlistSelectionKeys(entries: List<PlaylistEntry>): List<String> =
    entries.map { it.id.ifBlank { it.url } }.distinct()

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
            subtitle = pluralStringResource(
                R.plurals.preview_selected_of,
                selectedEntries.size,
                selectedEntries.size,
                playlistSelectionKeys(metadata.playlistEntries).size,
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
                    selectedIds.addAll(playlistSelectionKeys(metadata.playlistEntries))
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.select_all), maxLines = 1) }
            FilledTonalButton(onClick = { selectedIds.clear() },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.select_none), maxLines = 1) }
            FilledTonalButton(onClick = {
                    val reversed = selectedEntries.reversed()
                    selectedIds.clear()
                    selectedIds.addAll(playlistSelectionKeys(reversed))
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
        // Lazy so a large playlist only composes the rows on screen
        // instead of every entry and thumbnail up front. The height
        // cap follows the visible row count: inside the scrolling
        // sheet a fixed cap would always measure at the full height.
        val entryKeys = remember(visibleEntries) {
            playlistEntryKeys(visibleEntries)
        }
        LazyColumn(
            modifier = Modifier.heightIn(
                max = playlistPreviewHeightDp(visibleEntries.size).dp,
            ),
            state = rememberSaveable(
                metadata.id,
                saver = LazyListState.Saver,
            ) { LazyListState() },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(
                visibleEntries,
                key = { index, _ -> entryKeys[index] },
            ) { _, entry ->
                val key = entry.id.ifBlank { entry.url }
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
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
                            // The row is the checkbox for screen
                            // readers, so the entry title and checked
                            // state are announced together. The edit
                            // button inside keeps its own stop.
                            .toggleable(
                                value = selectedIdSet.contains(key),
                                role = Role.Checkbox,
                                onValueChange = { checked ->
                                    if (checked) {
                                        if (!selectedIds.contains(key)) {
                                            selectedIds.add(key)
                                        }
                                    } else {
                                        selectedIds.removeAll { it == key }
                                    }
                                },
                            )
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = selectedIdSet.contains(key),
                            onCheckedChange = { checked ->
                                if (checked) {
                                    if (!selectedIds.contains(key)) selectedIds.add(key)
                                } else {
                                    selectedIds.removeAll { it == key }
                                }
                            },
                            modifier = Modifier.clearAndSetSemantics {},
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

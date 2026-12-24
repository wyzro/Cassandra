package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.core.model.TemplateUi

import com.wyzro.cassandra.core.model.CookieProfileUi

import androidx.compose.runtime.MutableState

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.SectionTitle
import java.util.Calendar
import androidx.compose.runtime.setValue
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
    onDownload: (
        List<PlaylistEntry>,
        DownloadOptions,
        Long,
        Boolean?,
        Boolean?,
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
            .widthIn(max = 880.dp)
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
            metadata = metadata,
            onDismiss = onDismiss,
        )

        PreviewPlaylistSection(
            metadata = metadata,
            selectedIds = selectedIds,
            playlistSearchState = playlistSearchState,
            visibleEntries = visibleEntries,
            selectedIdSet = selectedIdSet,
            selectedEntries = selectedEntries,
        )

        PreviewOptionsSection(
            metadata = metadata,
            cookieProfiles = cookieProfiles,
            templates = templates,
            reduceMotion = reduceMotion,
            onMessage = onMessage,
            optionsState = optionsState,
            scheduledAtState = scheduledAtState,
            wifiChoiceState = wifiChoiceState,
            chargingChoiceState = chargingChoiceState,
            wifiOnly = wifiOnly,
            chargingOnly = chargingOnly,
            showDatePickerState = showDatePickerState,
            scheduleChoiceState = scheduleChoiceState,
        )
        Spacer(Modifier.height(8.dp))
    }
    PreviewDownloadButton(
        metadata = metadata,
        options = options,
        scheduledAt = scheduledAt,
        wifiOnly = wifiOnly,
        chargingOnly = chargingOnly,
        selectedEntries = selectedEntries,
        onDownload = onDownload,
    )
    Spacer(Modifier.height(12.dp))
    }

    PreviewSchedulePickers(
        scheduledAtState = scheduledAtState,
        showDatePickerState = showDatePickerState,
        showTimePickerState = showTimePickerState,
        pendingDateMillisState = pendingDateMillisState,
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

    Row(verticalAlignment = Alignment.Top) {
        if (metadata.thumbnailUrl.isNotBlank()) {
            MediaThumbnail(
                url = metadata.thumbnailUrl,
                contentDescription = metadata.title,
                modifier = Modifier.size(width = 112.dp, height = 64.dp),
            )
            Spacer(Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                metadata.title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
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
        }
    }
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

@Composable
internal fun PreviewPlaylistSection(
    metadata: MediaMetadata,
    selectedIds: MutableList<String>,
    playlistSearchState: MutableState<String>,
    visibleEntries: List<PlaylistEntry>,
    selectedIdSet: Set<String>,
    selectedEntries: List<PlaylistEntry>,
) {
    var playlistSearch by playlistSearchState
    if (metadata.isPlaylist) {
        SectionTitle(
            stringResource(R.string.preview_items),
            subtitle = stringResource(
                R.string.preview_selected_of,
                selectedEntries.size,
                metadata.playlistEntries.size,
            ),
        )
        TextField(
            value = playlistSearch,
            onValueChange = { playlistSearch = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.preview_search_playlist)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = {
                    selectedIds.clear()
                    selectedIds.addAll(metadata.playlistEntries.map { it.id.ifBlank { it.url } })
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.select_all), maxLines = 1) }
            FilledTonalButton(
                onClick = { selectedIds.clear() },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.select_none), maxLines = 1) }
            FilledTonalButton(
                onClick = {
                    val reversed = selectedEntries.reversed()
                    selectedIds.clear()
                    selectedIds.addAll(reversed.map { it.id.ifBlank { it.url } })
                },
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.reverse), maxLines = 1) }
        }
        Column(
            modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            visibleEntries.forEach { entry ->
                val key = entry.id.ifBlank { entry.url }
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable {
                                if (selectedIdSet.contains(key)) {
                                    selectedIds.remove(key)
                                } else if (!selectedIds.contains(key)) {
                                    selectedIds.add(key)
                                }
                            }
                            .padding(vertical = 8.dp),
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
                                }.joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PreviewOptionsSection(
    metadata: MediaMetadata,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    reduceMotion: Boolean,
    onMessage: (String) -> Unit,
    optionsState: MutableState<DownloadOptions>,
    scheduledAtState: MutableState<Long>,
    wifiChoiceState: MutableState<String>,
    chargingChoiceState: MutableState<String>,
    wifiOnly: Boolean?,
    chargingOnly: Boolean?,
    showDatePickerState: MutableState<Boolean>,
    scheduleChoiceState: MutableState<String>,
) {
    var options by optionsState
    var scheduledAt by scheduledAtState
    var wifiChoice by wifiChoiceState
    var chargingChoice by chargingChoiceState
    var showDatePicker by showDatePickerState
    var scheduleChoice by scheduleChoiceState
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
        onOptionsChange = { options = it },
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
                options = candidate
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
                    scheduleChoice = choice
                    when (choice) {
                        "now" -> scheduledAt = 0
                        "hour" -> scheduledAt = System.currentTimeMillis() + 60 * 60 * 1000
                        "pick" -> showDatePicker = true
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.wifi_only), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.wifi_only_sub),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = wifiOnly == true,
                    onCheckedChange = { wifiChoice = it.toString() },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.charging_only), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(R.string.charging_only_sub),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = chargingOnly == true,
                    onCheckedChange = { chargingChoice = it.toString() },
                )
            }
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
    onDownload: (List<PlaylistEntry>, DownloadOptions, Long, Boolean?, Boolean?) -> Unit,
) {
    Button(
        onClick = {
            onDownload(selectedEntries, options, scheduledAt, wifiOnly, chargingOnly)
        },
        enabled = !metadata.isPlaylist || selectedEntries.isNotEmpty(),
        shape = MaterialTheme.shapes.extraLarge,
        elevation = androidx.compose.material3.ButtonDefaults.buttonElevation(
            defaultElevation = 6.dp,
            pressedElevation = 2.dp,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .heightIn(min = 56.dp),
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
    scheduledAtState: MutableState<Long>,
    showDatePickerState: MutableState<Boolean>,
    showTimePickerState: MutableState<Boolean>,
    pendingDateMillisState: MutableState<Long>,
) {
    var scheduledAt by scheduledAtState
    var showDatePicker by showDatePickerState
    var showTimePicker by showTimePickerState
    var pendingDateMillis by pendingDateMillisState
    if (showDatePicker) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = System.currentTimeMillis(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDateMillis = dateState.selectedDateMillis ?: System.currentTimeMillis()
                        showDatePicker = false
                        showTimePicker = true
                    },
                ) { Text(stringResource(R.string.next)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.cancel)) }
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
            onDismissRequest = { showTimePicker = false },
            title = { Text(stringResource(R.string.choose_time)) },
            text = { TimePicker(state = timeState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selected = Calendar.getInstance().apply {
                            timeInMillis = pendingDateMillis
                            set(Calendar.HOUR_OF_DAY, timeState.hour)
                            set(Calendar.MINUTE, timeState.minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }
                        scheduledAt = selected.timeInMillis
                        showTimePicker = false
                    },
                ) { Text(stringResource(R.string.schedule)) }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

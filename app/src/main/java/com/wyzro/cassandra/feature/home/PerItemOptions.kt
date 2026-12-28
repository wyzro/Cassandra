package com.wyzro.cassandra.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.feature.options.modeLabel
import com.wyzro.cassandra.feature.options.presetLabel
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.PageTopBar
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * One item's deviation from the shared download setup. A null field
 * inherits the shared value, so an override only carries what the user
 * changed for that item.
 */
data class PerItemOverride(
    val mode: DownloadMode? = null,
    val preset: QualityPreset? = null,
    val audioFormat: String? = null,
) {
    val isEmpty: Boolean get() = mode == null && preset == null && audioFormat == null

    fun applyTo(base: DownloadOptions): DownloadOptions = base.copy(
        mode = mode ?: base.mode,
        preset = preset ?: base.preset,
        // A preset override must not keep a format selector chosen for
        // the shared setup, or the selector would win over the preset.
        formatSelector = if (preset != null) "" else base.formatSelector,
        audioFormat = audioFormat ?: base.audioFormat,
    )

    /** Saveable form: `key<TAB>mode<TAB>preset<TAB>audioFormat`, blank inherits. */
    fun encode(key: String): String = listOf(
        key,
        mode?.name.orEmpty(),
        preset?.name.orEmpty(),
        audioFormat.orEmpty(),
    ).joinToString("\t")

    companion object {
        fun decodeAll(encoded: List<String>): Map<String, PerItemOverride> =
            encoded.mapNotNull { line ->
                val parts = line.split("\t")
                if (parts.size != 4 || parts[0].isBlank()) return@mapNotNull null
                val override = PerItemOverride(
                    mode = DownloadMode.entries.firstOrNull { it.name == parts[1] },
                    preset = QualityPreset.entries.firstOrNull {
                        it.name == parts[2] && it != QualityPreset.CUSTOM_FORMAT
                    },
                    audioFormat = parts[3].takeIf { it in AUDIO_FORMATS },
                )
                if (override.isEmpty) null else parts[0] to override
            }.toMap()

        fun encodeAll(overrides: Map<String, PerItemOverride>): List<String> =
            overrides.entries
                .filterNot { it.value.isEmpty }
                .map { (key, override) -> override.encode(key) }

        val AUDIO_FORMATS = listOf("m4a", "mp3", "opus", "ogg", "flac", "wav", "best")
    }
}

/** Full per-item options for the enqueue plan, keyed like [overrides]. */
fun perItemOptions(
    base: DownloadOptions,
    overrides: Map<String, PerItemOverride>,
): Map<String, DownloadOptions> =
    overrides.mapValues { (_, override) -> override.applyTo(base) }

enum class PlaylistSort {
    INDEX_ASC,
    INDEX_DESC,
    TITLE_ASC,
    TITLE_DESC,
    DURATION_ASC,
    DURATION_DESC,
}

fun sortPlaylistEntries(
    entries: List<PlaylistEntry>,
    sort: PlaylistSort,
): List<PlaylistEntry> = when (sort) {
    PlaylistSort.INDEX_ASC -> entries.sortedBy { it.index }
    PlaylistSort.INDEX_DESC -> entries.sortedByDescending { it.index }
    PlaylistSort.TITLE_ASC -> entries.sortedBy { it.title.lowercase() }
    PlaylistSort.TITLE_DESC -> entries.sortedByDescending { it.title.lowercase() }
    PlaylistSort.DURATION_ASC -> entries.sortedBy { it.durationSeconds }
    PlaylistSort.DURATION_DESC -> entries.sortedByDescending { it.durationSeconds }
}

enum class BulkSort {
    ORIGINAL,
    URL_ASC,
    URL_DESC,
    HOST_ASC,
    HOST_DESC,
}

fun sortBulkUrls(urls: List<String>, sort: BulkSort): List<String> = when (sort) {
    BulkSort.ORIGINAL -> urls
    BulkSort.URL_ASC -> urls.sortedBy { it.lowercase() }
    BulkSort.URL_DESC -> urls.sortedByDescending { it.lowercase() }
    BulkSort.HOST_ASC -> urls.sortedWith(
        compareBy({ Urls.host(it) }, { it.lowercase() }),
    )
    BulkSort.HOST_DESC -> urls.sortedWith(
        compareByDescending<String> { Urls.host(it) }.thenBy { it.lowercase() },
    )
}

@Composable
internal fun playlistSortLabel(sort: PlaylistSort): String = stringResource(
    when (sort) {
        PlaylistSort.INDEX_ASC -> R.string.sort_index_asc
        PlaylistSort.INDEX_DESC -> R.string.sort_index_desc
        PlaylistSort.TITLE_ASC -> R.string.sort_title_asc
        PlaylistSort.TITLE_DESC -> R.string.sort_title_desc
        PlaylistSort.DURATION_ASC -> R.string.sort_duration_asc
        PlaylistSort.DURATION_DESC -> R.string.sort_duration_desc
    },
)

@Composable
internal fun bulkSortLabel(sort: BulkSort): String = stringResource(
    when (sort) {
        BulkSort.ORIGINAL -> R.string.sort_original
        BulkSort.URL_ASC -> R.string.sort_url_asc
        BulkSort.URL_DESC -> R.string.sort_url_desc
        BulkSort.HOST_ASC -> R.string.sort_host_asc
        BulkSort.HOST_DESC -> R.string.sort_host_desc
    },
)

/** Short summary of an override, shown under the item it applies to. */
@Composable
internal fun perItemOverrideSummary(override: PerItemOverride): String {
    val parts = buildList {
        override.mode?.let { add(modeLabel(it)) }
        override.preset?.let { add(presetLabel(it)) }
        override.audioFormat?.let { add(it.uppercase()) }
    }
    return parts.joinToString(" · ")
}

/**
 * Standalone page editing one item's override. Each field can inherit
 * the shared setup; saving an all-inherit choice clears the override.
 */
@Composable
internal fun PerItemOverridePage(
    title: String,
    override: PerItemOverride,
    showPresetAndAudio: Boolean,
    onSave: (PerItemOverride) -> Unit,
    onDismiss: () -> Unit,
) {
    var modeName by remember(override) { mutableStateOf(override.mode?.name.orEmpty()) }
    var presetName by remember(override) {
        mutableStateOf(override.preset?.name.orEmpty())
    }
    var audioFormat by remember(override) {
        mutableStateOf(override.audioFormat.orEmpty())
    }
    val inheritLabel = stringResource(R.string.per_item_inherit)
    val modeLabels = DownloadMode.entries.associate { it.name to modeLabel(it) }
    val presetOptions = QualityPreset.entries.filter {
        it != QualityPreset.CUSTOM_FORMAT
    }
    val presetLabels = presetOptions.associate { it.name to presetLabel(it) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                PageTopBar(
                    title = stringResource(R.string.per_item_edit),
                    subtitle = title,
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.ui_back),
                            )
                        }
                    },
                )
            },
            bottomBar = {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (!override.isEmpty) {
                            FilledTonalButton(
                                onClick = { onSave(PerItemOverride()) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(stringResource(R.string.per_item_clear))
                            }
                        }
                        Button(
                            onClick = {
                                onSave(
                                    PerItemOverride(
                                        mode = DownloadMode.entries
                                            .firstOrNull { it.name == modeName },
                                        preset = presetOptions
                                            .firstOrNull { it.name == presetName },
                                        audioFormat = audioFormat
                                            .takeIf { it.isNotBlank() },
                                    ),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.per_item_save))
                        }
                    }
                }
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
                    DropdownField(
                        label = stringResource(R.string.download_mode),
                        value = modeName,
                        options = listOf("") + DownloadMode.entries.map { it.name },
                        optionLabel = { name -> modeLabels[name] ?: inheritLabel },
                        onValueChange = { modeName = it },
                    )
                    if (showPresetAndAudio) {
                        DropdownField(
                            label = stringResource(R.string.quality),
                            value = presetName,
                            options = listOf("") + presetOptions.map { it.name },
                            optionLabel = { name ->
                                presetLabels[name] ?: inheritLabel
                            },
                            onValueChange = { presetName = it },
                        )
                        DropdownField(
                            label = stringResource(R.string.audio_format),
                            value = audioFormat,
                            options = listOf("") + PerItemOverride.AUDIO_FORMATS,
                            optionLabel = { format ->
                                if (format.isBlank()) {
                                    inheritLabel
                                } else {
                                    format.uppercase()
                                }
                            },
                            onValueChange = { audioFormat = it },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Bulk link list with per-link mode override and sort. The list order
 * shown here is the enqueue order.
 */
@Composable
internal fun BulkPerItemSection(
    urls: List<String>,
    sort: BulkSort,
    onSortChange: (BulkSort) -> Unit,
    overrides: Map<String, PerItemOverride>,
    onOverrideChange: (String, PerItemOverride) -> Unit,
) {
    var editingUrl by remember { mutableStateOf<String?>(null) }
    val ordered = sortBulkUrls(urls, sort)
    val sortLabels = BulkSort.entries.associateWith { bulkSortLabel(it) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DropdownField(
            label = stringResource(R.string.bulk_sort),
            value = sort,
            options = BulkSort.entries,
            optionLabel = { sortLabels.getValue(it) },
            onValueChange = onSortChange,
        )
        Column(
            modifier = Modifier
                .heightIn(max = 280.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            ordered.forEach { url ->
                val override = overrides[url]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            Urls.displayHost(url).ifBlank { url },
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            buildList {
                                add(url)
                                if (override != null && !override.isEmpty) {
                                    add(perItemOverrideSummary(override))
                                }
                            }.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = { editingUrl = url }) {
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
    editingUrl?.let { url ->
        PerItemOverridePage(
            title = Urls.displayHost(url).ifBlank { url },
            override = overrides[url] ?: PerItemOverride(),
            showPresetAndAudio = false,
            onSave = { updated ->
                onOverrideChange(url, updated)
                editingUrl = null
            },
            onDismiss = { editingUrl = null },
        )
    }
}

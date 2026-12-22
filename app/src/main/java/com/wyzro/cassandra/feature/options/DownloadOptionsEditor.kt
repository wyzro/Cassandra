package com.wyzro.cassandra.feature.options

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.wyzro.cassandra.R
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.core.data.CommandTemplateEntity
import com.wyzro.cassandra.core.data.CookieProfileEntity
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.SponsorBlockMode
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.SectionTitle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadOptionsEditor(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    metadata: MediaMetadata? = null,
    cookieProfiles: List<CookieProfileEntity> = emptyList(),
    templates: List<CommandTemplateEntity> = emptyList(),
    onApplyTemplate: (CommandTemplateEntity) -> Unit = {},
    showModeAndPreset: Boolean = true,
) {
    var advancedExpanded by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showModeAndPreset) {
            val modeLabels = DownloadMode.entries.associateWith { modeLabel(it) }
            DropdownField(
                label = stringResource(R.string.download_mode),
                value = options.mode,
                options = DownloadMode.entries,
                optionLabel = { modeLabels.getValue(it) },
                onValueChange = { mode -> onOptionsChange(options.copy(mode = mode)) },
            )
            if (options.mode == DownloadMode.VIDEO) {
                val presetOptions = QualityPreset.entries
                    .filter { it != QualityPreset.CUSTOM_FORMAT }
                val presetLabels = QualityPreset.entries.associateWith { presetLabel(it) }
                val selectedPreset = if (options.formatSelector.isBlank()) {
                    options.preset
                } else {
                    QualityPreset.CUSTOM_FORMAT
                }
                DropdownField(
                    label = stringResource(R.string.quality),
                    value = selectedPreset,
                    options = presetOptions,
                    optionLabel = { presetLabels.getValue(it) },
                    onValueChange = { preset ->
                        onOptionsChange(options.copy(preset = preset, formatSelector = ""))
                    },
                )
            }

            if (options.mode == DownloadMode.VIDEO && metadata != null) {
                val estimate = LibraryInsights.estimatePresetBytes(metadata.formats, options.preset)
                if (estimate > 0) {
                    Text(
                        stringResource(R.string.estimate_preset, Formatting.bytes(estimate)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (options.mode == DownloadMode.AUDIO) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    DropdownField(
                        label = stringResource(R.string.audio_format),
                        value = options.audioFormat,
                        options = listOf("m4a", "mp3", "opus", "ogg", "flac", "wav", "best"),
                        optionLabel = { it.uppercase() },
                        onValueChange = { onOptionsChange(options.copy(audioFormat = it)) },
                        modifier = Modifier.weight(1f),
                    )
                    val levelLabel = stringResource(R.string.audio_level, "")
                    DropdownField(
                        label = stringResource(R.string.audio_quality),
                        value = options.audioQuality,
                        options = listOf("0", "2", "5", "9", "320K", "192K", "128K"),
                        optionLabel = { if (it.length == 1) levelLabel.trim() + " " + it else it },
                        onValueChange = { onOptionsChange(options.copy(audioQuality = it)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        if (metadata != null && metadata.formats.isNotEmpty() && options.mode != DownloadMode.SUBTITLES) {
            SectionTitle(
                stringResource(R.string.formats),
                subtitle = stringResource(R.string.formats_subtitle),
            )
            val formats = metadata.formats
                .filter { format ->
                    when (options.mode) {
                        DownloadMode.AUDIO -> format.isAudio && !format.isVideo
                        else -> format.isVideo || format.isAudio
                    }
                }
                .sortedWith(
                    compareByDescending<com.wyzro.cassandra.core.model.MediaFormat> { it.height }
                        .thenByDescending { it.totalBitrateKbps },
                )
                .take(40)
            Column {
                formats.forEachIndexed { index, format ->
                    val selector = when {
                        format.isVideo && !format.isAudio -> "${format.formatId}+ba/${format.formatId}"
                        else -> format.formatId
                    }
                    val selected = options.formatSelector == selector
                    val primary = buildList {
                        if (format.height > 0) add("${format.height}p")
                        if (format.fps > 0) add("${format.fps.toInt()} fps")
                        if (format.extension.isNotBlank()) add(format.extension.uppercase())
                        if (format.videoCodec.isNotBlank() && format.videoCodec != "none") {
                            add(format.videoCodec.substringBefore('.'))
                        }
                        if (format.audioCodec.isNotBlank() && format.audioCodec != "none") {
                            add(format.audioCodec.substringBefore('.'))
                        }
                        if (format.estimatedSizeBytes > 0) add(Formatting.bytes(format.estimatedSizeBytes))
                    }.joinToString(" · ")
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                onOptionsChange(
                                    options.copy(
                                        preset = QualityPreset.CUSTOM_FORMAT,
                                        formatSelector = selector,
                                    ),
                                )
                            },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                        },
                        contentColor = if (selected) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    primary.ifBlank { format.formatId },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    stringResource(R.string.format_id, format.formatId),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (selected) {
                                Text(
                                    "✓",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    if (index < formats.lastIndex) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        )
                    }
                }
            }
        }

        if (metadata != null && metadata.subtitles.isNotEmpty()) {
            SectionTitle(stringResource(R.string.subtitles))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                metadata.subtitles.take(30).forEach { track ->
                    val selected = options.subtitleLanguages
                        .split(',')
                        .map { it.trim().removeSuffix(".*") }
                        .contains(track.language)
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val languages = options.subtitleLanguages
                                .split(',')
                                .map { it.trim() }
                                .filter { it.isNotBlank() }
                                .toMutableList()
                            val value = "${track.language}.*"
                            if (selected) {
                                languages.removeAll { it.removeSuffix(".*") == track.language }
                            } else {
                                languages += value
                            }
                            onOptionsChange(
                                options.copy(
                                    writeSubtitles = if (track.automatic) options.writeSubtitles else true,
                                    writeAutoSubtitles = if (track.automatic) true else options.writeAutoSubtitles,
                                    subtitleLanguages = languages.distinct().joinToString(","),
                                ),
                            )
                        },
                        label = {
                            Text(
                                if (track.automatic) {
                                    stringResource(R.string.subtitle_auto, track.language)
                                } else {
                                    track.language
                                },
                            )
                        },
                    )
                }
            }
        }

        if (cookieProfiles.isNotEmpty()) {
            val selectedProfile = cookieProfiles.firstOrNull { it.id == options.cookieProfileId }
            DropdownField(
                label = stringResource(R.string.cookie_profile),
                value = selectedProfile?.id ?: "",
                options = listOf("") + cookieProfiles.map { it.id },
                optionLabel = { id ->
                    if (id.isBlank()) {
                        "Automatic or none"
                    } else {
                        cookieProfiles.firstOrNull { it.id == id }?.let {
                            "${it.label} (${it.siteKey})"
                        } ?: id
                    }
                },
                onValueChange = {
                    onOptionsChange(options.copy(cookieProfileId = it.ifBlank { null }))
                },
            )
        }

        if (templates.isNotEmpty()) {
            SectionTitle("Templates")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                templates.forEach { template ->
                    FilterChip(
                        selected = false,
                        onClick = { onApplyTemplate(template) },
                        label = { Text(template.name) },
                    )
                }
            }
        }

        OutlinedButton(
            onClick = { advancedExpanded = !advancedExpanded },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (advancedExpanded) "Hide advanced options" else "Advanced options")
            Spacer(Modifier.padding(horizontal = 4.dp))
            Icon(
                if (advancedExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
            )
        }

        if (advancedExpanded) {
            AdvancedOptions(options, onOptionsChange)
        }
    }
}

@Composable
private fun AdvancedOptions(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Format and processing")
        OptionTextField(
            label = "Format selector",
            value = options.formatSelector,
            onValueChange = { onOptionsChange(options.copy(formatSelector = it)) },
            placeholder = "bv*+ba/b",
            supportingText = "Leave empty to use the selected preset.",
        )
        OptionTextField(
            label = "Format sort",
            value = options.formatSort,
            onValueChange = { onOptionsChange(options.copy(formatSort = it)) },
            placeholder = "res,fps,codec:h264",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DropdownField(
                label = "Merge container",
                value = options.mergeOutputFormat,
                options = listOf("mp4", "mkv", "webm", "mov"),
                optionLabel = { it.uppercase() },
                onValueChange = { onOptionsChange(options.copy(mergeOutputFormat = it)) },
                modifier = Modifier.weight(1f),
            )
            DropdownField(
                label = "Remux to",
                value = options.remuxVideo,
                options = listOf("", "mp4", "mkv", "webm", "mov"),
                optionLabel = { if (it.isBlank()) "Off" else it.uppercase() },
                onValueChange = { onOptionsChange(options.copy(remuxVideo = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        DropdownField(
            label = "Recode video to",
            value = options.recodeVideo,
            options = listOf("", "mp4", "mkv", "webm", "mov"),
            optionLabel = { if (it.isBlank()) "Off" else it.uppercase() },
            onValueChange = { onOptionsChange(options.copy(recodeVideo = it)) },
        )
        SwitchOption(
            title = "Multiple audio streams",
            subtitle = "Keep every available audio track when supported.",
            checked = options.audioMultistreams,
            onCheckedChange = { onOptionsChange(options.copy(audioMultistreams = it)) },
        )

        HorizontalDivider()
        SectionTitle("Subtitles and metadata")
        SwitchOption(
            title = "Download subtitles",
            checked = options.writeSubtitles,
            onCheckedChange = { onOptionsChange(options.copy(writeSubtitles = it)) },
        )
        SwitchOption(
            title = "Download automatic captions",
            checked = options.writeAutoSubtitles,
            onCheckedChange = { onOptionsChange(options.copy(writeAutoSubtitles = it)) },
        )
        SwitchOption(
            title = "Embed subtitles",
            checked = options.embedSubtitles,
            onCheckedChange = { onOptionsChange(options.copy(embedSubtitles = it)) },
        )
        OptionTextField(
            label = "Subtitle languages",
            value = options.subtitleLanguages,
            onValueChange = { onOptionsChange(options.copy(subtitleLanguages = it)) },
            placeholder = "en.*,id.*",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionTextField(
                label = "Subtitle format",
                value = options.subtitleFormat,
                onValueChange = { onOptionsChange(options.copy(subtitleFormat = it)) },
                modifier = Modifier.weight(1f),
            )
            DropdownField(
                label = "Convert subtitles",
                value = options.convertSubtitles,
                options = listOf("", "srt", "vtt", "ass", "lrc"),
                optionLabel = { if (it.isBlank()) "Off" else it.uppercase() },
                onValueChange = { onOptionsChange(options.copy(convertSubtitles = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        SwitchOption(
            title = "Embed metadata",
            checked = options.embedMetadata,
            onCheckedChange = { onOptionsChange(options.copy(embedMetadata = it)) },
        )
        SwitchOption(
            title = "Embed thumbnail",
            checked = options.embedThumbnail,
            onCheckedChange = { onOptionsChange(options.copy(embedThumbnail = it)) },
        )
        SwitchOption(
            title = "Embed chapters",
            checked = options.embedChapters,
            onCheckedChange = { onOptionsChange(options.copy(embedChapters = it)) },
        )
        SwitchOption(
            title = "Save thumbnail file",
            checked = options.writeThumbnail,
            onCheckedChange = { onOptionsChange(options.copy(writeThumbnail = it)) },
        )
        SwitchOption(
            title = "Save description",
            checked = options.writeDescription,
            onCheckedChange = { onOptionsChange(options.copy(writeDescription = it)) },
        )
        SwitchOption(
            title = "Save info JSON",
            checked = options.writeInfoJson,
            onCheckedChange = { onOptionsChange(options.copy(writeInfoJson = it)) },
        )

        HorizontalDivider()
        SectionTitle("SponsorBlock, clips, and chapters")
        DropdownField(
            label = "SponsorBlock",
            value = options.sponsorBlockMode,
            options = SponsorBlockMode.entries,
            optionLabel = { it.name.lowercase().replaceFirstChar { char -> char.uppercase() } },
            onValueChange = { onOptionsChange(options.copy(sponsorBlockMode = it)) },
        )
        OptionTextField(
            label = "SponsorBlock categories",
            value = options.sponsorBlockCategories,
            onValueChange = { onOptionsChange(options.copy(sponsorBlockCategories = it)) },
        )
        OptionTextField(
            label = "SponsorBlock API",
            value = options.sponsorBlockApi,
            onValueChange = { onOptionsChange(options.copy(sponsorBlockApi = it)) },
            placeholder = "https://sponsor.ajay.app",
        )
        OptionTextField(
            label = "Download sections",
            value = options.downloadSections,
            onValueChange = { onOptionsChange(options.copy(downloadSections = it)) },
            placeholder = "*00:01:00-00:02:30",
            supportingText = "Separate multiple sections with semicolons.",
            singleLine = false,
        )
        SwitchOption(
            title = "Force keyframes at cuts",
            checked = options.forceKeyframesAtCuts,
            onCheckedChange = { onOptionsChange(options.copy(forceKeyframesAtCuts = it)) },
        )
        SwitchOption(
            title = "Split by chapters",
            checked = options.splitChapters,
            onCheckedChange = { onOptionsChange(options.copy(splitChapters = it)) },
        )
        OptionTextField(
            label = "Remove chapters",
            value = options.removeChapters,
            onValueChange = { onOptionsChange(options.copy(removeChapters = it)) },
            placeholder = "intro|outro",
        )

        HorizontalDivider()
        SectionTitle("Files")
        OptionTextField(
            label = "Filename template",
            value = options.filenameTemplate,
            onValueChange = { onOptionsChange(options.copy(filenameTemplate = it)) },
            singleLine = false,
        )
        SwitchOption(
            title = "Restrict filenames to ASCII",
            checked = options.restrictFilenames,
            onCheckedChange = { onOptionsChange(options.copy(restrictFilenames = it)) },
        )
        OptionTextField(
            label = "Trim filename length",
            value = if (options.trimFilenames == 0) "" else options.trimFilenames.toString(),
            onValueChange = {
                onOptionsChange(options.copy(trimFilenames = it.toIntOrNull() ?: 0))
            },
            keyboardType = KeyboardType.Number,
            placeholder = "0 = off",
        )
        SwitchOption(
            title = "Use download archive",
            subtitle = "Skip media already recorded in the archive.",
            checked = options.downloadArchive,
            onCheckedChange = { onOptionsChange(options.copy(downloadArchive = it)) },
        )
        SwitchOption(
            title = "Do not overwrite files",
            checked = options.noOverwrites,
            onCheckedChange = { onOptionsChange(options.copy(noOverwrites = it)) },
        )
        SwitchOption(
            title = "Resume partial files",
            checked = options.continueDownload,
            onCheckedChange = { onOptionsChange(options.copy(continueDownload = it)) },
        )

        HorizontalDivider()
        SectionTitle("Network and downloader")
        SwitchOption(
            title = "Use aria2c",
            subtitle = "Faster for some HTTP downloads, with native fallback on retry.",
            checked = options.useAria2c,
            onCheckedChange = { onOptionsChange(options.copy(useAria2c = it)) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                label = "aria2c connections",
                value = options.aria2cConnections,
                onValueChange = { onOptionsChange(options.copy(aria2cConnections = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = "Concurrent fragments",
                value = options.concurrentFragments,
                onValueChange = { onOptionsChange(options.copy(concurrentFragments = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionTextField(
                label = "Rate limit",
                value = options.rateLimit,
                onValueChange = { onOptionsChange(options.copy(rateLimit = it)) },
                placeholder = "5M",
                modifier = Modifier.weight(1f),
            )
            OptionTextField(
                label = "Throttled rate",
                value = options.throttledRate,
                onValueChange = { onOptionsChange(options.copy(throttledRate = it)) },
                placeholder = "100K",
                modifier = Modifier.weight(1f),
            )
        }
        OptionTextField(
            label = "Proxy",
            value = options.proxy,
            onValueChange = { onOptionsChange(options.copy(proxy = it)) },
            placeholder = "socks5://host:1080",
            supportingText = "Proxy credentials are redacted from logs.",
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SwitchOption(
                title = "Force IPv4",
                checked = options.forceIpv4,
                onCheckedChange = {
                    onOptionsChange(options.copy(forceIpv4 = it, forceIpv6 = if (it) false else options.forceIpv6))
                },
            )
            SwitchOption(
                title = "Force IPv6",
                checked = options.forceIpv6,
                onCheckedChange = {
                    onOptionsChange(options.copy(forceIpv6 = it, forceIpv4 = if (it) false else options.forceIpv4))
                },
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                label = "Socket timeout",
                value = options.socketTimeoutSeconds,
                onValueChange = { onOptionsChange(options.copy(socketTimeoutSeconds = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = "Retries",
                value = options.retries,
                onValueChange = { onOptionsChange(options.copy(retries = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = "Fragment retries",
                value = options.fragmentRetries,
                onValueChange = { onOptionsChange(options.copy(fragmentRetries = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            NumberField(
                label = "Sleep requests",
                value = options.sleepRequestsSeconds,
                onValueChange = { onOptionsChange(options.copy(sleepRequestsSeconds = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = "Sleep interval",
                value = options.sleepIntervalSeconds,
                onValueChange = { onOptionsChange(options.copy(sleepIntervalSeconds = it)) },
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = "Max sleep",
                value = options.maxSleepIntervalSeconds,
                onValueChange = { onOptionsChange(options.copy(maxSleepIntervalSeconds = it)) },
                modifier = Modifier.weight(1f),
            )
        }

        HorizontalDivider()
        SectionTitle("Extractor and request")
        OptionTextField(
            label = "Match filters",
            value = options.matchFilters,
            onValueChange = { onOptionsChange(options.copy(matchFilters = it)) },
            placeholder = "duration > 60 & !is_live",
        )
        OptionTextField(
            label = "Break match filters",
            value = options.breakMatchFilters,
            onValueChange = { onOptionsChange(options.copy(breakMatchFilters = it)) },
        )
        OptionTextField(
            label = "Extractor arguments",
            value = options.extractorArguments,
            onValueChange = { onOptionsChange(options.copy(extractorArguments = it)) },
            placeholder = "youtube:player_client=default",
            singleLine = false,
        )
        OptionTextField(
            label = "PO token",
            value = options.poToken,
            onValueChange = { onOptionsChange(options.copy(poToken = it)) },
            supportingText = "Stored with this task. Tokens are short-lived and context-bound.",
            singleLine = false,
        )
        OptionTextField(
            label = "JavaScript runtime",
            value = options.jsRuntime,
            onValueChange = { onOptionsChange(options.copy(jsRuntime = it)) },
            supportingText = "QuickJS is bundled. Other runtimes require a compatible path or name.",
        )
        OptionTextField(
            label = "TLS impersonation target",
            value = options.impersonate,
            onValueChange = { onOptionsChange(options.copy(impersonate = it)) },
            placeholder = "chrome",
            supportingText = "Requires an engine build with curl_cffi support.",
        )
        OptionTextField(
            label = "User agent",
            value = options.userAgent,
            onValueChange = { onOptionsChange(options.copy(userAgent = it)) },
            singleLine = false,
        )
        OptionTextField(
            label = "Referer",
            value = options.referer,
            onValueChange = { onOptionsChange(options.copy(referer = it)) },
        )
        OptionTextField(
            label = "HTTP headers",
            value = options.httpHeaders,
            onValueChange = { onOptionsChange(options.copy(httpHeaders = it)) },
            placeholder = "Accept-Language: en-US",
            supportingText = "One header per line.",
            singleLine = false,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OptionTextField(
                label = "Geo bypass country",
                value = options.geoBypassCountry,
                onValueChange = { onOptionsChange(options.copy(geoBypassCountry = it.uppercase().take(2))) },
                placeholder = "ID",
                modifier = Modifier.weight(1f),
            )
            NumberField(
                label = "Age limit",
                value = options.ageLimit,
                onValueChange = { onOptionsChange(options.copy(ageLimit = it)) },
                modifier = Modifier.weight(1f),
            )
        }
        SwitchOption(
            title = "Live from start",
            checked = options.liveFromStart,
            onCheckedChange = { onOptionsChange(options.copy(liveFromStart = it)) },
        )
        NumberField(
            label = "Wait for video seconds",
            value = options.waitForVideoSeconds,
            onValueChange = { onOptionsChange(options.copy(waitForVideoSeconds = it)) },
        )

        HorizontalDivider()
        SectionTitle("Custom arguments")
        OptionTextField(
            label = "Additional yt-dlp arguments",
            value = options.customArguments,
            onValueChange = { onOptionsChange(options.copy(customArguments = it)) },
            placeholder = "--no-mtime --write-comments",
            supportingText = "Dangerous execution and filesystem options are blocked.",
            singleLine = false,
        )
        if (options.mode == DownloadMode.CUSTOM) {
            OptionTextField(
                label = "Custom command arguments",
                value = options.customCommand,
                onValueChange = { onOptionsChange(options.copy(customCommand = it)) },
                placeholder = "-f bv*+ba/b -o %(title)s.%(ext)s {url}",
                supportingText = "Cassandra appends the URL when {url} is omitted.",
                singleLine = false,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SwitchOption(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun NumberField(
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

@Composable
private fun modeLabel(mode: DownloadMode): String {
    return stringResource(
        when (mode) {
            DownloadMode.VIDEO -> R.string.mode_video
            DownloadMode.AUDIO -> R.string.mode_audio
            DownloadMode.SUBTITLES -> R.string.mode_subtitles
            DownloadMode.CUSTOM -> R.string.mode_custom
        },
    )
}

@Composable
private fun presetLabel(preset: QualityPreset): String {
    return when (preset) {
        QualityPreset.BEST -> stringResource(R.string.quality_best)
        QualityPreset.P2160 -> "2160p"
        QualityPreset.P1440 -> "1440p"
        QualityPreset.P1080 -> "1080p"
        QualityPreset.P720 -> "720p"
        QualityPreset.P480 -> "480p"
        QualityPreset.P360 -> "360p"
        QualityPreset.DATA_SAVER -> stringResource(R.string.quality_data_saver)
        QualityPreset.COMPATIBILITY -> stringResource(R.string.quality_compatible)
        QualityPreset.CUSTOM_FORMAT -> stringResource(R.string.mode_custom)
    }
}

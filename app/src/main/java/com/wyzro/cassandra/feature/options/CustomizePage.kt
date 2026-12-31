package com.wyzro.cassandra.feature.options

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.CropAspect
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.LyricsMode
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.SponsorBlockMode
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.activeAdvancedDefaultCount
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.DownloadSections
import com.wyzro.cassandra.core.util.Urls
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.ConfigFieldDefault
import com.wyzro.cassandra.ui.ConfigPopup
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.FeatureDocsSummary
import com.wyzro.cassandra.ui.FeatureInfo
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.icons.filled.Bolt
import com.wyzro.cassandra.ui.icons.filled.Description
import com.wyzro.cassandra.ui.icons.filled.FolderOpen
import com.wyzro.cassandra.ui.icons.filled.Image
import com.wyzro.cassandra.ui.icons.filled.Subtitles
import com.wyzro.cassandra.ui.icons.filled.ViewAgenda

private enum class CustomizeChip {
    THUMBNAIL,
    CHAPTERS,
    SUBTITLES,
    SPONSORBLOCK,
    TRIM,
    TEMPLATE,
}

private val knownExtensions = listOf(
    ".mp4", ".mkv", ".webm", ".mov", ".m4a", ".mp3", ".opus", ".ogg",
    ".flac", ".wav", ".srt", ".vtt", ".ass",
)

/**
 * Template for a manually typed file name. The extension is added by
 * the download itself, percent signs are escaped for the template
 * engine, and path separators cannot leave the destination folder.
 */
internal fun manualFilenameTemplate(name: String): String {
    var base = name.trim()
    val lower = base.lowercase()
    knownExtensions.firstOrNull { lower.endsWith(it) }?.let { extension ->
        base = base.dropLast(extension.length)
    }
    val safe = base
        .replace("%", "%%")
        .replace('/', ' ')
        .replace('\\', ' ')
        .filterNot { it.isISOControl() }
        .trim()
    return if (safe.isBlank()) "" else "$safe.%(ext)s"
}

internal fun literalFilename(template: String): String? {
    if (!template.endsWith(".%(ext)s")) return null
    val base = template.dropLast(".%(ext)s".length)
    return if (base.replace("%%", "").contains('%')) {
        null
    } else {
        base.replace("%%", "%")
    }
}

/**
 * Full-page customize step: only what is commonly changed for one
 * download. Rare options stay in Settings defaults; this page shows
 * how many of those defaults are active instead of repeating them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomizePage(
    metadata: MediaMetadata?,
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    defaultOptions: DownloadOptions,
    folderLabel: String,
    onFolderPicked: (String, String) -> Unit,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    onApplyTemplate: (TemplateUi) -> Unit,
    whenContent: (@Composable () -> Unit)?,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onOpenFormat: () -> Unit,
    onOpenAdvancedOptions: () -> Unit,
    stateKey: String = "",
    downloadButton: @Composable () -> Unit,
) {
    var openChip by rememberSaveable(stateKey) {
        mutableStateOf<String?>(null)
    }
    var chipDraft by rememberSaveable(
        stateKey,
        stateSaver = DownloadOptionsSaver,
    ) {
        mutableStateOf(options)
    }
    com.wyzro.cassandra.ui.PredictiveBack(enabled = openChip == null) { onBack() }
    val context = LocalContext.current
    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            val label = runCatching {
                DocumentFile.fromTreeUri(context, uri)?.name
            }.getOrNull().orEmpty().ifBlank { uri.lastPathSegment.orEmpty() }
            onFolderPicked(uri.toString(), label)
        }
    }
    val defaultsActive = defaultOptions.activeAdvancedDefaultCount()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PageTopBar(
                title = stringResource(R.string.customize_title),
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
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(modifier = Modifier.widthIn(max = 680.dp)) {
                        downloadButton()
                    }
                }
            }
        },
    ) { padding ->
        AdaptivePage(modifier = Modifier.padding(padding)) { layout ->
            val scrollState = rememberSaveable(
                stateKey,
                saver = ScrollState.Saver,
            ) { ScrollState(0) }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(scrollState)
                    .padding(horizontal = layout.pagePadding, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (metadata != null && !metadata.isPlaylist) {
                    var titleText by rememberSaveable(stateKey, metadata.id) {
                        mutableStateOf(
                            options.metadataTitle.ifBlank { metadata.title },
                        )
                    }
                    OptionTextField(
                        label = stringResource(R.string.music_title),
                        value = titleText,
                        autoCorrectEnabled = true,
                        onValueChange = { value ->
                            titleText = value
                            onOptionsChange(
                                options.copy(
                                    metadataTitle = if (value == metadata.title) {
                                        ""
                                    } else {
                                        value
                                    },
                                ),
                            )
                        },
                        fieldDefault = ConfigFieldDefault(
                            text = metadata.title,
                            modified = titleText != metadata.title,
                            onReset = {
                                titleText = metadata.title
                                onOptionsChange(
                                    options.copy(metadataTitle = ""),
                                )
                            },
                        ),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        var creatorText by rememberSaveable(stateKey, metadata.id) {
                            mutableStateOf(
                                options.metadataArtist.ifBlank {
                                    metadata.uploader.ifBlank { metadata.channel }
                                },
                            )
                        }
                        OptionTextField(
                            label = stringResource(R.string.ui_creator),
                            value = creatorText,
                            autoCorrectEnabled = true,
                            onValueChange = { value ->
                                creatorText = value
                                val source = metadata.uploader
                                    .ifBlank { metadata.channel }
                                onOptionsChange(
                                    options.copy(
                                        metadataArtist = if (value == source) {
                                            ""
                                        } else {
                                            value
                                        },
                                    ),
                                )
                            },
                            modifier = Modifier.weight(1f),
                            fieldDefault = ConfigFieldDefault(
                                text = metadata.uploader
                                    .ifBlank { metadata.channel },
                                modified = creatorText != metadata.uploader
                                    .ifBlank { metadata.channel },
                                onReset = {
                                    val source = metadata.uploader
                                        .ifBlank { metadata.channel }
                                    creatorText = source
                                    onOptionsChange(
                                        options.copy(metadataArtist = ""),
                                    )
                                },
                            ),
                        )
                        ContainerField(
                            options = options,
                            defaultOptions = defaultOptions,
                            onOptionsChange = onOptionsChange,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    var filenameText by rememberSaveable(stateKey, metadata.id) {
                        mutableStateOf(
                            literalFilename(options.filenameTemplate)
                                ?: metadata.title,
                        )
                    }
                    OptionTextField(
                        label = stringResource(R.string.filename_label),
                        value = filenameText,
                        onValueChange = { value ->
                            filenameText = value
                            val template = if (
                                value.isBlank() || value.trim() == metadata.title
                            ) {
                                defaultOptions.filenameTemplate
                            } else {
                                manualFilenameTemplate(value)
                                    .ifBlank { defaultOptions.filenameTemplate }
                            }
                            onOptionsChange(
                                options.copy(filenameTemplate = template),
                            )
                        },
                        supportingText = stringResource(R.string.filename_hint),
                        fieldDefault = ConfigFieldDefault(
                            text = literalFilename(
                                defaultOptions.filenameTemplate,
                            ) ?: defaultOptions.filenameTemplate,
                            modified = options.filenameTemplate !=
                                defaultOptions.filenameTemplate,
                            onReset = {
                                filenameText = literalFilename(
                                    defaultOptions.filenameTemplate,
                                ) ?: metadata.title
                                onOptionsChange(
                                    options.copy(
                                        filenameTemplate =
                                            defaultOptions.filenameTemplate,
                                    ),
                                )
                            },
                        ),
                    )
                } else {
                    ContainerField(
                        options = options,
                        defaultOptions = defaultOptions,
                        onOptionsChange = onOptionsChange,
                    )
                }

                FormatSummaryRow(
                    options = options,
                    metadata = metadata,
                    onOptionsChange = onOptionsChange,
                    onChange = onOpenFormat,
                )

                Card(
                    onClick = { folderLauncher.launch(null) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Filled.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                stringResource(R.string.folder_label),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                folderLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                SectionTitle(stringResource(R.string.customize_section))
                Column(modifier = Modifier.fillMaxWidth()) {
                    CustomizeMenuRow(
                        label = stringResource(R.string.chip_thumbnail),
                        icon = Icons.Filled.Image,
                        activeCount = listOf(
                            !options.embedThumbnail,
                            options.writeThumbnail,
                            options.convertThumbnails.isNotBlank(),
                        ).count { it },
                        onClick = {
                            chipDraft = options
                            openChip = CustomizeChip.THUMBNAIL.name
                        },
                    )
                    CustomizeMenuRow(
                        label = stringResource(R.string.chip_chapters),
                        icon = Icons.Filled.ViewAgenda,
                        activeCount = listOf(
                            !options.embedChapters,
                            options.splitChapters,
                            options.removeChapters.isNotBlank(),
                        ).count { it },
                        onClick = {
                            chipDraft = options
                            openChip = CustomizeChip.CHAPTERS.name
                        },
                    )
                    CustomizeMenuRow(
                        label = stringResource(R.string.chip_subtitles),
                        icon = Icons.Filled.Subtitles,
                        activeCount = listOf(
                            options.writeSubtitles,
                            options.writeAutoSubtitles,
                            options.embedSubtitles,
                            options.subtitleLanguages != "en.*",
                            options.convertSubtitles.isNotBlank(),
                            options.burnSubtitles,
                        ).count { it },
                        onClick = {
                            chipDraft = options
                            openChip = CustomizeChip.SUBTITLES.name
                        },
                    )
                    CustomizeMenuRow(
                        label = stringResource(R.string.ui_sponsorblock),
                        icon = Icons.Filled.Bolt,
                        activeCount = listOf(
                            options.sponsorBlockMode != SponsorBlockMode.OFF,
                            options.sponsorBlockApi.isNotBlank(),
                        ).count { it },
                        onClick = {
                            chipDraft = options
                            openChip = CustomizeChip.SPONSORBLOCK.name
                        },
                    )
                    CustomizeMenuRow(
                        label = stringResource(R.string.chip_trim),
                        icon = Icons.Filled.Edit,
                        activeCount = listOf(
                            options.downloadSections.isNotBlank(),
                            options.cropAspect != CropAspect.OFF,
                            options.forceKeyframesAtCuts,
                        ).count { it },
                        onClick = {
                            chipDraft = options
                            openChip = CustomizeChip.TRIM.name
                        },
                    )
                    CustomizeMenuRow(
                        label = stringResource(R.string.ui_filename_template),
                        icon = Icons.Filled.Description,
                        activeCount = if (
                            options.filenameTemplate !=
                            defaultOptions.filenameTemplate
                        ) {
                            1
                        } else {
                            0
                        },
                        onClick = {
                            chipDraft = options
                            openChip = CustomizeChip.TEMPLATE.name
                        },
                    )
                }

                if (options.mode == DownloadMode.AUDIO) {
                    AudioMetadataFields(
                        options = options,
                        onOptionsChange = onOptionsChange,
                        defaultOptions = defaultOptions,
                    )
                }

                AccountAndTemplates(
                    options = options,
                    onOptionsChange = onOptionsChange,
                    cookieProfiles = cookieProfiles,
                    templates = templates,
                    onApplyTemplate = onApplyTemplate,
                    defaultOptions = defaultOptions,
                )

                if (whenContent != null) {
                    SectionTitle(stringResource(R.string.preview_when))
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        whenContent()
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            stringResource(R.string.customize_defaults_note),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (defaultsActive > 0) {
                            Text(
                                pluralStringResource(
                                    R.plurals.customize_defaults_active,
                                    defaultsActive,
                                    defaultsActive,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                CustomizeMenuRow(
                    label = stringResource(R.string.customize_open_advanced),
                    icon = Icons.Filled.Settings,
                    activeCount = 0,
                    onClick = onOpenAdvancedOptions,
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    when (openChip) {
        CustomizeChip.THUMBNAIL.name -> CustomizeConfigPage(
            title = stringResource(R.string.chip_thumbnail),
            onDismiss = { openChip = null },
            options = chipDraft,
            initialOptions = options,
            defaultOptions = defaultOptions,
            fieldLabelRes = listOf(
                R.string.ui_embed_thumbnail,
                R.string.ui_save_thumbnail_file,
                R.string.adv_convert_thumbnails,
            ),
            onDraftChange = { chipDraft = it },
            onSave = { saved ->
                onOptionsChange(saved)
                openChip = null
            },
        ) {
            val options = chipDraft
            val onOptionsChange: (DownloadOptions) -> Unit = { chipDraft = it }
            SwitchOption(
                title = stringResource(R.string.ui_embed_thumbnail),
                checked = options.embedThumbnail,
                onCheckedChange = {
                    onOptionsChange(options.copy(embedThumbnail = it))
                },
            )
            SwitchOption(
                title = stringResource(R.string.ui_save_thumbnail_file),
                checked = options.writeThumbnail,
                onCheckedChange = {
                    onOptionsChange(options.copy(writeThumbnail = it))
                },
            )
            val offLabel = stringResource(R.string.adv_off)
            DropdownField(
                label = stringResource(R.string.adv_convert_thumbnails),
                value = options.convertThumbnails,
                options = listOf("", "jpg", "png", "webp", "none"),
                optionLabel = { if (it.isBlank()) offLabel else it.uppercase() },
                onValueChange = {
                    onOptionsChange(options.copy(convertThumbnails = it))
                },
            )
        }
        CustomizeChip.CHAPTERS.name -> CustomizeConfigPage(
            title = stringResource(R.string.chip_chapters),
            onDismiss = { openChip = null },
            options = chipDraft,
            initialOptions = options,
            defaultOptions = defaultOptions,
            fieldLabelRes = listOf(
                R.string.ui_embed_chapters,
                R.string.ui_split_by_chapters,
                R.string.ui_remove_chapters,
            ),
            onDraftChange = { chipDraft = it },
            onSave = { saved ->
                onOptionsChange(saved)
                openChip = null
            },
        ) {
            val options = chipDraft
            val onOptionsChange: (DownloadOptions) -> Unit = { chipDraft = it }
            FeatureDocsSummary(
                FeatureInfo(
                    title = stringResource(R.string.info_chapters_title),
                    body = stringResource(R.string.info_chapters_body),
                ),
            )
            SwitchOption(
                title = stringResource(R.string.ui_embed_chapters),
                checked = options.embedChapters,
                onCheckedChange = {
                    onOptionsChange(options.copy(embedChapters = it))
                },
            )
            SwitchOption(
                title = stringResource(R.string.ui_split_by_chapters),
                checked = options.splitChapters,
                onCheckedChange = {
                    onOptionsChange(options.copy(splitChapters = it))
                },
            )
            OptionTextField(
                label = stringResource(R.string.ui_remove_chapters),
                value = options.removeChapters,
                onValueChange = {
                    onOptionsChange(options.copy(removeChapters = it))
                },
                placeholder = "intro|outro",
            )
        }
        CustomizeChip.SUBTITLES.name -> CustomizeConfigPage(
            title = stringResource(R.string.chip_subtitles),
            onDismiss = { openChip = null },
            options = chipDraft,
            initialOptions = options,
            defaultOptions = defaultOptions,
            fieldLabelRes = listOf(
                R.string.download_subtitles,
                R.string.ui_download_automatic_captions,
                R.string.ui_embed_subtitles,
                R.string.ui_subtitle_languages,
                R.string.ui_subtitle_format,
                R.string.ui_convert_subtitles,
                R.string.edit_burn_subtitles,
            ),
            onDraftChange = { chipDraft = it },
            onSave = { saved ->
                onOptionsChange(saved)
                openChip = null
            },
        ) {
            val options = chipDraft
            val onOptionsChange: (DownloadOptions) -> Unit = { chipDraft = it }
            FeatureDocsSummary(
                FeatureInfo(
                    title = stringResource(R.string.info_subtitles_title),
                    body = stringResource(R.string.info_subtitles_body),
                ),
            )
            if (metadata != null && metadata.subtitles.isNotEmpty()) {
                SubtitleLanguagePicker(
                    tracks = metadata.subtitles,
                    options = options,
                    onOptionsChange = onOptionsChange,
                    defaultOptions = defaultOptions,
                    inlinePicker = true,
                )
            }
            SwitchOption(
                title = stringResource(R.string.download_subtitles),
                checked = options.writeSubtitles,
                onCheckedChange = {
                    onOptionsChange(options.copy(writeSubtitles = it))
                },
            )
            SwitchOption(
                title = stringResource(R.string.ui_download_automatic_captions),
                checked = options.writeAutoSubtitles,
                onCheckedChange = {
                    onOptionsChange(options.copy(writeAutoSubtitles = it))
                },
            )
            SwitchOption(
                title = stringResource(R.string.ui_embed_subtitles),
                checked = options.embedSubtitles,
                onCheckedChange = {
                    onOptionsChange(options.copy(embedSubtitles = it))
                },
            )
            OptionTextField(
                label = stringResource(R.string.ui_subtitle_languages),
                value = options.subtitleLanguages,
                onValueChange = {
                    onOptionsChange(options.copy(subtitleLanguages = it))
                },
                placeholder = "en.*,id.*",
            )
            OptionTextField(
                label = stringResource(R.string.ui_subtitle_format),
                value = options.subtitleFormat,
                onValueChange = {
                    onOptionsChange(options.copy(subtitleFormat = it))
                },
            )
            val offLabel = stringResource(R.string.adv_off)
            DropdownField(
                label = stringResource(R.string.ui_convert_subtitles),
                value = options.convertSubtitles,
                options = listOf("", "srt", "vtt", "ass", "lrc"),
                optionLabel = { if (it.isBlank()) offLabel else it.uppercase() },
                onValueChange = {
                    onOptionsChange(options.copy(convertSubtitles = it))
                },
            )
            SwitchOption(
                title = stringResource(R.string.edit_burn_subtitles),
                subtitle = stringResource(R.string.edit_burn_subtitles_sub),
                checked = options.burnSubtitles,
                onCheckedChange = {
                    onOptionsChange(options.copy(burnSubtitles = it))
                },
            )
        }
        CustomizeChip.SPONSORBLOCK.name -> CustomizeConfigPage(
            title = stringResource(R.string.ui_sponsorblock),
            onDismiss = { openChip = null },
            options = chipDraft,
            initialOptions = options,
            defaultOptions = defaultOptions,
            fieldLabelRes = listOf(
                R.string.ui_sponsorblock,
                R.string.ui_sponsorblock_categories,
                R.string.ui_sponsorblock_api,
                R.string.adv_sponsorblock_chapter_title,
                R.string.edit_preview_segments,
            ),
            onDraftChange = { chipDraft = it },
            onSave = { saved ->
                onOptionsChange(saved)
                openChip = null
            },
        ) {
            val options = chipDraft
            val onOptionsChange: (DownloadOptions) -> Unit = { chipDraft = it }
            FeatureDocsSummary(
                FeatureInfo(
                    title = stringResource(R.string.info_sponsorblock_title),
                    body = stringResource(R.string.info_sponsorblock_body),
                    docsUrl = "https://github.com/ajayyy/SponsorBlock",
                ),
            )
            DropdownField(
                label = stringResource(R.string.ui_sponsorblock),
                value = options.sponsorBlockMode,
                options = SponsorBlockMode.entries,
                optionLabel = {
                    it.name.lowercase().replaceFirstChar { char ->
                        char.uppercase()
                    }
                },
                onValueChange = {
                    onOptionsChange(options.copy(sponsorBlockMode = it))
                },
            )
            OptionTextField(
                label = stringResource(R.string.ui_sponsorblock_categories),
                value = options.sponsorBlockCategories,
                onValueChange = {
                    onOptionsChange(options.copy(sponsorBlockCategories = it))
                },
            )
            OptionTextField(
                label = stringResource(R.string.ui_sponsorblock_api),
                value = options.sponsorBlockApi,
                onValueChange = {
                    onOptionsChange(options.copy(sponsorBlockApi = it))
                },
                placeholder = "https://sponsor.ajay.app",
                keyboardType = KeyboardType.Uri,
            )
            OptionTextField(
                label = stringResource(R.string.adv_sponsorblock_chapter_title),
                value = options.sponsorBlockChapterTitle,
                onValueChange = {
                    onOptionsChange(
                        options.copy(sponsorBlockChapterTitle = it),
                    )
                },
                placeholder = "[SponsorBlock]: %(category_names)l",
            )
            SwitchOption(
                title = stringResource(R.string.edit_preview_segments),
                subtitle = stringResource(R.string.edit_preview_segments_sub),
                checked = options.previewSegments,
                onCheckedChange = {
                    onOptionsChange(options.copy(previewSegments = it))
                },
            )
        }
        CustomizeChip.TRIM.name -> CustomizeConfigPage(
            title = stringResource(R.string.chip_trim),
            onDismiss = { openChip = null },
            options = chipDraft,
            initialOptions = options,
            defaultOptions = defaultOptions,
            fieldLabelRes = listOf(R.string.edit_trim_ranges, R.string.edit_crop, R.string.ui_force_keyframes_at_cuts),
            onDraftChange = { chipDraft = it },
            onSave = { saved ->
                onOptionsChange(saved)
                openChip = null
            },
        ) {
            val options = chipDraft
            val onOptionsChange: (DownloadOptions) -> Unit = { chipDraft = it }
            val trimError = DownloadSections.validationError(
                options.downloadSections,
            )
            OptionTextField(
                label = stringResource(R.string.edit_trim_ranges),
                value = options.downloadSections,
                onValueChange = {
                    onOptionsChange(options.copy(downloadSections = it))
                },
                placeholder = "*00:01:00-00:02:30; *00:05:00-inf",
                supportingText = trimError
                    ?: stringResource(R.string.edit_trim_ranges_sub),
                singleLine = false,
                isError = trimError != null,
            )
            val offLabel = stringResource(R.string.adv_off)
            DropdownField(
                label = stringResource(R.string.edit_crop),
                value = options.cropAspect,
                options = CropAspect.entries,
                optionLabel = { aspect ->
                    when (aspect) {
                        CropAspect.OFF -> offLabel
                        CropAspect.RATIO_16_9 -> "16:9"
                        CropAspect.RATIO_9_16 -> "9:16"
                        CropAspect.RATIO_1_1 -> "1:1"
                        CropAspect.RATIO_4_3 -> "4:3"
                    }
                },
                onValueChange = {
                    onOptionsChange(options.copy(cropAspect = it))
                },
                supportingText = stringResource(R.string.edit_crop_sub),
            )
            SwitchOption(
                title = stringResource(R.string.ui_force_keyframes_at_cuts),
                checked = options.forceKeyframesAtCuts,
                onCheckedChange = {
                    onOptionsChange(options.copy(forceKeyframesAtCuts = it))
                },
            )
        }
        CustomizeChip.TEMPLATE.name -> CustomizeConfigPage(
            title = stringResource(R.string.ui_filename_template),
            onDismiss = { openChip = null },
            options = chipDraft,
            initialOptions = options,
            defaultOptions = defaultOptions,
            fieldLabelRes = listOf(R.string.ui_filename_template),
            onDraftChange = { chipDraft = it },
            onSave = { saved ->
                onOptionsChange(saved)
                openChip = null
            },
        ) {
            val options = chipDraft
            val onOptionsChange: (DownloadOptions) -> Unit = { chipDraft = it }
            val templateError = Arguments.validateFilenameTemplate(
                options.filenameTemplate,
            )
            OptionTextField(
                label = stringResource(R.string.ui_filename_template),
                value = options.filenameTemplate,
                onValueChange = {
                    onOptionsChange(options.copy(filenameTemplate = it))
                },
                supportingText = templateError.orEmpty(),
                singleLine = false,
                isError = templateError != null,
            )
            listOf(
                "%(title).180B [%(id)s].%(ext)s",
                "%(title)s.%(ext)s",
                "%(uploader)s - %(title)s.%(ext)s",
                "%(upload_date)s %(title)s.%(ext)s",
            ).forEach { template ->
                TextButton(
                    onClick = {
                        onOptionsChange(
                            options.copy(filenameTemplate = template),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        template,
                    )
                }
            }
        }
    }
}

@Composable
private fun ContainerField(
    options: DownloadOptions,
    defaultOptions: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (options.mode) {
        DownloadMode.AUDIO -> DropdownField(
            label = stringResource(R.string.audio_format),
            value = options.audioFormat,
            options = listOf("m4a", "mp3", "opus", "ogg", "flac", "wav", "best"),
            optionLabel = { it.uppercase() },
            onValueChange = { onOptionsChange(options.copy(audioFormat = it)) },
            modifier = modifier,
            fieldDefault = ConfigFieldDefault(
                text = defaultOptions.audioFormat.uppercase(),
                modified = options.audioFormat != defaultOptions.audioFormat,
                onReset = {
                    onOptionsChange(
                        options.copy(audioFormat = defaultOptions.audioFormat),
                    )
                },
            ),
        )
        DownloadMode.SUBTITLES -> DropdownField(
            label = stringResource(R.string.ui_subtitle_format),
            value = options.subtitleFormat,
            options = listOf("srt/best", "srt", "vtt", "ass", "lrc", "best"),
            optionLabel = { it },
            onValueChange = {
                onOptionsChange(options.copy(subtitleFormat = it))
            },
            modifier = modifier,
            fieldDefault = ConfigFieldDefault(
                text = defaultOptions.subtitleFormat,
                modified = options.subtitleFormat !=
                    defaultOptions.subtitleFormat,
                onReset = {
                    onOptionsChange(
                        options.copy(
                            subtitleFormat = defaultOptions.subtitleFormat,
                        ),
                    )
                },
            ),
        )
        else -> {
            val defaultLabel = stringResource(R.string.container_default)
            DropdownField(
                label = stringResource(R.string.container_label),
                value = if (
                    options.mergeOutputFormat == defaultOptions.mergeOutputFormat
                ) {
                    ""
                } else {
                    options.mergeOutputFormat
                },
                options = listOf("", "mp4", "mkv", "webm", "mov"),
                optionLabel = {
                    if (it.isBlank()) defaultLabel else it.uppercase()
                },
                onValueChange = {
                    onOptionsChange(
                        options.copy(
                            mergeOutputFormat = it.ifBlank {
                                defaultOptions.mergeOutputFormat
                            },
                        ),
                    )
                },
                modifier = modifier,
                fieldDefault = ConfigFieldDefault(
                    text = defaultOptions.mergeOutputFormat.uppercase(),
                    modified = options.mergeOutputFormat !=
                        defaultOptions.mergeOutputFormat,
                    onReset = {
                        onOptionsChange(
                            options.copy(
                                mergeOutputFormat =
                                    defaultOptions.mergeOutputFormat,
                            ),
                        )
                    },
                ),
            )
        }
    }
}

@Composable
private fun AudioMetadataFields(
    options: DownloadOptions,
    onOptionsChange: (DownloadOptions) -> Unit,
    defaultOptions: DownloadOptions,
) {
    val lyricsLabels = mapOf(
        LyricsMode.OFF to stringResource(R.string.music_lyrics_off),
        LyricsMode.EMBED to stringResource(R.string.music_lyrics_embed),
        LyricsMode.SIDECAR to stringResource(R.string.music_lyrics_sidecar),
        LyricsMode.BOTH to stringResource(R.string.music_lyrics_both),
    )
    DownloadOptionsDefaultScope(
        defaults = defaultOptions,
        current = options,
        onCurrentChange = onOptionsChange,
    ) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle(stringResource(R.string.music_section))
        DropdownField(
            label = stringResource(R.string.music_lyrics),
            value = options.lyricsMode,
            options = LyricsMode.entries,
            optionLabel = { lyricsLabels.getValue(it) },
            onValueChange = { onOptionsChange(options.copy(lyricsMode = it)) },
        )
        OptionTextField(
            label = stringResource(R.string.music_album),
            value = options.metadataAlbum,
            onValueChange = {
                onOptionsChange(options.copy(metadataAlbum = it))
            },
            autoCorrectEnabled = true,
        )
        val coverInvalid = options.coverArtUrl.isNotBlank() &&
            !Urls.isValidCoverArtUrl(options.coverArtUrl)
        OptionTextField(
            label = stringResource(R.string.music_cover_url),
            value = options.coverArtUrl,
            onValueChange = {
                onOptionsChange(options.copy(coverArtUrl = it))
            },
            placeholder = "https://",
            supportingText = if (coverInvalid) {
                stringResource(R.string.music_cover_url_invalid)
            } else {
                ""
            },
            isError = coverInvalid,
            keyboardType = KeyboardType.Uri,
        )
    }
    }
}

@Composable
private fun CustomizeMenuRow(
    label: String,
    icon: ImageVector?,
    activeCount: Int,
    onClick: () -> Unit,
) {
    // Denser than the large Settings rows: the icon sits on the page
    // margin and the row stays a comfortable 56dp touch target, growing
    // with wrapped text at large font scales.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon ?: Icons.Filled.Settings,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        if (activeCount > 0) {
            Spacer(Modifier.width(16.dp))
            Text(
                activeCount.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun CustomizeConfigPage(
    title: String,
    onDismiss: () -> Unit,
    options: DownloadOptions,
    initialOptions: DownloadOptions,
    defaultOptions: DownloadOptions,
    fieldLabelRes: List<Int>,
    onDraftChange: (DownloadOptions) -> Unit,
    onSave: (DownloadOptions) -> Unit,
    content: @Composable () -> Unit,
) {
    val fields = allConfigFields.filter { it.labelRes in fieldLabelRes }
    ConfigPopup(
        title = title,
        subtitle = stringResource(R.string.customize_title),
        dirty = options != initialOptions,
        modifiedCount = modifiedFieldCount(fields, defaultOptions, options),
        validationError = validateFullOptions(options, initialOptions),
        onReset = { onDraftChange(resetFields(fields, defaultOptions, options)) },
        onCancel = onDismiss,
        onSave = { onSave(options) },
    ) {
        DownloadOptionsDefaultScope(
            defaults = defaultOptions,
            current = options,
            onCurrentChange = onDraftChange,
        ) {
            content()
        }
    }
}

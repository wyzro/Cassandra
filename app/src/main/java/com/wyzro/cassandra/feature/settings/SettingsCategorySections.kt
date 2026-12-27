package com.wyzro.cassandra.feature.settings

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.model.activeAdvancedDefaultCount
import com.wyzro.cassandra.core.settings.AppearanceSettings
import com.wyzro.cassandra.core.settings.DestinationSettings
import com.wyzro.cassandra.core.settings.EngineSettings
import com.wyzro.cassandra.core.settings.GeneralSettings
import com.wyzro.cassandra.core.settings.PrivacySettings
import com.wyzro.cassandra.core.settings.QueueSettings
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.ui.BackgroundActivity
import com.wyzro.cassandra.ui.FeatureInfoRow
import com.wyzro.cassandra.ui.OptionTextField
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingActions
import com.wyzro.cassandra.ui.SettingDropdown
import com.wyzro.cassandra.ui.SettingField
import com.wyzro.cassandra.ui.SettingNote
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingSlider
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.icons.filled.Archive
import com.wyzro.cassandra.ui.icons.filled.BatteryChargingFull
import com.wyzro.cassandra.ui.icons.filled.Bolt
import com.wyzro.cassandra.ui.icons.filled.Checklist
import com.wyzro.cassandra.ui.icons.filled.Cookie
import com.wyzro.cassandra.ui.icons.filled.DarkMode
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.Engineering
import com.wyzro.cassandra.ui.icons.filled.FolderOpen
import com.wyzro.cassandra.ui.icons.filled.History
import com.wyzro.cassandra.ui.icons.filled.Image
import com.wyzro.cassandra.ui.icons.filled.Language
import com.wyzro.cassandra.ui.icons.filled.Link
import com.wyzro.cassandra.ui.icons.filled.Movie
import com.wyzro.cassandra.ui.icons.filled.MusicNote
import com.wyzro.cassandra.ui.icons.filled.OpenInNew
import com.wyzro.cassandra.ui.icons.filled.Palette
import com.wyzro.cassandra.ui.icons.filled.Schedule
import com.wyzro.cassandra.ui.icons.filled.Storage
import com.wyzro.cassandra.ui.icons.filled.Subtitles
import com.wyzro.cassandra.ui.icons.filled.Terminal
import com.wyzro.cassandra.ui.icons.filled.ViewAgenda
import com.wyzro.cassandra.ui.icons.filled.Visibility
import com.wyzro.cassandra.ui.icons.filled.VisibilityOff
import com.wyzro.cassandra.ui.icons.filled.WarningAmber
import com.wyzro.cassandra.ui.icons.filled.Wifi
import com.wyzro.cassandra.ui.icons.filled.Circle
import com.wyzro.cassandra.ui.theme.ThemePreset
import com.wyzro.cassandra.ui.icons.filled.Circle
import com.wyzro.cassandra.ui.theme.ThemePresets
import com.wyzro.cassandra.ui.theme.cassandraColorScheme
import com.wyzro.cassandra.ui.theme.resolveThemePreset
import kotlinx.coroutines.delay

@Composable
internal fun SettingsSearchField(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
) {
    StockSearchField(
        value = searchQuery,
        onValueChange = onSearchQueryChange,
        modifier = Modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.settings_search_placeholder),
        leadingIcon = {
            Icon(Icons.Filled.Search, contentDescription = null)
        },
        trailingIcon = {
            if (searchQuery.isNotBlank()) {
                IconButton(onClick = { onSearchQueryChange("") }) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(
                            R.string.settings_search_clear,
                        ),
                    )
                }
            }
        },
    )
}

@Composable
internal fun SettingsCategoryList(
    onCategorySelected: (String) -> Unit,
    cookieCount: Int = 0,
    onOpenCookieProfiles: () -> Unit = {},
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsCategory.entries.forEach { category ->
            SettingRow(
                icon = categoryIcon(category),
                title = categoryLabel(category),
                subtitle = if (category == SettingsCategory.COOKIES && cookieCount > 0) {
                    stringResource(R.string.cookies_saved_count, cookieCount)
                } else {
                    categorySubtitle(category)
                },
                onClick = {
                    if (category == SettingsCategory.COOKIES) {
                        onOpenCookieProfiles()
                    } else {
                        onCategorySelected(category.name)
                    }
                },
            )
        }
    }
}

private fun categoryIcon(category: SettingsCategory) = when (category) {
    SettingsCategory.DOWNLOADS -> Icons.Filled.Download
    SettingsCategory.STORAGE -> Icons.Filled.Storage
    SettingsCategory.APPEARANCE -> Icons.Filled.Palette
    SettingsCategory.COOKIES -> Icons.Filled.Cookie
    SettingsCategory.PRIVACY -> Icons.Filled.Lock
    SettingsCategory.ADVANCED -> Icons.Filled.Build
    SettingsCategory.BACKUP -> Icons.Filled.Archive
    SettingsCategory.ABOUT -> Icons.Filled.Info
}

@Composable
internal fun SettingsSearchResults(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onCategorySelected: (String) -> Unit,
    onOpenCookieProfiles: () -> Unit,
    onOpenAdvancedDefaults: () -> Unit = {},
) {
    val searchEntries = settingsSearchEntries.map { it to stringResource(it.titleRes) }
    val normalizedQuery = searchQuery.trim().lowercase()
    val matchingEntries = searchEntries.filter { (entry, title) ->
        title.lowercase().contains(normalizedQuery) ||
            entry.keywords.contains(normalizedQuery)
    }
    if (matchingEntries.isEmpty()) {
        SettingNote(
            text = stringResource(R.string.settings_no_results, searchQuery.trim()),
        )
    } else {
        Column(modifier = Modifier.fillMaxWidth()) {
            matchingEntries.forEach { (entry, title) ->
                SettingRow(
                    icon = categoryIcon(entry.category),
                    title = title,
                    subtitle = categoryLabel(entry.category),
                    onClick = {
                        onSearchQueryChange("")
                        if (entry.opensCookieProfiles) {
                            onOpenCookieProfiles()
                        } else if (entry.opensAdvancedDefaults) {
                            onCategorySelected(entry.category.name)
                            onOpenAdvancedDefaults()
                        } else {
                            onCategorySelected(entry.category.name)
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun SettingsDestinationSection(
    destination: DestinationSettings,
    onDestinationTargetChange: (String) -> Unit,
    destinationLauncher: ManagedActivityResultLauncher<Uri?, Uri?>,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.settings_section_destination))
    Column(modifier = Modifier.fillMaxWidth()) {
        DestinationRow(
            icon = Icons.Filled.FolderOpen,
            title = stringResource(R.string.ui_download_folder),
            subtitle = destination.destinationLabel,
            resetTitle = if (destination.destinationUri.isNotBlank()) {
                stringResource(R.string.ui_use_download_cassandra)
            } else {
                null
            },
            onPick = {
                onDestinationTargetChange("default")
                destinationLauncher.launch(null)
            },
            onReset = {
                actions.updateSettings {
                    it.copy(
                        destinationUri = "",
                        destinationLabel = "Download/Cassandra",
                    )
                }
            },
        )
        DestinationRow(
            icon = Icons.Filled.Movie,
            title = stringResource(R.string.ui_video_folder),
            subtitle = destination.videoDestinationLabel.ifBlank {
                stringResource(R.string.ui_same_as_download_folder)
            },
            resetTitle = if (destination.videoDestinationUri.isNotBlank()) {
                stringResource(R.string.ui_use_download_folder_for_video)
            } else {
                null
            },
            onPick = {
                onDestinationTargetChange("video")
                destinationLauncher.launch(null)
            },
            onReset = {
                actions.updateSettings {
                    it.copy(videoDestinationUri = "", videoDestinationLabel = "")
                }
            },
        )
        DestinationRow(
            icon = Icons.Filled.MusicNote,
            title = stringResource(R.string.ui_audio_folder),
            subtitle = destination.audioDestinationLabel.ifBlank {
                stringResource(R.string.ui_same_as_download_folder)
            },
            resetTitle = if (destination.audioDestinationUri.isNotBlank()) {
                stringResource(R.string.ui_use_download_folder_for_audio)
            } else {
                null
            },
            onPick = {
                onDestinationTargetChange("audio")
                destinationLauncher.launch(null)
            },
            onReset = {
                actions.updateSettings {
                    it.copy(audioDestinationUri = "", audioDestinationLabel = "")
                }
            },
        )
    }
}

@Composable
internal fun SettingsAdvancedDefaultsSection(
    defaultOptions: DownloadOptions,
    onOpenAdvancedDefaults: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingRow(
            icon = Icons.Filled.Terminal,
            title = stringResource(R.string.preview_advanced),
            subtitle = stringResource(
                R.string.settings_advanced_defaults_sub,
            ),
            value = defaultOptions.activeAdvancedDefaultCount()
                .takeIf { it > 0 }
                ?.let { stringResource(R.string.adv_active_count, it) }
                .orEmpty(),
            onClick = onOpenAdvancedDefaults,
        )
    }
}

@Composable
internal fun SettingsDefaultsSection(
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    resources: Resources,
    defaultOptions: DownloadOptions,
    onDefaultOptionsChange: (DownloadOptions) -> Unit,
    showDefaultOptions: Boolean,
    onShowDefaultOptionsChange: (Boolean) -> Unit,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.settings_section_defaults))
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingRow(
            icon = Icons.Filled.Download,
            title = stringResource(R.string.ui_default_download_options),
            value = if (showDefaultOptions) {
                stringResource(R.string.settings_hide)
            } else {
                stringResource(R.string.ui_edit)
            },
            onClick = { onShowDefaultOptionsChange(!showDefaultOptions) },
        )
    }
    if (showDefaultOptions) {
        // The editor is a form, so it stays on the page surface below the
        // group instead of nesting outlined fields inside a tonal card.
        Column(modifier = Modifier.fillMaxWidth()) {
            DownloadOptionsEditor(
                options = defaultOptions,
                onOptionsChange = onDefaultOptionsChange,
                cookieProfiles = cookieProfiles,
                templates = templates,
                showAdvanced = false,
                onApplyTemplate = { template ->
                    val candidate = defaultOptions.applyTemplate(template)
                    val error = Arguments.validateOptions(candidate)
                    if (error != null) {
                        actions.showMessage(error)
                    } else {
                        onDefaultOptionsChange(candidate)
                    }
                },
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                SettingActions {
                    action { modifier ->
                        FilledTonalButton(
                            onClick = { onDefaultOptionsChange(DownloadOptions()) },
                            modifier = modifier,
                        ) {
                            Text(stringResource(R.string.ui_reset))
                        }
                    }
                    action { modifier ->
                        Button(
                            onClick = {
                                val error = Arguments.validateOptions(defaultOptions)
                                if (error != null) {
                                    actions.showMessage(error)
                                } else {
                                    actions.updateSettings {
                                        it.copy(
                                            defaultOptions = defaultOptions,
                                        )
                                    }
                                    actions.showMessage(resources.getString(R.string.ui_default_options_saved))
                                }
                            },
                            modifier = modifier,
                        ) {
                            Text(stringResource(R.string.ui_save_defaults))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackgroundActivityRow() {
    val context = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val allowed = remember(resumeTick) { BackgroundActivity.isAllowed(context) }
    SettingRow(
        icon = if (allowed) {
            Icons.Filled.Bolt
        } else {
            Icons.Filled.WarningAmber
        },
        title = stringResource(R.string.background_activity),
        subtitle = stringResource(R.string.background_activity_sub),
        value = stringResource(
            if (allowed) {
                R.string.background_allowed
            } else {
                R.string.background_restricted
            },
        ),
        onClick = if (allowed) {
            null
        } else {
            { BackgroundActivity.request(context) }
        },
    )
}

@Composable
internal fun SettingsDownloadsBehaviorSection(
    queue: QueueSettings,
    general: GeneralSettings,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.settings_section_queue_only))
    Column(modifier = Modifier.fillMaxWidth()) {
        BackgroundActivityRow()
        SettingSlider(
            icon = Icons.Filled.Checklist,
            title = stringResource(R.string.settings_concurrent_downloads_title),
            subtitle = stringResource(R.string.ui_higher_values_can_slow_each_download_and_increas),
            valueLabel = queue.maxConcurrentDownloads.toString(),
            value = queue.maxConcurrentDownloads.toFloat(),
            onValueChange = { value ->
                actions.updateSettings {
                    it.copy(
                        maxConcurrentDownloads = value.toInt().coerceIn(1, 5),
                    )
                }
            },
            valueRange = 1f..5f,
            steps = 3,
        )
        SettingSwitch(
            icon = Icons.Filled.BatteryChargingFull,
            title = stringResource(R.string.ui_charging_only_by_default),
            checked = queue.chargingOnly,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(chargingOnly = checked) }
            },
        )
    }
    SectionTitle(stringResource(R.string.settings_section_quick_download))
    val presetLabels = QualityPreset.entries.associateWith {
        com.wyzro.cassandra.feature.options.presetLabel(it)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingDropdown(
            icon = Icons.Filled.Star,
            title = stringResource(R.string.ui_quick_download_quality),
            value = runCatching {
                QualityPreset.valueOf(general.quickDownloadPreset)
            }.getOrDefault(QualityPreset.BEST),
            options = QualityPreset.entries
                .filter { it != QualityPreset.CUSTOM_FORMAT },
            optionLabel = { preset -> presetLabels.getValue(preset) },
            onValueChange = { preset ->
                actions.updateSettings {
                    it.copy(quickDownloadPreset = preset.name)
                }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Bolt,
            title = stringResource(R.string.ui_ask_before_quick_download),
            subtitle = stringResource(R.string.ui_show_format_choices_when_another_app_shares_a_li),
            checked = general.askBeforeQuickDownload,
            onCheckedChange = { checked ->
                actions.updateSettings {
                    it.copy(askBeforeQuickDownload = checked)
                }
            },
        )
    }
    SectionTitle(stringResource(R.string.settings_section_network))
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingSwitch(
            icon = Icons.Filled.Wifi,
            title = stringResource(R.string.ui_wi_fi_only_by_default),
            checked = queue.wifiOnly,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(wifiOnly = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Link,
            title = stringResource(R.string.ui_allow_metered_networks),
            checked = queue.meteredAllowed,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(meteredAllowed = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Wifi,
            title = stringResource(R.string.settings_auto_wifi_heavy),
            subtitle = stringResource(R.string.settings_auto_wifi_heavy_sub),
            checked = queue.autoWifiForHeavy,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(autoWifiForHeavy = checked) }
            },
        )
    }
    SectionTitle(stringResource(R.string.settings_section_retry))
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingSwitch(
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.ui_automatic_retry),
            checked = queue.autoRetry,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(autoRetry = checked) }
            },
        )
        if (queue.autoRetry) {
            SettingDropdown(
                icon = Icons.Filled.Refresh,
                title = stringResource(R.string.ui_maximum_automatic_retries),
                value = queue.maxAutoRetries,
                options = listOf(1, 2, 3, 5, 8, 10),
                optionLabel = { it.toString() },
                onValueChange = { value ->
                    actions.updateSettings {
                        it.copy(maxAutoRetries = value)
                    }
                },
            )
        }
    }
}

@Composable
internal fun SettingsStorageLimitsSection(
    queue: QueueSettings,
    privacy: PrivacySettings,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.storage_limits))
    Column(modifier = Modifier.fillMaxWidth()) {
        FeatureInfoRow(
            title = stringResource(R.string.info_storage_budget_title),
            body = stringResource(R.string.info_storage_budget_body),
        )
        SettingDropdown(
            icon = Icons.Filled.Storage,
            title = stringResource(R.string.settings_storage_budget_title),
            subtitle = stringResource(R.string.settings_storage_budget_hint),
            value = privacy.storageBudgetGb,
            options = listOf(0, 2, 5, 10, 20, 50, 100),
            optionLabel = { value ->
                if (value == 0) {
                    stringResource(R.string.adv_off)
                } else {
                    stringResource(R.string.settings_option_gb, value)
                }
            },
            onValueChange = { value ->
                actions.updateSettings { it.copy(storageBudgetGb = value) }
            },
        )
        SettingDropdown(
            icon = Icons.Filled.Schedule,
            title = stringResource(R.string.settings_retention_title),
            subtitle = stringResource(R.string.settings_retention_hint),
            value = privacy.retentionDays,
            options = listOf(0, 7, 30, 90, 180, 365),
            optionLabel = { value ->
                if (value == 0) {
                    stringResource(R.string.adv_off)
                } else {
                    stringResource(R.string.settings_option_days, value)
                }
            },
            onValueChange = { value ->
                actions.updateSettings { it.copy(retentionDays = value) }
            },
        )
    }
}

@Composable
internal fun SettingsAppearanceSection(
    appearance: AppearanceSettings,
    context: Context,
    actions: SettingsActions,
) {
    val dynamicColorAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var language by remember { mutableStateOf(AppLanguage.current(context)) }
    val systemLabel = stringResource(R.string.language_system)
    val englishLabel = stringResource(R.string.language_english)
    val indonesianLabel = stringResource(R.string.language_indonesian)
    // One rhythm for the page: the preview, then each titled group.
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppearancePreview()

        SectionTitle(stringResource(R.string.ui_theme))
        Column(modifier = Modifier.fillMaxWidth()) {
            PaletteSelector(
                appearance = appearance,
                dynamicAvailable = dynamicColorAvailable,
                onSelectPreset = { preset ->
                    actions.updateSettings {
                        it.copy(
                            seedColorArgb = preset.primaryArgb,
                            dynamicColor = false,
                        )
                    }
                },
                onSelectWallpaper = {
                    actions.updateSettings { it.copy(dynamicColor = true) }
                },
            )
            SettingDropdown(
                icon = Icons.Filled.DarkMode,
                title = stringResource(R.string.appearance_theme_mode),
                value = appearance.themeMode,
                options = ThemeMode.entries,
                optionLabel = { mode -> themeModeLabel(mode) },
                onValueChange = { mode ->
                    actions.updateSettings { it.copy(themeMode = mode) }
                },
            )
        }

        SectionTitle(stringResource(R.string.appearance_display))
        Column(modifier = Modifier.fillMaxWidth()) {
            SettingDropdown(
                icon = Icons.Filled.Language,
                title = stringResource(R.string.appearance_language),
                value = language,
                options = AppLanguage.supported,
                optionLabel = { tag ->
                    when (tag) {
                        "system" -> systemLabel
                        "en" -> englishLabel
                        "in" -> indonesianLabel
                        else -> java.util.Locale.forLanguageTag(tag).let { locale ->
                            locale.getDisplayLanguage(locale)
                                .replaceFirstChar { it.uppercase(locale) }
                        }
                    }
                },
                onValueChange = { selected ->
                    language = selected
                    AppLanguage.set(context, selected)
                    (context as? android.app.Activity)?.recreate()
                },
            )
            SettingSwitch(
                icon = Icons.Filled.ViewAgenda,
                title = stringResource(R.string.ui_compact_download_cards),
                checked = appearance.compactCards,
                onCheckedChange = { checked ->
                    actions.updateSettings { it.copy(compactCards = checked) }
                },
            )
            SettingSwitch(
                icon = Icons.Filled.Visibility,
                title = stringResource(R.string.ui_show_thumbnails),
                checked = appearance.showThumbnails,
                onCheckedChange = { checked ->
                    actions.updateSettings { it.copy(showThumbnails = checked) }
                },
            )
        }
    }
}

@Composable
private fun themeModeLabel(mode: ThemeMode): String = stringResource(
    when (mode) {
        ThemeMode.SYSTEM -> R.string.theme_system
        ThemeMode.LIGHT -> R.string.theme_light
        ThemeMode.DARK -> R.string.theme_dark
        ThemeMode.AMOLED -> R.string.theme_amoled
    },
)

/**
 * Large media preview in the selected theme: artwork, title and
 * creator, a size and duration badge, and download progress, all in
 * live theme roles so every palette can be judged at a glance.
 */
@Composable
private fun AppearancePreview() {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.surfaceContainerLow, MaterialTheme.shapes.large)
            .clearAndSetSemantics { },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(MaterialTheme.shapes.large),
        ) {
            Image(
                painter = painterResource(R.drawable.appearance_preview),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Surface(
                color = scheme.tertiaryContainer,
                contentColor = scheme.onTertiaryContainer,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
            ) {
                Text(
                    stringResource(R.string.appearance_sample_badge),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(
                        horizontal = 8.dp,
                        vertical = 4.dp,
                    ),
                )
            }
        }
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                "Summer Music",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.appearance_sample_meta),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { 0.62f },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = {}) {
                    Text(stringResource(R.string.download_action))
                }
                FilledTonalButton(onClick = {}) {
                    Text(stringResource(R.string.preview_change))
                }
                FilterChip(
                    selected = true,
                    onClick = {},
                    label = { Text(stringResource(R.string.mode_video)) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = scheme.secondaryContainer,
                        selectedLabelColor = scheme.onSecondaryContainer,
                    ),
                    border = null,
                )
            }
        }
    }
}

/** Circular swatch split into primary, secondary, and tertiary arcs. */
@Composable
private fun PaletteSwatch(
    colors: List<Color>,
    background: Color,
    selected: Boolean,
    dimmed: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(56.dp)
            .alpha(if (dimmed) 0.38f else 1f)
            .then(
                if (selected) {
                    Modifier.border(2.dp, scheme.primary, CircleShape)
                } else {
                    Modifier
                },
            )
            .padding(4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val gapDegrees = 6f
            val sweep = 120f - gapDegrees
            colors.forEachIndexed { index, color ->
                drawArc(
                    color = color,
                    startAngle = -90f + index * 120f + gapDegrees / 2f,
                    sweepAngle = sweep,
                    useCenter = true,
                    topLeft = Offset.Zero,
                    size = Size(size.width, size.height),
                )
            }
            drawCircle(
                color = background,
                radius = size.minDimension * 0.30f,
            )
        }
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

private data class PaletteOption(
    val nameRes: Int,
    val preset: ThemePreset?,
)

/**
 * Horizontal palette cards, four to a page with page dots. The
 * wallpaper theme is the first card, so every theme choice lives in
 * one selector instead of a dropdown plus a separate switch.
 */
@Composable
private fun PaletteSelector(
    appearance: AppearanceSettings,
    dynamicAvailable: Boolean,
    onSelectPreset: (ThemePreset) -> Unit,
    onSelectWallpaper: () -> Unit,
) {
    val selectedPreset = resolveThemePreset(appearance.seedColorArgb)
    val usingDynamicColor = appearance.dynamicColor && dynamicAvailable
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (appearance.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        else -> true
    }
    val options = listOf(PaletteOption(R.string.ui_dynamic_color, null)) +
        ThemePresets.map { PaletteOption(it.nameRes, it) }
    val perPage = 4
    val pageCount = (options.size + perPage - 1) / perPage
    val selectedIndex = if (usingDynamicColor) {
        0
    } else {
        options.indexOfFirst { it.preset == selectedPreset }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(
        initialPage = selectedIndex / perPage,
    ) { pageCount }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.appearance_accent),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth().selectableGroup(),
        ) { page ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.drop(page * perPage).take(perPage).forEach { option ->
                    val preset = option.preset
                    val selected = if (preset == null) {
                        usingDynamicColor
                    } else {
                        !usingDynamicColor && preset == selectedPreset
                    }
                    val enabled = preset != null || dynamicAvailable
                    val name = stringResource(option.nameRes)
                    val context = LocalContext.current
                    val optionScheme = if (preset != null) {
                        cassandraColorScheme(preset, darkTheme = darkTheme)
                    } else if (dynamicAvailable) {
                        if (darkTheme) {
                            androidx.compose.material3
                                .dynamicDarkColorScheme(context)
                        } else {
                            androidx.compose.material3
                                .dynamicLightColorScheme(context)
                        }
                    } else {
                        MaterialTheme.colorScheme
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.large)
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme
                                        .secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme
                                        .surfaceContainerLow
                                },
                            )
                            .selectable(
                                selected = selected,
                                enabled = enabled,
                                role = Role.RadioButton,
                            ) {
                                if (preset == null) {
                                    onSelectWallpaper()
                                } else {
                                    onSelectPreset(preset)
                                }
                            }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PaletteSwatch(
                            colors = listOf(
                                optionScheme.primary,
                                optionScheme.secondary,
                                optionScheme.tertiary,
                            ),
                            background = optionScheme.background,
                            selected = selected,
                            dimmed = !enabled,
                        )
                        Text(
                            name,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) {
                                MaterialTheme.colorScheme
                                    .onSecondaryContainer
                            } else if (enabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style
                                .TextAlign.Center,
                        )
                    }
                }
                repeat(perPage - options.drop(page * perPage).take(perPage).size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            repeat(pageCount) { page ->
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .size(if (page == pagerState.currentPage) 8.dp else 6.dp)
                        .clip(CircleShape)
                        .background(
                            if (page == pagerState.currentPage) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            },
                        ),
                )
            }
        }
        if (!dynamicAvailable) {
            Text(
                stringResource(
                    R.string.ui_material_you_wallpaper_colors_on_android_12_olde,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
internal fun SettingsAccessibilitySection(
    appearance: AppearanceSettings,
    general: GeneralSettings,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.settings_accessibility))
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingSwitch(
            icon = Icons.Filled.Subtitles,
            title = stringResource(R.string.a11y_caption_first),
            subtitle = stringResource(R.string.a11y_caption_first_sub),
            checked = general.captionFirst,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(captionFirst = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Visibility,
            title = stringResource(R.string.a11y_high_contrast),
            checked = appearance.highContrast,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(highContrast = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.a11y_reduce_motion),
            checked = appearance.reduceMotion,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(reduceMotion = checked) }
            },
        )
    }
}

@Composable
internal fun SettingsNotificationsSection(
    queue: QueueSettings,
    context: Context,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.settings_section_notifications))
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingSwitch(
            icon = Icons.Filled.Notifications,
            title = stringResource(R.string.ui_download_notifications),
            checked = queue.notificationsEnabled,
            onCheckedChange = { checked ->
                actions.updateSettings {
                    it.copy(notificationsEnabled = checked)
                }
            },
        )
        SettingRow(
            icon = Icons.Filled.OpenInNew,
            title = stringResource(R.string.ui_system_notification_settings),
            onClick = {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                } else {
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}"),
                    )
                }
                runCatching { context.startActivity(intent) }
            },
        )
    }
}

@Composable
internal fun SettingsPrivacySection(
    privacy: PrivacySettings,
    queue: QueueSettings,
    context: Context,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.ui_privacy))
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingSwitch(
            icon = Icons.Filled.VisibilityOff,
            title = stringResource(R.string.ui_incognito_downloads),
            subtitle = stringResource(R.string.ui_suppress_stored_logs_thumbnails_and_finished_his),
            checked = privacy.incognito,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(incognito = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Lock,
            title = stringResource(R.string.ui_secure_screen),
            subtitle = stringResource(R.string.ui_block_screenshots_and_hide_cassandra_in_recent_a),
            checked = privacy.secureScreen,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(secureScreen = checked) }
            },
        )
    }
    SectionTitle(stringResource(R.string.settings_section_history_logs))
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingSwitch(
            icon = Icons.Filled.History,
            title = stringResource(R.string.ui_keep_download_history),
            subtitle = stringResource(R.string.ui_turning_this_off_clears_finished_history_now),
            checked = privacy.keepHistory,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(keepHistory = checked) }
                if (!checked) actions.clearHistory()
            },
        )
        if (privacy.keepHistory) {
            SettingDropdown(
                icon = Icons.Filled.History,
                title = stringResource(R.string.ui_history_limit),
                value = privacy.historyLimit,
                options = listOf(100, 250, 500, 1000, 5000),
                optionLabel = { value ->
                    pluralStringResource(R.plurals.settings_option_items, value, value)
                },
                onValueChange = { value ->
                    actions.updateSettings {
                        it.copy(historyLimit = value)
                    }
                },
            )
        }
        SettingDropdown(
            icon = Icons.Filled.Terminal,
            title = stringResource(R.string.ui_log_retention),
            value = privacy.logRetentionDays,
            options = listOf(1, 3, 7, 14, 30, 90),
            optionLabel = { value ->
                stringResource(R.string.settings_option_days, value)
            },
            onValueChange = { value ->
                actions.updateSettings {
                    it.copy(logRetentionDays = value)
                }
            },
        )
    }
}

@Composable
internal fun SettingsEngineSection(
    engine: EngineSettings,
    engineState: EngineState,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.ui_download_engine))
    Column(modifier = Modifier.fillMaxWidth()) {
        FeatureInfoRow(
            title = stringResource(R.string.info_engine_title),
            body = stringResource(R.string.info_engine_body),
            docsUrl = "https://github.com/yt-dlp/yt-dlp",
        )
        SettingRow(
            icon = Icons.Filled.Engineering,
            title = stringResource(R.string.ui_yt_dlp),
            subtitle = buildList {
                add(
                    engine.engineVersion.ifBlank {
                        stringResource(R.string.engine_version_pending)
                    },
                )
                add(
                    stringResource(
                        when (engineState) {
                            EngineState.NOT_INITIALIZED ->
                                R.string.engine_state_not_initialized
                            EngineState.INITIALIZING ->
                                R.string.engine_state_initializing
                            EngineState.READY -> R.string.engine_state_ready
                            EngineState.UPDATING -> R.string.engine_state_updating
                            EngineState.UPDATE_STUCK -> R.string.engine_state_stuck
                            EngineState.FAILED -> R.string.engine_state_failed
                        },
                    ),
                )
                if (engine.engineLastCheckedMillis > 0) {
                    add(
                        stringResource(
                            R.string.engine_checked_at,
                            Formatting.dateTime(engine.engineLastCheckedMillis),
                        ),
                    )
                }
            }.joinToString(" · "),
            trailing = {
                if (engineState == EngineState.INITIALIZING ||
                    engineState == EngineState.UPDATING
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                when (engineState) {
                                    EngineState.READY ->
                                        MaterialTheme.colorScheme.primary
                                    EngineState.FAILED,
                                    EngineState.UPDATE_STUCK,
                                    -> MaterialTheme.colorScheme.error
                                    else ->
                                        MaterialTheme.colorScheme.outline
                                },
                            ),
                    )
                }
            },
        )
        SettingDropdown(
            icon = Icons.Filled.Schedule,
            title = stringResource(R.string.ui_update_channel),
            subtitle = stringResource(R.string.ui_nightly_receives_extractor_fixes_sooner_stable_c),
            value = engine.updateChannel,
            options = UpdateChannel.entries,
            optionLabel = { channel ->
                when (channel) {
                    UpdateChannel.STABLE ->
                        stringResource(R.string.update_channel_stable)
                    UpdateChannel.NIGHTLY ->
                        stringResource(R.string.update_channel_nightly)
                }
            },
            onValueChange = { channel ->
                actions.updateSettings {
                    it.copy(updateChannel = channel)
                }
            },
        )
        val engineUpdateLabels = mapOf(
            "off" to stringResource(R.string.engine_updates_off),
            "check" to stringResource(R.string.engine_updates_check),
            "automatic" to stringResource(R.string.engine_updates_automatic),
        )
        SettingDropdown(
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.engine_updates_title),
            subtitle = stringResource(R.string.engine_updates_hint),
            value = when {
                engine.autoUpdateEngine -> "automatic"
                engine.autoCheckEngineUpdates -> "check"
                else -> "off"
            },
            options = listOf("off", "check", "automatic"),
            optionLabel = { engineUpdateLabels.getValue(it) },
            onValueChange = { mode ->
                actions.updateSettings {
                    it.copy(
                        autoCheckEngineUpdates = mode != "off",
                        autoUpdateEngine = mode == "automatic",
                    )
                }
            },
        )
        PotProviderSettings(engine = engine, actions = actions)
        SettingActions {
            action { modifier ->
                FilledTonalButton(
                    onClick = actions.initializeEngine,
                    modifier = modifier,
                    enabled = engineState != EngineState.INITIALIZING &&
                        engineState != EngineState.UPDATING,
                ) {
                    if (engineState == EngineState.INITIALIZING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.ui_initialize))
                }
            }
            action { modifier ->
                Button(
                    onClick = actions.updateEngine,
                    modifier = modifier,
                    enabled = engineState != EngineState.INITIALIZING &&
                        engineState != EngineState.UPDATING,
                ) {
                    if (engineState == EngineState.UPDATING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.ui_update_now))
                }
            }
        }
    }
}

/**
 * External PO token provider: off by default, configured with the
 * address of a provider server the user runs or trusts. The address
 * is excluded from backups and redacted from logs.
 */
@Composable
internal fun PotProviderSettings(
    engine: EngineSettings,
    actions: SettingsActions,
) {
    var baseUrlText by rememberSaveable { mutableStateOf(engine.potProviderBaseUrl) }
    var baseUrlDirty by rememberSaveable { mutableStateOf(false) }
    var lastSyncedUrl by rememberSaveable {
        mutableStateOf(engine.potProviderBaseUrl)
    }
    var pingState by rememberSaveable { mutableStateOf("idle") }
    // Follow external changes (initial load, backup import) unless the
    // user is mid-edit; local edits persist after a short pause.
    LaunchedEffect(engine.potProviderBaseUrl) {
        if (engine.potProviderBaseUrl != lastSyncedUrl && !baseUrlDirty) {
            baseUrlText = engine.potProviderBaseUrl
            lastSyncedUrl = engine.potProviderBaseUrl
        }
    }
    LaunchedEffect(baseUrlText) {
        if (!baseUrlDirty) return@LaunchedEffect
        delay(500)
        val value = baseUrlText.trim()
        lastSyncedUrl = value
        baseUrlDirty = false
        actions.updateSettings { it.copy(potProviderBaseUrl = value) }
    }
    val normalizedUrl = actions.normalizePotProviderUrl(baseUrlText)
    val urlInvalid = baseUrlText.isNotBlank() && normalizedUrl == null
    FeatureInfoRow(
        title = stringResource(R.string.info_po_token_title),
        body = stringResource(R.string.info_po_token_body),
        docsUrl = "https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide",
    )
    SettingSwitch(
        icon = Icons.Filled.Link,
        title = stringResource(R.string.pot_provider_title),
        subtitle = stringResource(R.string.pot_provider_subtitle),
        checked = engine.potProviderEnabled,
        onCheckedChange = { checked ->
            val value = baseUrlText.trim()
            actions.updateSettings {
                it.copy(
                    potProviderEnabled = checked,
                    potProviderBaseUrl = value,
                )
            }
        },
    )
    if (engine.potProviderEnabled) {
    SettingField {
        OptionTextField(
            label = stringResource(R.string.pot_provider_url_label),
            value = baseUrlText,
            onValueChange = {
                baseUrlText = it
                baseUrlDirty = true
                pingState = "idle"
            },
            placeholder = "http://127.0.0.1:4416",
            supportingText = stringResource(
                if (urlInvalid) {
                    R.string.pot_provider_url_invalid
                } else {
                    R.string.pot_provider_url_hint
                },
            ),
            isError = urlInvalid,
            keyboardType = KeyboardType.Uri,
        )
    }
    SettingField {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalButton(
                onClick = {
                    val value = baseUrlText.trim()
                    actions.updateSettings {
                        it.copy(potProviderBaseUrl = value)
                    }
                    pingState = "testing"
                    actions.pingPotProvider(value) { result ->
                        pingState = when (result) {
                            PotPingResult.OK -> "ok"
                            PotPingResult.INVALID_URL -> "invalid"
                            PotPingResult.UNREACHABLE -> "unreachable"
                            PotPingResult.BAD_RESPONSE -> "bad"
                        }
                    }
                },
                enabled = normalizedUrl != null && pingState != "testing",
            ) {
                Text(stringResource(R.string.pot_provider_test))
            }
            val statusText = when {
                engine.potProviderEnabled && normalizedUrl == null ->
                    stringResource(R.string.pot_status_needs_url)
                pingState == "testing" ->
                    stringResource(R.string.pot_status_testing)
                pingState == "ok" -> stringResource(R.string.pot_status_ok)
                pingState == "unreachable" ->
                    stringResource(R.string.pot_status_unreachable)
                pingState == "bad" -> stringResource(R.string.pot_status_bad)
                pingState == "invalid" ->
                    stringResource(R.string.pot_provider_url_invalid)
                else -> ""
            }
            if (statusText.isNotBlank()) {
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (pingState == "ok") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
    SettingNote(stringResource(R.string.pot_provider_disclosure))
    }
}

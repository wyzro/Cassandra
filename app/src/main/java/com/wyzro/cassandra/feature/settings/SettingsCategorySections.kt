package com.wyzro.cassandra.feature.settings

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.ManagedActivityResultLauncher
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import com.wyzro.cassandra.core.model.activeAdvancedDefaultCount
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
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
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingActions
import com.wyzro.cassandra.ui.SettingDropdown
import com.wyzro.cassandra.ui.SettingField
import com.wyzro.cassandra.ui.SettingNote
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingSlider
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.icons.filled.BatteryChargingFull
import com.wyzro.cassandra.ui.icons.filled.Bolt
import com.wyzro.cassandra.ui.icons.filled.Checklist
import com.wyzro.cassandra.ui.icons.filled.Cookie
import com.wyzro.cassandra.ui.icons.filled.DarkMode
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.Engineering
import com.wyzro.cassandra.ui.icons.filled.ExpandLess
import com.wyzro.cassandra.ui.icons.filled.ExpandMore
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
import com.wyzro.cassandra.ui.icons.filled.Wifi
import com.wyzro.cassandra.ui.theme.AccentChoice
import com.wyzro.cassandra.ui.theme.AccentChoices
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
    onAdvancedExpandedChange: (Boolean) -> Unit,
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
                    onAdvancedExpandedChange(false)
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
    SettingsCategory.APPEARANCE -> Icons.Filled.Palette
    SettingsCategory.COOKIES -> Icons.Filled.Cookie
    SettingsCategory.PRIVACY -> Icons.Filled.Lock
    SettingsCategory.ABOUT -> Icons.Filled.Info
}

@Composable
internal fun SettingsSearchResults(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onCategorySelected: (String) -> Unit,
    onAdvancedExpandedChange: (Boolean) -> Unit,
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
                    subtitle = if (entry.advanced) {
                        categoryLabel(entry.category) + " · " +
                            stringResource(R.string.settings_advanced)
                    } else {
                        categoryLabel(entry.category)
                    },
                    onClick = {
                        onSearchQueryChange("")
                        if (entry.opensCookieProfiles) {
                            onOpenCookieProfiles()
                        } else if (entry.opensAdvancedDefaults) {
                            onCategorySelected(entry.category.name)
                            onOpenAdvancedDefaults()
                        } else {
                            if (entry.advanced) onAdvancedExpandedChange(true)
                            onCategorySelected(entry.category.name)
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun SettingsDownloadsSection(
    destination: DestinationSettings,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    resources: Resources,
    defaultOptions: DownloadOptions,
    onDefaultOptionsChange: (DownloadOptions) -> Unit,
    showDefaultOptions: Boolean,
    onShowDefaultOptionsChange: (Boolean) -> Unit,
    onDestinationTargetChange: (String) -> Unit,
    destinationLauncher: ManagedActivityResultLauncher<Uri?, Uri?>,
    actions: SettingsActions,
    onOpenAdvancedDefaults: () -> Unit = {},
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
    SectionTitle(stringResource(R.string.settings_section_defaults))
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
        icon = Icons.Filled.Bolt,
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
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingDropdown(
            icon = Icons.Filled.Star,
            title = stringResource(R.string.ui_quick_download_quality),
            value = runCatching {
                QualityPreset.valueOf(general.quickDownloadPreset)
            }.getOrDefault(QualityPreset.BEST),
            options = QualityPreset.entries
                .filter { it != QualityPreset.CUSTOM_FORMAT },
            optionLabel = { preset ->
                preset.name
                    .replace('_', ' ')
                    .lowercase()
                    .replaceFirstChar { it.uppercase() }
            },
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
internal fun SettingsDownloadsNetworkSection(
    queue: QueueSettings,
    privacy: PrivacySettings,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.storage_title))
    Column(modifier = Modifier.fillMaxWidth()) {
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
    val darkTheme = appearance.themeMode == ThemeMode.DARK ||
        appearance.themeMode == ThemeMode.AMOLED
    // One rhythm for the page: the preview, then each titled group.
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppearancePreview()

        SectionTitle(stringResource(R.string.ui_theme))
        Column(modifier = Modifier.fillMaxWidth()) {
            AccentSelectionRow(
                appearance = appearance,
                onSelect = { choice ->
                    actions.updateSettings {
                        it.copy(seedColorArgb = choice.argb, dynamicColor = false)
                    }
                },
            )
            SettingSwitch(
                icon = Icons.Filled.Palette,
                title = stringResource(R.string.ui_dynamic_color),
                subtitle = stringResource(
                    R.string.ui_material_you_wallpaper_colors_on_android_12_olde,
                ),
                checked = appearance.dynamicColor && dynamicColorAvailable,
                onCheckedChange = { checked ->
                    actions.updateSettings { it.copy(dynamicColor = checked) }
                },
                enabled = dynamicColorAvailable,
            )
            SettingSwitch(
                icon = Icons.Filled.DarkMode,
                title = stringResource(R.string.appearance_dark_theme),
                subtitle = stringResource(if (darkTheme) R.string.state_on else R.string.adv_off),
                checked = darkTheme,
                onCheckedChange = { checked ->
                    actions.updateSettings {
                        it.copy(
                            themeMode = if (checked) {
                                ThemeMode.DARK
                            } else {
                                ThemeMode.LIGHT
                            },
                        )
                    }
                },
            )
            SettingDropdown(
                icon = Icons.Filled.Image,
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

/** The enum names read as system, light, dark, and AMOLED. */
private fun themeModeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.AMOLED -> "AMOLED"
    else -> mode.name.lowercase().replaceFirstChar { it.uppercase() }
}

/** Sample of a download row, rendered with the theme that is currently selected. */
@Composable
private fun AppearancePreview() {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MediaThumbnail(
                url = "",
                contentDescription = null,
                modifier = Modifier.size(width = 96.dp, height = 56.dp),
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Summer Music",
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.appearance_sample_meta),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.Filled.Download,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
        ) {
            // A plain bar: the default indicator adds a track gap and a stop dot.
            LinearProgressIndicator(
                progress = { 0.62f },
                modifier = Modifier.fillMaxWidth(),
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.appearance_sample_status),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "5.3 MB / 8.6 MB",
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

/** Round color sample in the 40dp leading column, the same slot the row icons use. */
@Composable
private fun ColorSwatch(color: Color) {
    Box(
        modifier = Modifier.size(40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .background(color, CircleShape),
        )
    }
}

@Composable
private fun AccentSelectionRow(
    appearance: AppearanceSettings,
    onSelect: (AccentChoice) -> Unit,
) {
    val selectedChoice = AccentChoices.firstOrNull { it.argb == appearance.seedColorArgb }
    val usingDynamicColor = appearance.dynamicColor
    val currentLabel = if (usingDynamicColor) {
        stringResource(R.string.ui_dynamic_color)
    } else {
        selectedChoice?.let { stringResource(it.nameRes) }
            ?: stringResource(R.string.appearance_accent)
    }
    val currentSwatch = if (usingDynamicColor) {
        MaterialTheme.colorScheme.primary
    } else {
        Color(appearance.seedColorArgb)
    }
    // Dynamic color is a state outside the accent list: no swatch is marked then.
    SettingDropdown(
        title = stringResource(R.string.appearance_accent),
        value = selectedChoice ?: AccentChoices.first(),
        valueLabel = currentLabel,
        isSelected = { choice -> !usingDynamicColor && choice.argb == appearance.seedColorArgb },
        options = AccentChoices,
        optionLabel = { choice -> stringResource(choice.nameRes) },
        onValueChange = onSelect,
        leading = { ColorSwatch(currentSwatch) },
        optionLeading = { choice -> ColorSwatch(Color(choice.argb)) },
    )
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
                    stringResource(R.string.settings_option_items, value)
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

/** Disclosure row for the settings most users never need. */
@Composable
internal fun SettingsAdvancedToggle(
    advancedExpanded: Boolean,
    onAdvancedExpandedChange: (Boolean) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingRow(
            icon = Icons.Filled.Build,
            title = stringResource(R.string.settings_advanced),
            subtitle = stringResource(R.string.settings_advanced_sub),
            onClick = { onAdvancedExpandedChange(!advancedExpanded) },
            chevron = false,
            trailing = {
                Icon(
                    if (advancedExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
        SettingRow(
            icon = Icons.Filled.Engineering,
            title = stringResource(R.string.ui_yt_dlp),
            subtitle = buildList {
                add(
                    engine.engineVersion.ifBlank {
                        "Bundled version will appear after initialization"
                    },
                )
                add(
                    when (engineState) {
                        EngineState.NOT_INITIALIZED -> "Not initialized"
                        EngineState.INITIALIZING -> "Initializing"
                        EngineState.READY -> "Ready"
                        EngineState.UPDATING -> "Updating"
                        EngineState.UPDATE_STUCK -> "Update stuck, restart app"
                        EngineState.FAILED -> "Initialization failed"
                    },
                )
                if (engine.engineLastCheckedMillis > 0) {
                    add(
                        "checked " +
                            Formatting.dateTime(engine.engineLastCheckedMillis),
                    )
                }
            }.joinToString(" · "),
        )
        SettingDropdown(
            icon = Icons.Filled.Schedule,
            title = stringResource(R.string.ui_update_channel),
            subtitle = stringResource(R.string.ui_nightly_receives_extractor_fixes_sooner_stable_c),
            value = engine.updateChannel,
            options = UpdateChannel.entries,
            optionLabel = { channel ->
                channel.name
                    .lowercase()
                    .replaceFirstChar { it.uppercase() }
            },
            onValueChange = { channel ->
                actions.updateSettings {
                    it.copy(updateChannel = channel)
                }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.ui_check_for_engine_updates),
            subtitle = stringResource(R.string.ui_check_once_per_day_while_connected),
            checked = engine.autoCheckEngineUpdates,
            onCheckedChange = { checked ->
                actions.updateSettings {
                    it.copy(autoCheckEngineUpdates = checked)
                }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Bolt,
            title = stringResource(R.string.ui_update_engine_automatically),
            subtitle = stringResource(R.string.ui_apply_updates_only_when_no_download_is_active),
            checked = engine.autoUpdateEngine,
            onCheckedChange = { checked ->
                actions.updateSettings {
                    it.copy(autoUpdateEngine = checked)
                }
            },
        )
        PotProviderSettings(engine = engine, actions = actions)
        SettingActions {
            action { modifier ->
                FilledTonalButton(
                    onClick = actions.initializeEngine,
                    modifier = modifier,
                ) {
                    Text(stringResource(R.string.ui_initialize))
                }
            }
            action { modifier ->
                Button(
                    onClick = actions.updateEngine,
                    modifier = modifier,
                ) {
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
    SettingField {
        OutlinedTextField(
            value = baseUrlText,
            onValueChange = {
                baseUrlText = it
                baseUrlDirty = true
                pingState = "idle"
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.pot_provider_url_label)) },
            placeholder = { Text("http://127.0.0.1:4416") },
            supportingText = {
                Text(
                    if (urlInvalid) {
                        stringResource(R.string.pot_provider_url_invalid)
                    } else {
                        stringResource(R.string.pot_provider_url_hint)
                    },
                )
            },
            isError = urlInvalid,
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Uri),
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

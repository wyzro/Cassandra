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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
import com.wyzro.cassandra.ui.ConfigFieldDefault
import com.wyzro.cassandra.ui.ConfigPopup
import com.wyzro.cassandra.ui.FeatureDocsSummary
import com.wyzro.cassandra.ui.FeatureInfo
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
import com.wyzro.cassandra.ui.icons.filled.ContentCopy
import com.wyzro.cassandra.ui.icons.filled.Cookie
import com.wyzro.cassandra.ui.icons.filled.DarkMode
import com.wyzro.cassandra.ui.icons.filled.Description
import com.wyzro.cassandra.ui.icons.filled.Download
import com.wyzro.cassandra.ui.icons.filled.Engineering
import com.wyzro.cassandra.ui.icons.filled.FolderOpen
import com.wyzro.cassandra.ui.icons.filled.History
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
import com.wyzro.cassandra.ui.theme.ThemePreset
import com.wyzro.cassandra.ui.theme.ThemePresets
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
    selectedCategoryName: String? = null,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingsCategory.entries.forEach { category ->
            SettingRow(
                icon = categoryIcon(category),
                title = categoryLabel(category),
                subtitle = if (category == SettingsCategory.COOKIES && cookieCount > 0) {
                    pluralStringResource(R.plurals.cookies_saved_count, cookieCount, cookieCount)
                } else {
                    categorySubtitle(category)
                },
                trailing = if (category.name == selectedCategoryName) {
                    {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    null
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
    onOpenDefaultOptions: () -> Unit = {},
    onOpenFeaturePage: (SettingsFeaturePage) -> Unit = {},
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
                    icon = searchEntryIcon(entry),
                    title = title,
                    subtitle = entry.featurePage?.let {
                        categoryLabel(entry.category) + " · " + featurePageLabel(it)
                    } ?: categoryLabel(entry.category),
                    onClick = {
                        onSearchQueryChange("")
                        if (entry.opensCookieProfiles) {
                            onOpenCookieProfiles()
                        } else if (entry.opensDefaultOptions) {
                            onCategorySelected(entry.category.name)
                            onOpenDefaultOptions()
                        } else if (entry.opensAdvancedDefaults) {
                            onCategorySelected(entry.category.name)
                            onOpenAdvancedDefaults()
                        } else if (entry.featurePage != null) {
                            onCategorySelected(entry.category.name)
                            onOpenFeaturePage(entry.featurePage)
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

/** Advanced is a menu of dedicated configuration pages, not one long form. */
@Composable
internal fun SettingsAdvancedMenuSection(
    engineVersion: String,
    potProviderEnabled: Boolean,
    safeMode: Boolean,
    automationEnabled: Boolean,
    templateCount: Int,
    observedCount: Int,
    onOpenFeaturePage: (SettingsFeaturePage) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingRow(
            icon = Icons.Filled.Engineering,
            title = stringResource(R.string.ui_download_engine),
            subtitle = engineVersion.ifBlank { stringResource(R.string.engine_version_pending) },
            onClick = { onOpenFeaturePage(SettingsFeaturePage.ENGINE) },
        )
        SettingRow(
            icon = Icons.Filled.Link,
            title = stringResource(R.string.pot_provider_title),
            subtitle = stringResource(
                if (potProviderEnabled) R.string.ui_state_on else R.string.adv_off,
            ),
            onClick = { onOpenFeaturePage(SettingsFeaturePage.PO_TOKEN) },
        )
        SettingRow(
            icon = Icons.Filled.Checklist,
            title = stringResource(R.string.health_title),
            subtitle = if (safeMode) {
                stringResource(R.string.settings_safe_mode)
            } else {
                stringResource(R.string.health_check_sub)
            },
            onClick = { onOpenFeaturePage(SettingsFeaturePage.HEALTH) },
        )
        SettingRow(
            icon = Icons.Filled.Bolt,
            title = stringResource(R.string.automation_title),
            subtitle = stringResource(
                if (automationEnabled) R.string.ui_state_on else R.string.adv_off,
            ),
            onClick = { onOpenFeaturePage(SettingsFeaturePage.AUTOMATION) },
        )
        SettingRow(
            icon = Icons.Filled.Description,
            title = stringResource(R.string.ui_command_templates),
            subtitle = templateCount.toString(),
            onClick = { onOpenFeaturePage(SettingsFeaturePage.TEMPLATES) },
        )
        SettingRow(
            icon = Icons.Filled.Visibility,
            title = stringResource(R.string.ui_observed_sources),
            subtitle = observedCount.toString(),
            onClick = { onOpenFeaturePage(SettingsFeaturePage.OBSERVED) },
        )
    }
}

@Composable
internal fun SettingsDefaultsSection(
    defaultOptions: DownloadOptions,
    onOpenDefaultOptions: () -> Unit,
) {
    SectionTitle(stringResource(R.string.settings_section_defaults))
    Column(modifier = Modifier.fillMaxWidth()) {
        SettingRow(
            icon = Icons.Filled.Download,
            title = stringResource(R.string.ui_default_download_options),
            subtitle = stringResource(R.string.settings_advanced_defaults_sub),
            value = defaultOptions.activeAdvancedDefaultCount()
                .takeIf { it > 0 }
                ?.let { stringResource(R.string.adv_active_count, it) }
                .orEmpty(),
            onClick = onOpenDefaultOptions,
        )
    }
}

@Composable
private fun BackgroundActivityRow() {
    val context = LocalContext.current
    var resumeTick by remember { mutableIntStateOf(0) }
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
            valueLabel = { it.toInt().toString() },
            value = queue.maxConcurrentDownloads.toFloat(),
            onValueCommit = { value ->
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
        SettingDropdown(
            icon = Icons.Filled.Storage,
            title = stringResource(R.string.settings_storage_budget_title),
            info = FeatureInfo(
                title = stringResource(R.string.info_storage_budget_title),
                body = stringResource(R.string.info_storage_budget_body),
            ),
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
                    pluralStringResource(R.plurals.settings_option_days, value, value)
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
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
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
                onSelectCustom = {
                    actions.updateSettings { it.copy(dynamicColor = false) }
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

        AccentColorRow(
            argb = appearance.seedColorArgb,
            onSelect = { value ->
                actions.updateSettings {
                    it.copy(seedColorArgb = value, dynamicColor = false)
                }
            },
        )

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

private data class PaletteOption(
    val nameRes: Int,
    val preset: ThemePreset?,
    val custom: Boolean = false,
)

/** Palette as a standard settings dropdown. */
@Composable
private fun PaletteSelector(
    appearance: AppearanceSettings,
    dynamicAvailable: Boolean,
    onSelectPreset: (ThemePreset) -> Unit,
    onSelectWallpaper: () -> Unit,
    onSelectCustom: () -> Unit,
) {
    val selectedPreset = resolveThemePreset(appearance.seedColorArgb)
    val usingDynamicColor = appearance.dynamicColor && dynamicAvailable
    val isCustomSeed = ThemePresets.none {
        it.primaryArgb == appearance.seedColorArgb
    }
    val options = buildList {
        if (dynamicAvailable) add(PaletteOption(R.string.ui_dynamic_color, null))
        addAll(ThemePresets.map { PaletteOption(it.nameRes, it) })
        if (isCustomSeed) {
            add(
                PaletteOption(
                    R.string.appearance_custom_color,
                    null,
                    custom = true,
                ),
            )
        }
    }
    val selected = when {
        usingDynamicColor -> options.first()
        isCustomSeed -> options.last()
        else -> options.first { it.preset == selectedPreset }
    }

    Column {
        SettingDropdown(
            icon = Icons.Filled.Palette,
            title = stringResource(R.string.appearance_accent),
            value = selected,
            options = options,
            optionLabel = { option -> stringResource(option.nameRes) },
            onValueChange = { option ->
                val preset = option.preset
                when {
                    option.custom -> onSelectCustom()
                    preset == null -> onSelectWallpaper()
                    else -> onSelectPreset(preset)
                }
            },
        )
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
                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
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
                pluralStringResource(R.plurals.settings_option_days, value, value)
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
    Column(modifier = Modifier.fillMaxWidth()) {
        FeatureDocsSummary(
            FeatureInfo(
                title = stringResource(R.string.info_engine_title),
                body = stringResource(R.string.info_engine_body),
                docsUrl = "https://github.com/yt-dlp/yt-dlp",
            ),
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
        SettingActions {
            Action { modifier ->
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
            Action { modifier ->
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
    var showPopup by rememberSaveable { mutableStateOf(false) }
    FeatureDocsSummary(
        FeatureInfo(
            title = stringResource(R.string.info_po_token_title),
            body = stringResource(R.string.info_po_token_body),
            docsUrl = "https://github.com/yt-dlp/yt-dlp/wiki/PO-Token-Guide",
        ),
    )
    SettingRow(
        icon = Icons.Filled.Link,
        title = stringResource(R.string.pot_provider_title),
        subtitle = stringResource(R.string.pot_provider_subtitle),
        value = stringResource(
            if (engine.potProviderEnabled) {
                R.string.config_value_on
            } else {
                R.string.config_value_off
            },
        ),
        onClick = { showPopup = true },
    )
    if (!showPopup) return

    var enabled by rememberSaveable(engine.potProviderEnabled) {
        mutableStateOf(engine.potProviderEnabled)
    }
    var baseUrlText by rememberSaveable(engine.potProviderBaseUrl) {
        mutableStateOf(engine.potProviderBaseUrl)
    }
    var pingState by rememberSaveable { mutableStateOf("idle") }
    val normalizedUrl = actions.normalizePotProviderUrl(baseUrlText)
    val urlInvalid = baseUrlText.isNotBlank() && normalizedUrl == null
    val validationError = when {
        urlInvalid -> stringResource(R.string.pot_provider_url_invalid)
        enabled && normalizedUrl == null ->
            stringResource(R.string.pot_status_needs_url)
        else -> null
    }

    // Dirty, modified count, and reset all judge against the
    // stored baseline, and closing resets the draft to it so a
    // discarded edit cannot resurrect on the next open.
    fun resetDraft() {
        enabled = engine.potProviderEnabled
        baseUrlText = engine.potProviderBaseUrl
        pingState = "idle"
    }
    ConfigPopup(
        title = stringResource(R.string.pot_provider_title),
        subtitle = stringResource(R.string.pot_provider_subtitle),
        dirty = enabled != engine.potProviderEnabled ||
            baseUrlText.trim() != engine.potProviderBaseUrl,
        modifiedCount = listOf(
            enabled != engine.potProviderEnabled,
            baseUrlText.trim() != engine.potProviderBaseUrl,
        ).count { it },
        validationError = validationError,
        onReset = { resetDraft() },
        onCancel = {
            resetDraft()
            showPopup = false
        },
        onSave = {
            val savedEnabled = enabled
            val savedUrl = baseUrlText.trim()
            resetDraft()
            actions.updateSettings {
                it.copy(
                    potProviderEnabled = savedEnabled,
                    potProviderBaseUrl = savedUrl,
                )
            }
            showPopup = false
        },
    ) {
        SettingSwitch(
            icon = Icons.Filled.Link,
            title = stringResource(R.string.pot_provider_title),
            subtitle = stringResource(R.string.pot_provider_subtitle),
            checked = enabled,
            onCheckedChange = { enabled = it },
        )
        com.wyzro.cassandra.ui.ConfigFieldMeta(
            label = stringResource(R.string.pot_provider_title),
            explicit = ConfigFieldDefault(
                text = stringResource(
                    if (engine.potProviderEnabled) {
                        R.string.config_value_on
                    } else {
                        R.string.config_value_off
                    },
                ),
                modified = enabled != engine.potProviderEnabled,
                onReset = { enabled = engine.potProviderEnabled },
            ),
        )
        if (enabled) {
            OptionTextField(
                label = stringResource(R.string.pot_provider_url_label),
                value = baseUrlText,
                onValueChange = {
                    baseUrlText = it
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
                imeAction = ImeAction.Done,
                fieldDefault = ConfigFieldDefault(
                    // The stored provider address stays hidden.
                    text = if (engine.potProviderBaseUrl.isBlank()) {
                        stringResource(R.string.config_value_empty)
                    } else {
                        stringResource(R.string.config_value_hidden)
                    },
                    modified = baseUrlText.trim() !=
                        engine.potProviderBaseUrl,
                    onReset = {
                        baseUrlText = engine.potProviderBaseUrl
                        pingState = "idle"
                    },
                ),
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = {
                        pingState = "testing"
                        val testedUrl = baseUrlText.trim()
                        actions.pingPotProvider(testedUrl) { result ->
                            // Editing the address clears the status;
                            // a result for the previous address must
                            // not bring it back for the new one.
                            if (baseUrlText.trim() != testedUrl) {
                                return@pingPotProvider
                            }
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
                val statusText = when (pingState) {
                    "testing" -> stringResource(R.string.pot_status_testing)
                    "ok" -> stringResource(R.string.pot_status_ok)
                    "unreachable" ->
                        stringResource(R.string.pot_status_unreachable)
                    "bad" -> stringResource(R.string.pot_status_bad)
                    "invalid" ->
                        stringResource(R.string.pot_provider_url_invalid)
                    else -> ""
                }
                if (statusText.isNotBlank()) {
                    Text(
                        statusText,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (pingState == "ok") {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            SettingNote(stringResource(R.string.pot_provider_disclosure))
        }
    }
}

private fun searchEntryIcon(entry: SettingsSearchEntry) = when {
    entry.opensDefaultOptions -> Icons.Filled.Download
    entry.opensAdvancedDefaults -> Icons.Filled.Terminal
    entry.featurePage == SettingsFeaturePage.ENGINE -> Icons.Filled.Engineering
    entry.featurePage == SettingsFeaturePage.PO_TOKEN -> Icons.Filled.Link
    entry.featurePage == SettingsFeaturePage.HEALTH -> Icons.Filled.Checklist
    entry.featurePage == SettingsFeaturePage.AUTOMATION -> Icons.Filled.Bolt
    entry.featurePage == SettingsFeaturePage.TEMPLATES -> Icons.Filled.Description
    entry.featurePage == SettingsFeaturePage.OBSERVED -> Icons.Filled.Visibility
    else -> categoryIcon(entry.category)
}

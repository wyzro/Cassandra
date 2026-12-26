package com.wyzro.cassandra.feature.settings

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.SettingsGroup
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.theme.AccentChoices
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    SettingsGroup {
        SettingsCategory.entries.forEach { category ->
            SettingRow(
                icon = when (category) {
                    SettingsCategory.DOWNLOADS -> Icons.Filled.Download
                    SettingsCategory.APPEARANCE -> Icons.Filled.Palette
                    SettingsCategory.COOKIES -> Icons.Filled.Cookie
                    SettingsCategory.PRIVACY -> Icons.Filled.Lock
                    SettingsCategory.ABOUT -> Icons.Filled.Info
                },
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

@Composable
internal fun SettingsSearchResults(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onCategorySelected: (String) -> Unit,
    onAdvancedExpandedChange: (Boolean) -> Unit,
    onOpenCookieProfiles: () -> Unit,
) {
    val searchEntries = settingsSearchEntries.map { it to stringResource(it.titleRes) }
    val normalizedQuery = searchQuery.trim().lowercase()
    val matchingEntries = searchEntries.filter { (entry, title) ->
        title.lowercase().contains(normalizedQuery) ||
            entry.keywords.contains(normalizedQuery)
    }
    if (matchingEntries.isEmpty()) {
        Text(
            stringResource(R.string.settings_no_results, searchQuery.trim()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
        )
    } else {
        SettingsGroup {
            matchingEntries.forEach { (entry, title) ->
                SettingRow(
                    icon = when (entry.category) {
                        SettingsCategory.DOWNLOADS -> Icons.Filled.Download
                        SettingsCategory.APPEARANCE -> Icons.Filled.Palette
                        SettingsCategory.COOKIES -> Icons.Filled.Cookie
                        SettingsCategory.PRIVACY -> Icons.Filled.Lock
                        SettingsCategory.ABOUT -> Icons.Filled.Info
                    },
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
) {
    SectionTitle(stringResource(R.string.nav_downloads))
    SettingsGroup {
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
        Spacer(Modifier.height(12.dp))
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                DownloadOptionsEditor(
                    options = defaultOptions,
                    onOptionsChange = onDefaultOptionsChange,
                    cookieProfiles = cookieProfiles,
                    templates = templates,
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
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = { onDefaultOptionsChange(DownloadOptions()) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.ui_reset))
                    }
                    Button(onClick = {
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
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.ui_save_defaults))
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
    SettingsGroup {
        BackgroundActivityRow()
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DropdownField(
                label = stringResource(R.string.ui_quick_download_quality),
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
        }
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
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                stringResource(
                    R.string.settings_concurrent_downloads,
                    queue.maxConcurrentDownloads,
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.ui_higher_values_can_slow_each_download_and_increas),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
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
        }
        SettingSwitch(
            icon = Icons.Filled.Wifi,
            title = stringResource(R.string.ui_wi_fi_only_by_default),
            checked = queue.wifiOnly,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(wifiOnly = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.BatteryChargingFull,
            title = stringResource(R.string.ui_charging_only_by_default),
            checked = queue.chargingOnly,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(chargingOnly = checked) }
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
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.ui_automatic_retry),
            checked = queue.autoRetry,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(autoRetry = checked) }
            },
        )
        if (queue.autoRetry) {
            Column(
                modifier = Modifier.padding(
                    horizontal = 18.dp,
                    vertical = 14.dp,
                ),
            ) {
                DropdownField(
                    label = stringResource(R.string.ui_maximum_automatic_retries),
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
}

@Composable
internal fun SettingsDownloadsNetworkSection(
    queue: QueueSettings,
    privacy: PrivacySettings,
    actions: SettingsActions,
) {
    SettingsGroup {
        SettingSwitch(
            icon = Icons.Filled.Wifi,
            title = stringResource(R.string.settings_auto_wifi_heavy),
            subtitle = stringResource(R.string.settings_auto_wifi_heavy_sub),
            checked = queue.autoWifiForHeavy,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(autoWifiForHeavy = checked) }
            },
        )
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DropdownField(
                label = stringResource(R.string.settings_storage_budget),
                value = privacy.storageBudgetGb,
                options = listOf(0, 2, 5, 10, 20, 50, 100),
                optionLabel = { it.toString() },
                onValueChange = { value ->
                    actions.updateSettings { it.copy(storageBudgetGb = value) }
                },
            )
            Spacer(Modifier.height(12.dp))
            DropdownField(
                label = stringResource(R.string.settings_retention),
                value = privacy.retentionDays,
                options = listOf(0, 7, 30, 90, 180, 365),
                optionLabel = { it.toString() },
                onValueChange = { value ->
                    actions.updateSettings { it.copy(retentionDays = value) }
                },
            )
        }
    }
}

@Composable
internal fun SettingsAppearanceSection(
    appearance: AppearanceSettings,
    context: Context,
    actions: SettingsActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppearancePreview()

        AccentSelectionRow(
            appearance = appearance,
            onSelect = { choice ->
                actions.updateSettings {
                    it.copy(seedColorArgb = choice.argb, dynamicColor = false)
                }
            },
        )

        SettingsGroup {
            SettingSwitch(
                icon = Icons.Filled.Palette,
                title = stringResource(R.string.ui_dynamic_color),
                subtitle = stringResource(
                    R.string.ui_material_you_wallpaper_colors_on_android_12_olde,
                ),
                checked = appearance.dynamicColor &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                onCheckedChange = { checked ->
                    actions.updateSettings { it.copy(dynamicColor = checked) }
                },
                enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            )
            SettingSwitch(
                icon = Icons.Filled.DarkMode,
                title = stringResource(R.string.appearance_dark_theme),
                subtitle = stringResource(
                    if (
                        appearance.themeMode == ThemeMode.DARK ||
                        appearance.themeMode == ThemeMode.AMOLED
                    ) {
                        R.string.state_on
                    } else {
                        R.string.adv_off
                    },
                ),
                checked = appearance.themeMode == ThemeMode.DARK ||
                    appearance.themeMode == ThemeMode.AMOLED,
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
        }

        DropdownField(
            label = stringResource(R.string.appearance_theme_mode),
            value = appearance.themeMode,
            options = ThemeMode.entries,
            optionLabel = { mode ->
                mode.name.lowercase().replaceFirstChar { it.uppercase() }
            },
            onValueChange = { mode ->
                actions.updateSettings { it.copy(themeMode = mode) }
            },
        )

        SectionTitle(stringResource(R.string.appearance_display))
        var language by remember { mutableStateOf(AppLanguage.current(context)) }
        val systemLabel = stringResource(R.string.language_system)
        val englishLabel = stringResource(R.string.language_english)
        val indonesianLabel = stringResource(R.string.language_indonesian)
        DropdownField(
            label = stringResource(R.string.appearance_language),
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
        SettingsGroup {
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
private fun AppearancePreview() {
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = {
                Text(
                    "Summer Music",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            supportingContent = {
                Text(
                    stringResource(R.string.appearance_sample_meta),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingContent = {
                MediaThumbnail(
                    url = "",
                    contentDescription = null,
                    modifier = Modifier.size(width = 96.dp, height = 56.dp),
                )
            },
            trailingContent = {
                Icon(Icons.Filled.Download, contentDescription = null)
            },
        )
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LinearProgressIndicator(
                progress = { 0.62f },
                modifier = Modifier.fillMaxWidth(),
            )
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

@Composable
private fun AccentSelectionRow(
    appearance: AppearanceSettings,
    onSelect: (com.wyzro.cassandra.ui.theme.AccentChoice) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedChoice = AccentChoices.firstOrNull { it.argb == appearance.seedColorArgb }
    val selectedLabel = if (appearance.dynamicColor) {
        stringResource(R.string.ui_dynamic_color)
    } else {
        selectedChoice?.let { stringResource(it.nameRes) }
            ?: stringResource(R.string.appearance_accent)
    }
    Box(modifier = Modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.appearance_accent)) },
            supportingContent = { Text(selectedLabel) },
            leadingContent = {
                Icon(
                    Icons.Filled.Circle,
                    contentDescription = null,
                    tint = if (appearance.dynamicColor) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color(appearance.seedColorArgb)
                    },
                )
            },
            trailingContent = {
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
            },
            modifier = Modifier.clickable(
                role = androidx.compose.ui.semantics.Role.Button,
            ) { expanded = true },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            AccentChoices.forEach { choice ->
                val selected = !appearance.dynamicColor &&
                    appearance.seedColorArgb == choice.argb
                DropdownMenuItem(
                    text = { Text(stringResource(choice.nameRes)) },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Circle,
                            contentDescription = null,
                            tint = Color(choice.argb),
                        )
                    },
                    trailingIcon = {
                        RadioButton(selected = selected, onClick = null)
                    },
                    onClick = {
                        onSelect(choice)
                        expanded = false
                    },
                )
            }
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
    SettingsGroup {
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
    SettingsGroup {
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
            icon = Icons.Filled.Notifications,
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
        SettingSwitch(
            icon = Icons.Filled.Lock,
            title = stringResource(R.string.ui_secure_screen),
            subtitle = stringResource(R.string.ui_block_screenshots_and_hide_cassandra_in_recent_a),
            checked = privacy.secureScreen,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(secureScreen = checked) }
            },
        )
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
            Column(
                modifier = Modifier.padding(
                    horizontal = 18.dp,
                    vertical = 14.dp,
                ),
            ) {
                DropdownField(
                    label = stringResource(R.string.ui_history_limit),
                    value = privacy.historyLimit,
                    options = listOf(100, 250, 500, 1000, 5000),
                    optionLabel = { "$it items" },
                    onValueChange = { value ->
                        actions.updateSettings {
                            it.copy(historyLimit = value)
                        }
                    },
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DropdownField(
                label = stringResource(R.string.ui_log_retention),
                value = privacy.logRetentionDays,
                options = listOf(1, 3, 7, 14, 30, 90),
                optionLabel = { "$it days" },
                onValueChange = { value ->
                    actions.updateSettings {
                        it.copy(logRetentionDays = value)
                    }
                },
            )
        }
    }
}

@Composable
internal fun SettingsAdvancedToggle(
    advancedExpanded: Boolean,
    onAdvancedExpandedChange: (Boolean) -> Unit,
) {
    FilledTonalButton(onClick = { onAdvancedExpandedChange(!advancedExpanded) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.settings_advanced))
        Spacer(Modifier.width(8.dp))
        Icon(
            if (advancedExpanded) Icons.Filled.ExpandLess
            else Icons.Filled.ExpandMore,
            contentDescription = null,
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
    SettingsGroup {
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
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DropdownField(
                label = stringResource(R.string.ui_update_channel),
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
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.ui_nightly_receives_extractor_fixes_sooner_stable_c),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalButton(onClick = actions.initializeEngine,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.ui_initialize))
            }
            Button(onClick = actions.updateEngine,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.ui_update_now))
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
    val scope = rememberCoroutineScope()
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
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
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
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        Spacer(Modifier.height(8.dp))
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
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.pot_provider_disclosure),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}


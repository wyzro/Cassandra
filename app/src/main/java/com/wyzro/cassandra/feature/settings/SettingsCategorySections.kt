package com.wyzro.cassandra.feature.settings

import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.settings.AppSettings

import com.wyzro.cassandra.core.model.TaskSummary

import com.wyzro.cassandra.core.model.CookieProfileUi

import androidx.compose.runtime.MutableState

import androidx.compose.foundation.lazy.LazyListScope

import androidx.activity.compose.ManagedActivityResultLauncher

import android.content.res.Resources

import android.content.Context

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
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
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wyzro.cassandra.R
import com.wyzro.cassandra.ui.BackgroundActivity
import com.wyzro.cassandra.ui.theme.AccentChoices
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.util.AppLanguage
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.Formatting
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.feature.SettingsRoute
import com.wyzro.cassandra.feature.SettingsState
import com.wyzro.cassandra.feature.applyTemplate
import com.wyzro.cassandra.feature.options.DownloadOptionsEditor
import com.wyzro.cassandra.feature.options.DownloadOptionsSaver
import com.wyzro.cassandra.ui.DropdownField
import com.wyzro.cassandra.ui.StockSearchField
import com.wyzro.cassandra.ui.AdaptivePage
import com.wyzro.cassandra.ui.EmptyState
import com.wyzro.cassandra.ui.MediaThumbnail
import com.wyzro.cassandra.ui.PageTopBar
import com.wyzro.cassandra.ui.SectionTitle
import com.wyzro.cassandra.ui.SettingRow
import com.wyzro.cassandra.ui.SettingSwitch
import com.wyzro.cassandra.ui.SettingsGroup
import com.wyzro.cassandra.ui.StatusChip
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ListItemDefaults



@Composable
internal fun SettingsSearchField(
    searchQueryState: MutableState<String>,
) {
    var searchQuery by searchQueryState
    StockSearchField(
        value = searchQuery,
        onValueChange = { searchQuery = it },
        modifier = Modifier.fillMaxWidth(),
        placeholder = stringResource(R.string.settings_search_placeholder),
        leadingIcon = {
            Icon(Icons.Filled.Search, contentDescription = null)
        },
        trailingIcon = {
            if (searchQuery.isNotBlank()) {
                IconButton(onClick = { searchQuery = "" }) {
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
    selectedCategoryNameState: MutableState<String?>,
    advancedExpandedState: MutableState<Boolean>,
    cookieCount: Int = 0,
    onOpenCookieProfiles: () -> Unit = {},
) {
    var selectedCategoryName by selectedCategoryNameState
    var advancedExpanded by advancedExpandedState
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
                    advancedExpanded = false
                    if (category == SettingsCategory.COOKIES) {
                        onOpenCookieProfiles()
                    } else {
                        selectedCategoryName = category.name
                    }
                },
            )
        }
    }
}

@Composable
internal fun SettingsSearchResults(
    searchQueryState: MutableState<String>,
    selectedCategoryNameState: MutableState<String?>,
    advancedExpandedState: MutableState<Boolean>,
    onOpenCookieProfiles: () -> Unit,
) {
    var searchQuery by searchQueryState
    var selectedCategoryName by selectedCategoryNameState
    var advancedExpanded by advancedExpandedState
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
                        searchQuery = ""
                        if (entry.opensCookieProfiles) {
                            onOpenCookieProfiles()
                        } else {
                            if (entry.advanced) advancedExpanded = true
                            selectedCategoryName = entry.category.name
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun SettingsDownloadsSection(
    settings: AppSettings,
    cookieProfiles: List<CookieProfileUi>,
    templates: List<TemplateUi>,
    resources: Resources,
    defaultOptionsState: MutableState<DownloadOptions>,
    showDefaultOptionsState: MutableState<Boolean>,
    destinationTargetState: MutableState<String>,
    destinationLauncher: ManagedActivityResultLauncher<Uri?, Uri?>,
    actions: SettingsActions,
) {
    var defaultOptions by defaultOptionsState
    var showDefaultOptions by showDefaultOptionsState
    var destinationTarget by destinationTargetState
    SectionTitle(stringResource(R.string.nav_downloads))
    SettingsGroup {
        DestinationRow(
            icon = Icons.Filled.FolderOpen,
            title = stringResource(R.string.ui_download_folder),
            subtitle = settings.destinationLabel,
            resetTitle = if (settings.destinationUri.isNotBlank()) {
                stringResource(R.string.ui_use_download_cassandra)
            } else {
                null
            },
            onPick = {
                destinationTarget = "default"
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
            subtitle = settings.videoDestinationLabel.ifBlank {
                stringResource(R.string.ui_same_as_download_folder)
            },
            resetTitle = if (settings.videoDestinationUri.isNotBlank()) {
                stringResource(R.string.ui_use_download_folder_for_video)
            } else {
                null
            },
            onPick = {
                destinationTarget = "video"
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
            subtitle = settings.audioDestinationLabel.ifBlank {
                stringResource(R.string.ui_same_as_download_folder)
            },
            resetTitle = if (settings.audioDestinationUri.isNotBlank()) {
                stringResource(R.string.ui_use_download_folder_for_audio)
            } else {
                null
            },
            onPick = {
                destinationTarget = "audio"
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
            onClick = { showDefaultOptions = !showDefaultOptions },
        )
    }
    if (showDefaultOptions) {
        Spacer(Modifier.height(12.dp))
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(vertical = 8.dp)) {
                DownloadOptionsEditor(
                    options = defaultOptions,
                    onOptionsChange = { defaultOptions = it },
                    cookieProfiles = cookieProfiles,
                    templates = templates,
                    onApplyTemplate = { template ->
                        val candidate = defaultOptions.applyTemplate(template)
                        val error = Arguments.validateOptions(candidate)
                        if (error != null) {
                            actions.showMessage(error)
                        } else {
                            defaultOptions = candidate
                        }
                    },
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalButton(onClick = { defaultOptions = DownloadOptions() },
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
    settings: AppSettings,
    actions: SettingsActions,
) {
    SettingsGroup {
        BackgroundActivityRow()
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DropdownField(
                label = stringResource(R.string.ui_quick_download_quality),
                value = runCatching {
                    QualityPreset.valueOf(settings.quickDownloadPreset)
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
            checked = settings.askBeforeQuickDownload,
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
                    settings.maxConcurrentDownloads,
                ),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.ui_higher_values_can_slow_each_download_and_increas),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = settings.maxConcurrentDownloads.toFloat(),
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
            checked = settings.wifiOnly,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(wifiOnly = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.BatteryChargingFull,
            title = stringResource(R.string.ui_charging_only_by_default),
            checked = settings.chargingOnly,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(chargingOnly = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Link,
            title = stringResource(R.string.ui_allow_metered_networks),
            checked = settings.meteredAllowed,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(meteredAllowed = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.ui_automatic_retry),
            checked = settings.autoRetry,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(autoRetry = checked) }
            },
        )
        if (settings.autoRetry) {
            Column(
                modifier = Modifier.padding(
                    horizontal = 18.dp,
                    vertical = 14.dp,
                ),
            ) {
                DropdownField(
                    label = stringResource(R.string.ui_maximum_automatic_retries),
                    value = settings.maxAutoRetries,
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
    settings: AppSettings,
    actions: SettingsActions,
) {
    SettingsGroup {
        SettingSwitch(
            icon = Icons.Filled.Wifi,
            title = stringResource(R.string.settings_auto_wifi_heavy),
            subtitle = stringResource(R.string.settings_auto_wifi_heavy_sub),
            checked = settings.autoWifiForHeavy,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(autoWifiForHeavy = checked) }
            },
        )
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DropdownField(
                label = stringResource(R.string.settings_storage_budget),
                value = settings.storageBudgetGb,
                options = listOf(0, 2, 5, 10, 20, 50, 100),
                optionLabel = { it.toString() },
                onValueChange = { value ->
                    actions.updateSettings { it.copy(storageBudgetGb = value) }
                },
            )
            Spacer(Modifier.height(12.dp))
            DropdownField(
                label = stringResource(R.string.settings_retention),
                value = settings.retentionDays,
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
    settings: AppSettings,
    context: Context,
    actions: SettingsActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppearancePreview(settings = settings)

        AccentSelectionRow(
            settings = settings,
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
                checked = settings.dynamicColor &&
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
                        settings.themeMode == ThemeMode.DARK ||
                        settings.themeMode == ThemeMode.AMOLED
                    ) {
                        R.string.state_on
                    } else {
                        R.string.adv_off
                    },
                ),
                checked = settings.themeMode == ThemeMode.DARK ||
                    settings.themeMode == ThemeMode.AMOLED,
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
            value = settings.themeMode,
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
                checked = settings.compactCards,
                onCheckedChange = { checked ->
                    actions.updateSettings { it.copy(compactCards = checked) }
                },
            )
            SettingSwitch(
                icon = Icons.Filled.Visibility,
                title = stringResource(R.string.ui_show_thumbnails),
                checked = settings.showThumbnails,
                onCheckedChange = { checked ->
                    actions.updateSettings { it.copy(showThumbnails = checked) }
                },
            )
        }
    }
}

@Composable
private fun AppearancePreview(settings: AppSettings) {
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
    settings: AppSettings,
    onSelect: (com.wyzro.cassandra.ui.theme.AccentChoice) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedChoice = AccentChoices.firstOrNull { it.argb == settings.seedColorArgb }
    val selectedLabel = if (settings.dynamicColor) {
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
                    tint = if (settings.dynamicColor) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color(settings.seedColorArgb)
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
                val selected = !settings.dynamicColor &&
                    settings.seedColorArgb == choice.argb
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
    settings: AppSettings,
    actions: SettingsActions,
) {
    SectionTitle(stringResource(R.string.settings_accessibility))
    SettingsGroup {
        SettingSwitch(
            icon = Icons.Filled.Subtitles,
            title = stringResource(R.string.a11y_caption_first),
            subtitle = stringResource(R.string.a11y_caption_first_sub),
            checked = settings.captionFirst,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(captionFirst = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Visibility,
            title = stringResource(R.string.a11y_high_contrast),
            checked = settings.highContrast,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(highContrast = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.a11y_reduce_motion),
            checked = settings.reduceMotion,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(reduceMotion = checked) }
            },
        )
    }
}

@Composable
internal fun SettingsPrivacySection(
    settings: AppSettings,
    context: Context,
    actions: SettingsActions,
) {
    SettingsGroup {
        SettingSwitch(
            icon = Icons.Filled.VisibilityOff,
            title = stringResource(R.string.ui_incognito_downloads),
            subtitle = stringResource(R.string.ui_suppress_stored_logs_thumbnails_and_finished_his),
            checked = settings.incognito,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(incognito = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.Notifications,
            title = stringResource(R.string.ui_download_notifications),
            checked = settings.notificationsEnabled,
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
            checked = settings.secureScreen,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(secureScreen = checked) }
            },
        )
        SettingSwitch(
            icon = Icons.Filled.History,
            title = stringResource(R.string.ui_keep_download_history),
            subtitle = stringResource(R.string.ui_turning_this_off_clears_finished_history_now),
            checked = settings.keepHistory,
            onCheckedChange = { checked ->
                actions.updateSettings { it.copy(keepHistory = checked) }
                if (!checked) actions.clearHistory()
            },
        )
        if (settings.keepHistory) {
            Column(
                modifier = Modifier.padding(
                    horizontal = 18.dp,
                    vertical = 14.dp,
                ),
            ) {
                DropdownField(
                    label = stringResource(R.string.ui_history_limit),
                    value = settings.historyLimit,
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
                value = settings.logRetentionDays,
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
    advancedExpandedState: MutableState<Boolean>,
) {
    var advancedExpanded by advancedExpandedState
    FilledTonalButton(onClick = { advancedExpanded = !advancedExpanded },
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
    settings: AppSettings,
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
                    settings.engineVersion.ifBlank {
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
                if (settings.engineLastCheckedMillis > 0) {
                    add(
                        "checked " +
                            Formatting.dateTime(settings.engineLastCheckedMillis),
                    )
                }
            }.joinToString(" · "),
        )
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            DropdownField(
                label = stringResource(R.string.ui_update_channel),
                value = settings.updateChannel,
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
            checked = settings.autoCheckEngineUpdates,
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
            checked = settings.autoUpdateEngine,
            onCheckedChange = { checked ->
                actions.updateSettings {
                    it.copy(autoUpdateEngine = checked)
                }
            },
        )
        PotProviderSettings(settings = settings, actions = actions)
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
    settings: AppSettings,
    actions: SettingsActions,
) {
    val scope = rememberCoroutineScope()
    var baseUrlText by rememberSaveable { mutableStateOf(settings.potProviderBaseUrl) }
    var baseUrlDirty by rememberSaveable { mutableStateOf(false) }
    var lastSyncedUrl by rememberSaveable {
        mutableStateOf(settings.potProviderBaseUrl)
    }
    var pingState by rememberSaveable { mutableStateOf("idle") }
    // Follow external changes (initial load, backup import) unless the
    // user is mid-edit; local edits persist after a short pause.
    LaunchedEffect(settings.potProviderBaseUrl) {
        if (settings.potProviderBaseUrl != lastSyncedUrl && !baseUrlDirty) {
            baseUrlText = settings.potProviderBaseUrl
            lastSyncedUrl = settings.potProviderBaseUrl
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
        checked = settings.potProviderEnabled,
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
                settings.potProviderEnabled && normalizedUrl == null ->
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


package com.wyzro.cassandra.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.wyzro.cassandra.R
internal enum class SettingsCategory {
    DOWNLOADS,
    STORAGE,
    APPEARANCE,
    COOKIES,
    PRIVACY,
    ADVANCED,
    BACKUP,
    ABOUT,
}

/** Dedicated configuration pages under Advanced. */
internal enum class SettingsFeaturePage {
    ENGINE,
    PO_TOKEN,
    HEALTH,
    AUTOMATION,
    TEMPLATES,
    OBSERVED,
}

internal data class SettingsSearchEntry(
    val category: SettingsCategory,
    val titleRes: Int,
    val keywords: String,
    val opensCookieProfiles: Boolean = false,
    val opensAdvancedDefaults: Boolean = false,
    val opensDefaultOptions: Boolean = false,
    val featurePage: SettingsFeaturePage? = null,
)

@Composable
internal fun featurePageLabel(page: SettingsFeaturePage): String = stringResource(
    when (page) {
        SettingsFeaturePage.ENGINE -> R.string.ui_download_engine
        SettingsFeaturePage.PO_TOKEN -> R.string.pot_provider_title
        SettingsFeaturePage.HEALTH -> R.string.health_title
        SettingsFeaturePage.AUTOMATION -> R.string.automation_title
        SettingsFeaturePage.TEMPLATES -> R.string.ui_command_templates
        SettingsFeaturePage.OBSERVED -> R.string.ui_observed_sources
    },
)

internal enum class ClearAction {
    HISTORY,
    LOGS,
    ARCHIVE,
    TEMPORARY,
}

@Composable
internal fun categoryLabel(category: SettingsCategory): String = stringResource(
    when (category) {
        SettingsCategory.DOWNLOADS -> R.string.cat_downloads
        SettingsCategory.STORAGE -> R.string.storage_title
        SettingsCategory.APPEARANCE -> R.string.ui_appearance
        SettingsCategory.COOKIES -> R.string.nav_cookies
        SettingsCategory.PRIVACY -> R.string.ui_privacy
        SettingsCategory.ADVANCED -> R.string.settings_advanced
        SettingsCategory.BACKUP -> R.string.settings_section_backup
        SettingsCategory.ABOUT -> R.string.ui_about
    },
)

@Composable
internal fun categorySubtitle(category: SettingsCategory): String = stringResource(
    when (category) {
        SettingsCategory.DOWNLOADS -> R.string.settings_downloads_sub
        SettingsCategory.STORAGE -> R.string.settings_storage_sub
        SettingsCategory.APPEARANCE -> R.string.settings_appearance_sub
        SettingsCategory.COOKIES -> R.string.settings_cookies_sub
        SettingsCategory.PRIVACY -> R.string.settings_privacy_sub
        SettingsCategory.ADVANCED -> R.string.settings_advanced_sub
        SettingsCategory.BACKUP -> R.string.settings_backup_sub
        SettingsCategory.ABOUT -> R.string.settings_about_sub
    },
)

internal val settingsSearchEntries = listOf(
    SettingsSearchEntry(
        SettingsCategory.STORAGE,
        R.string.ui_download_folder,
        "folder destination directory",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_default_download_options,
        "defaults quality mode subtitles metadata",
        opensDefaultOptions = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.ADVANCED,
        R.string.preview_advanced,
        "advanced options defaults yt-dlp flags aria2c aria2 sponsorblock subtitles chapters lyrics dearrow po token",
        opensAdvancedDefaults = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.background_activity,
        "background battery optimization",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_quick_download_quality,
        "quick quality share",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_ask_before_quick_download,
        "quick share ask",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.settings_concurrent_downloads_title,
        "concurrent parallel queue",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.ui_wi_fi_only_by_default, "wifi wi-fi network"),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_charging_only_by_default,
        "charging battery",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_allow_metered_networks,
        "metered mobile data",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.ui_automatic_retry, "retry failure"),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_maximum_automatic_retries,
        "retry maximum",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.settings_auto_wifi_heavy, "heavy large wifi wi-fi"),
    SettingsSearchEntry(
        SettingsCategory.STORAGE,
        R.string.settings_storage_budget_title,
        "storage budget limit",
    ),
    SettingsSearchEntry(
        SettingsCategory.STORAGE,
        R.string.settings_retention_title,
        "retention delete old",
    ),
    SettingsSearchEntry(
        SettingsCategory.ADVANCED,
        R.string.ui_download_engine,
        "engine yt-dlp version",
        featurePage = SettingsFeaturePage.ENGINE,
    ),
    SettingsSearchEntry(
        SettingsCategory.ADVANCED,
        R.string.ui_update_channel,
        "engine nightly stable channel",
        featurePage = SettingsFeaturePage.ENGINE,
    ),
    SettingsSearchEntry(
        SettingsCategory.ADVANCED,
        R.string.engine_updates_title,
        "engine update automatic check",
        featurePage = SettingsFeaturePage.ENGINE,
    ),
    SettingsSearchEntry(
        SettingsCategory.ADVANCED,
        R.string.pot_provider_title,
        "po token proof origin provider youtube",
        featurePage = SettingsFeaturePage.PO_TOKEN,
    ),
    SettingsSearchEntry(
        SettingsCategory.ADVANCED,
        R.string.health_title,
        "health repair diagnostics verify fix stuck ffmpeg aria2c",
        featurePage = SettingsFeaturePage.HEALTH,
    ),
    SettingsSearchEntry(
        SettingsCategory.ADVANCED,
        R.string.automation_title,
        "automation intent token tasker broadcast",
        featurePage = SettingsFeaturePage.AUTOMATION,
    ),
    SettingsSearchEntry(
        SettingsCategory.ADVANCED,
        R.string.ui_command_templates,
        "template command arguments",
        featurePage = SettingsFeaturePage.TEMPLATES,
    ),
    SettingsSearchEntry(
        SettingsCategory.ADVANCED,
        R.string.ui_observed_sources,
        "observed watch playlist channel",
        featurePage = SettingsFeaturePage.OBSERVED,
    ),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.language, "language locale"),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_theme, "theme dark light"),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.ui_dynamic_color,
        "wallpaper theme dynamic",
    ),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.appearance_accent, "theme palette cappuccino midnight blue graphite lime deep violet emerald ice cream blue sky lagoon forest honey sunset ruby"),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_compact_download_cards, "compact cards"),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_show_thumbnails, "thumbnail artwork"),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.a11y_caption_first,
        "accessibility caption subtitle",
    ),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.a11y_high_contrast,
        "accessibility contrast",
    ),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.a11y_reduce_motion,
        "accessibility motion animation",
    ),
    SettingsSearchEntry(
        SettingsCategory.COOKIES,
        R.string.ui_cookie_profiles,
        "account accounts cookie login session", opensCookieProfiles = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_incognito_downloads,
        "incognito private",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.ui_download_notifications, "notification"),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_system_notification_settings,
        "notification system",
    ),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_secure_screen,
        "secure screen screenshot",
    ),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_keep_download_history, "history"),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_history_limit, "history limit"),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_log_retention, "log retention"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.update_check, "update version"),
    SettingsSearchEntry(
        SettingsCategory.ABOUT,
        R.string.app_update_channel,
        "app update channel stable beta prerelease",
    ),
    SettingsSearchEntry(SettingsCategory.STORAGE, R.string.storage_title, "storage space"),
    SettingsSearchEntry(SettingsCategory.STORAGE, R.string.duplicates_title, "duplicate"),
    SettingsSearchEntry(SettingsCategory.BACKUP, R.string.ui_export_backup, "backup export"),
    SettingsSearchEntry(
        SettingsCategory.BACKUP,
        R.string.ui_restore_backup,
        "backup restore import",
    ),
    SettingsSearchEntry(SettingsCategory.STORAGE, R.string.ui_clear_download_history, "clear history"),
    SettingsSearchEntry(SettingsCategory.STORAGE, R.string.ui_clear_all_task_logs, "clear logs"),
    SettingsSearchEntry(SettingsCategory.STORAGE, R.string.ui_clear_download_archive, "clear archive"),
    SettingsSearchEntry(
        SettingsCategory.STORAGE,
        R.string.ui_clear_cache_and_finished_temporary_files,
        "clear cache temporary",
    ),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.about_creator, "creator author github wyzro"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.about_license, "license gpl"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.about_terms, "terms conditions"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_third_party_notices, "notices license"),
)

/** One figure of the storage summary: the value leads, the label sits under it. */
@Composable
internal fun StorageStat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
        )
    }
}

package com.wyzro.cassandra.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wyzro.cassandra.R
import androidx.compose.runtime.setValue
internal enum class SettingsCategory {
    DOWNLOADS,
    APPEARANCE,
    PRIVACY,
    ABOUT,
}

internal data class SettingsSearchEntry(
    val category: SettingsCategory,
    val titleRes: Int,
    val keywords: String,
    val advanced: Boolean = false,
    val opensCookieProfiles: Boolean = false,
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
        SettingsCategory.APPEARANCE -> R.string.ui_appearance
        SettingsCategory.PRIVACY -> R.string.ui_privacy
        SettingsCategory.ABOUT -> R.string.ui_about
    },
)

@Composable
internal fun categorySubtitle(category: SettingsCategory): String = stringResource(
    when (category) {
        SettingsCategory.DOWNLOADS -> R.string.settings_downloads_sub
        SettingsCategory.APPEARANCE -> R.string.settings_appearance_sub
        SettingsCategory.PRIVACY -> R.string.settings_privacy_sub
        SettingsCategory.ABOUT -> R.string.settings_about_sub
    },
)

internal val settingsSearchEntries = listOf(
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_download_folder,
        "folder destination directory tujuan folder penyimpanan",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_default_download_options,
        "defaults quality mode subtitles metadata bawaan kualitas mode",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_quick_download_quality,
        "quick quality share kualitas cepat bagikan",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_ask_before_quick_download,
        "quick share ask tanya cepat bagikan",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.settings_concurrent_downloads_title,
        "concurrent parallel queue bersamaan paralel antrean",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.ui_wi_fi_only_by_default, "wifi wi-fi network jaringan"),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_charging_only_by_default,
        "charging battery pengisian daya baterai",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_allow_metered_networks,
        "metered mobile data seluler kuota",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.ui_automatic_retry, "retry failure coba lagi gagal"),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_maximum_automatic_retries,
        "retry maximum maksimum coba lagi",
    ),
    SettingsSearchEntry(SettingsCategory.DOWNLOADS, R.string.settings_auto_wifi_heavy, "heavy large wifi besar wi-fi"),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.settings_storage_budget,
        "storage budget limit penyimpanan anggaran batas",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.settings_retention,
        "retention delete old retensi hapus lama",
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_download_engine,
        "engine yt-dlp version mesin versi", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_update_channel,
        "engine nightly stable channel saluran mesin", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_check_for_engine_updates,
        "engine update mesin pembaruan", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_update_engine_automatically,
        "engine update automatic mesin pembaruan otomatis", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_command_templates,
        "template command arguments perintah argumen", advanced = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.DOWNLOADS,
        R.string.ui_observed_sources,
        "observed watch playlist channel terpantau pantau", advanced = true,
    ),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.language, "language locale bahasa"),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_theme, "theme dark light tema gelap terang"),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.ui_dynamic_color,
        "dynamic color wallpaper warna dinamis",
    ),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_seed_color, "seed color warna"),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_compact_download_cards, "compact cards ringkas kartu"),
    SettingsSearchEntry(SettingsCategory.APPEARANCE, R.string.ui_show_thumbnails, "thumbnail artwork gambar mini"),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.a11y_caption_first,
        "accessibility caption subtitle aksesibilitas takarir",
    ),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.a11y_high_contrast,
        "accessibility contrast aksesibilitas kontras",
    ),
    SettingsSearchEntry(
        SettingsCategory.APPEARANCE,
        R.string.a11y_reduce_motion,
        "accessibility motion animation aksesibilitas gerak animasi",
    ),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_cookie_profiles,
        "account accounts cookie login session akun masuk sesi", opensCookieProfiles = true,
    ),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_incognito_downloads,
        "incognito private penyamaran pribadi",
    ),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_download_notifications, "notification notifikasi"),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_system_notification_settings,
        "notification system notifikasi sistem",
    ),
    SettingsSearchEntry(
        SettingsCategory.PRIVACY,
        R.string.ui_secure_screen,
        "secure screen screenshot layar aman tangkapan",
    ),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_keep_download_history, "history riwayat"),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_history_limit, "history limit riwayat batas"),
    SettingsSearchEntry(SettingsCategory.PRIVACY, R.string.ui_log_retention, "log retention catatan retensi"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.update_check, "update version pembaruan versi"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.storage_title, "storage space penyimpanan ruang"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.duplicates_title, "duplicate duplikat"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_export_backup, "backup export cadangan ekspor"),
    SettingsSearchEntry(
        SettingsCategory.ABOUT,
        R.string.ui_restore_backup,
        "backup restore import cadangan pulihkan impor",
    ),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_clear_download_history, "clear history hapus riwayat"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_clear_all_task_logs, "clear logs hapus catatan"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_clear_download_archive, "clear archive hapus arsip"),
    SettingsSearchEntry(
        SettingsCategory.ABOUT,
        R.string.ui_clear_cache_and_finished_temporary_files,
        "clear cache temporary hapus sementara",
    ),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.about_creator, "creator author github wyzro pembuat"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.about_license, "license gpl lisensi"),
    SettingsSearchEntry(SettingsCategory.ABOUT, R.string.ui_third_party_notices, "notices license lisensi"),
)

@Composable
internal fun StorageStat(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.height(84.dp),
        shape = MaterialTheme.shapes.large,
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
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
}

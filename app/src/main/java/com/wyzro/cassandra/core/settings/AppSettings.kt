package com.wyzro.cassandra.core.settings

import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.ThemeMode
import com.wyzro.cassandra.core.model.UpdateChannel
import kotlinx.serialization.Serializable

@Serializable
data class AppSettings(
    val defaultOptions: DownloadOptions = DownloadOptions(),
    val destinationUri: String = "",
    val destinationLabel: String = "Download/Cassandra",
    val videoDestinationUri: String = "",
    val videoDestinationLabel: String = "",
    val audioDestinationUri: String = "",
    val audioDestinationLabel: String = "",
    val maxConcurrentDownloads: Int = 2,
    val maxConcurrentProbes: Int = 2,
    val wifiOnly: Boolean = false,
    val chargingOnly: Boolean = false,
    val meteredAllowed: Boolean = true,
    val autoRetry: Boolean = true,
    val maxAutoRetries: Int = 3,
    val notificationsEnabled: Boolean = true,
    val incognito: Boolean = false,
    val dynamicColor: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val seedColorArgb: Long = 0xFF6750A4,
    val compactCards: Boolean = false,
    val showThumbnails: Boolean = true,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val autoCheckEngineUpdates: Boolean = true,
    val autoUpdateEngine: Boolean = true,
    val engineVersion: String = "",
    val engineLastCheckedMillis: Long = 0,
    val engineLastUpdatedMillis: Long = 0,
    val quickDownloadPreset: String = "BEST",
    val lastSearchSource: String = "YOUTUBE",
    val askBeforeQuickDownload: Boolean = true,
    val autoDownloadSharedLinks: Boolean = true,
    val clipboardSuggestions: Boolean = true,
    val keepHistory: Boolean = true,
    val historyLimit: Int = 500,
    val logRetentionDays: Int = 14,
    val secureScreen: Boolean = false,
    val firstRunComplete: Boolean = false,
    val captionFirst: Boolean = false,
    val highContrast: Boolean = false,
    val reduceMotion: Boolean = false,
    val storageBudgetGb: Int = 0,
    val retentionDays: Int = 0,
    val autoWifiForHeavy: Boolean = false,
    val heavyThresholdMb: Int = 200,
) {
    fun destinationFor(mode: DownloadMode): String = when (mode) {
        DownloadMode.VIDEO -> videoDestinationUri.ifBlank { destinationUri }
        DownloadMode.AUDIO -> audioDestinationUri.ifBlank { destinationUri }
        DownloadMode.SUBTITLES, DownloadMode.CUSTOM -> destinationUri
    }
}

package com.wyzro.cassandra.feature

import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.withAdvancedDefaults
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.core.util.Urls

/**
 * The single enqueue planning path shared by Home and Quick Download.
 *
 * Both entry points must produce identical specs for the same input:
 * caption-first defaults, destination for the mode, incognito, and the
 * automatic Wi-Fi rule for heavy or metered downloads are applied here
 * exactly once. Callers only supply freshly loaded settings and persist
 * the resulting plan.
 */
object EnqueueDownloads {
    data class Plan(
        val specs: List<DownloadSpec>,
        val wifiOnly: Boolean?,
        val effectiveOptions: DownloadOptions,
    )

    fun effectiveOptions(settings: AppSettings, options: DownloadOptions): DownloadOptions {
        // Advanced options live in Settings defaults and apply to every
        // download; values set explicitly for this download are kept.
        val merged = options.withAdvancedDefaults(
            settings.defaultOptions,
            defaultsWin = false,
        )
        return if (settings.captionFirst) {
            merged.copy(
                writeSubtitles = true,
                writeAutoSubtitles = true,
                embedSubtitles = true,
            )
        } else {
            merged
        }
    }

    fun planUrls(
        settings: AppSettings,
        urls: List<String>,
        options: DownloadOptions,
        meteredNetwork: Boolean,
        titleFallback: (String) -> String = { it },
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
        destinationUriOverride: String = "",
    ): Plan {
        val effective = effectiveOptions(settings, options)
        val specs = urls.map { url ->
            // Per-item options are keyed by URL; caption defaults and
            // the destination follow each item's effective mode.
            val itemOptions = effectiveOptions(
                settings,
                perItemOptions[url] ?: options,
            )
            DownloadSpec(
                url = url,
                title = Urls.displayHost(url).ifBlank { titleFallback(url) },
                options = itemOptions,
                destinationUri = destinationUriOverride.ifBlank {
                    settings.destinationFor(itemOptions.mode)
                },
                incognito = settings.incognito,
            )
        }
        return Plan(
            specs = specs,
            wifiOnly = if (settings.autoWifiForHeavy && meteredNetwork) true else null,
            effectiveOptions = effective,
        )
    }

    fun planMetadata(
        settings: AppSettings,
        url: String,
        metadata: MediaMetadata,
        selectedEntries: List<PlaylistEntry>,
        options: DownloadOptions,
        wifiOnlyOverride: Boolean? = null,
        perItemOptions: Map<String, DownloadOptions> = emptyMap(),
        destinationUriOverride: String = "",
    ): Plan {
        val effective = effectiveOptions(settings, options)
        val wifiOnly = wifiOnlyOverride ?: if (
            settings.autoWifiForHeavy &&
            LibraryInsights.estimatePresetBytes(metadata.formats, effective.preset) >
            settings.heavyThresholdMb * 1024L * 1024L
        ) {
            true
        } else {
            null
        }
        val specs = if (metadata.isPlaylist) {
            selectedEntries.map { entry ->
                // Per-item options are keyed by entry id, falling back
                // to the entry URL when the extractor gave no id.
                val itemOptions = effectiveOptions(
                    settings,
                    perItemOptions[entry.id.ifBlank { entry.url }] ?: options,
                )
                DownloadSpec(
                    url = entry.url,
                    title = entry.title,
                    thumbnailUrl = entry.thumbnailUrl,
                    extractor = metadata.extractor,
                    mediaId = entry.id,
                    uploader = entry.uploader,
                    durationSeconds = entry.durationSeconds,
                    playlistId = metadata.playlistId,
                    playlistTitle = metadata.playlistTitle,
                    playlistIndex = entry.index,
                    options = itemOptions,
                    destinationUri = destinationUriOverride.ifBlank {
                        settings.destinationFor(itemOptions.mode)
                    },
                    incognito = settings.incognito,
                    // Entry formats are unknown; audio can still be
                    // estimated from duration and target quality.
                    estimatedBytes = if (
                        itemOptions.mode ==
                        com.wyzro.cassandra.core.model.DownloadMode.AUDIO
                    ) {
                        LibraryInsights.estimateAudioBytes(
                            emptyList(),
                            entry.durationSeconds,
                            itemOptions.audioFormat,
                            itemOptions.audioQuality,
                        )
                    } else {
                        0L
                    },
                )
            }
        } else {
            listOf(
                DownloadSpec(
                    url = metadata.webpageUrl.ifBlank { url },
                    title = metadata.title,
                    thumbnailUrl = metadata.thumbnailUrl,
                    extractor = metadata.extractor,
                    mediaId = metadata.id,
                    uploader = metadata.uploader.ifBlank { metadata.channel },
                    durationSeconds = metadata.durationSeconds,
                    options = effective,
                    destinationUri = destinationUriOverride.ifBlank {
                        settings.destinationFor(effective.mode)
                    },
                    incognito = settings.incognito,
                    estimatedBytes = LibraryInsights.estimateDownloadBytes(
                        metadata,
                        effective,
                    ),
                ),
            )
        }
        return Plan(specs = specs, wifiOnly = wifiOnly, effectiveOptions = effective)
    }
}

/**
 * Idempotent submit gate for one logical submission. The first caller wins;
 * recreations and double taps for the same key are rejected until the
 * submission finishes or fails and the gate is released.
 */
class SubmitGate {
    private var activeKey: String? = null

    @Synchronized
    fun tryBegin(key: String): Boolean {
        if (activeKey != null) return false
        activeKey = key
        return true
    }

    @Synchronized
    fun finish(key: String) {
        if (activeKey == key) activeKey = null
    }

    @Synchronized
    fun isActive(key: String): Boolean = activeKey == key
}

package com.wyzro.cassandra.core.model

/**
 * Upper bounds that keep one very large input from turning into
 * unbounded queue, history, log, or search work. Values preserve the
 * limits the app already enforced in scattered places (observed-source
 * checks, cleanup, search history) so applying them centrally does not
 * silently shrink what existing users could already store.
 */
object LoadCaps {
    /** URLs or playlist entries accepted by one enqueue plan. */
    const val MAX_ENQUEUE_ITEMS = 500

    /** Entries one observed-source check may enqueue. */
    const val MAX_OBSERVED_ENTRIES_PER_CHECK = 500

    /** Due observed sources one worker run may process. */
    const val MAX_OBSERVED_SOURCES_PER_RUN = 10

    /** Finished tasks cleanup keeps, however large the setting is. */
    const val MAX_HISTORY_LIMIT = 10_000

    /** Days task logs are kept, however large the setting is. */
    const val MAX_LOG_RETENTION_DAYS = 365

    /** Log rows kept per task; mirrors the engine writer cap. */
    const val MAX_LOG_ROWS_PER_TASK = 5_000

    /** Log rows loaded for display for one task. */
    const val MAX_LOG_ROWS_OBSERVED = 2_000

    /** Persisted search-history entries. */
    const val MAX_SEARCH_HISTORY_ENTRIES = 12

    /** Characters kept from one search query. */
    const val MAX_SEARCH_QUERY_CHARS = 200

    /** Results requested from one search. */
    const val MAX_SEARCH_RESULTS = 50

    fun cappedEnqueueCount(requested: Int): Int =
        requested.coerceIn(0, MAX_ENQUEUE_ITEMS)

    fun truncatedEnqueueCount(requested: Int): Int =
        (requested - MAX_ENQUEUE_ITEMS).coerceAtLeast(0)

    fun effectiveHistoryLimit(requested: Int): Int =
        requested.coerceIn(1, MAX_HISTORY_LIMIT)

    fun effectiveLogRetentionDays(requested: Int): Int =
        requested.coerceIn(1, MAX_LOG_RETENTION_DAYS)

    fun effectiveSearchResultLimit(requested: Int): Int =
        if (requested <= 0) 0 else requested.coerceAtMost(MAX_SEARCH_RESULTS)

    fun cappedSearchQuery(query: String): String =
        query.trim().take(MAX_SEARCH_QUERY_CHARS)
}

/** What one metadata probe is listing, for its total deadline. */
enum class ProbeKind {
    SEARCH,
    SINGLE,
    PLAYLIST,
}

/**
 * Total deadline for one metadata probe. The per-socket timeout alone
 * cannot bound a probe: a host that trickles bytes resets it on every
 * read, so the process (and one of the two analyzing slots) could be
 * held indefinitely. Search asks for a short result list and gets the
 * shortest budget; a flat playlist or channel listing pages through
 * many entries and legitimately takes longer, so it gets the longest.
 * A user-raised socket timeout is respected by extending the budget
 * past one full socket window. User-configured request pacing
 * (`--sleep-requests`, emitted for probes too) extends it further by
 * a per-kind request allowance, since extraction makes many requests
 * and a playlist listing pages through many more. The total is
 * capped so the bound always holds even for extreme pacing values.
 */
fun probeDeadlineMillis(
    kind: ProbeKind,
    socketTimeoutSeconds: Int,
    sleepRequestsSeconds: Int = 0,
): Long {
    val baseMillis = when (kind) {
        ProbeKind.SEARCH -> 90_000L
        ProbeKind.SINGLE -> 120_000L
        ProbeKind.PLAYLIST -> 300_000L
    }
    val pacedRequests = when (kind) {
        ProbeKind.SEARCH -> 5
        ProbeKind.SINGLE -> 15
        ProbeKind.PLAYLIST -> 30
    }
    val socketMillis = socketTimeoutSeconds.coerceIn(5, 300) * 1_000L
    val pacingMillis =
        sleepRequestsSeconds.coerceIn(0, 3_600) * 1_000L * pacedRequests
    return (maxOf(baseMillis, socketMillis + baseMillis / 2) + pacingMillis)
        .coerceAtMost(1_800_000L)
}

/**
 * Whether a background worker that asked to retry should run again.
 * [attemptCount] is WorkManager's zero-based run attempt count, so a
 * budget of 5 allows the first run plus five retries. Periodic work
 * is rescheduled by its period either way; the budget only stops a
 * failing one-time request from retrying forever.
 */
fun shouldRetryWorker(attemptCount: Int, maxRetries: Int): Boolean =
    attemptCount < maxRetries.coerceAtLeast(0)

/** Minimum spacing between startup-triggered engine update checks. */
const val ENGINE_CHECK_MIN_INTERVAL_MILLIS = 24L * 60 * 60 * 1000

/**
 * Whether the one-time engine check enqueued at app startup should
 * run. The daily periodic check already sets the intended cadence,
 * so a startup check inside the interval would only repeat the
 * network update check on every cold start. Urgent checks (a stale
 * engine the user still wants maintained) and WorkManager retries of
 * an already-started check always run; a missing or future timestamp
 * never suppresses the check.
 */
fun startupEngineCheckDue(
    lastCheckedMillis: Long,
    nowMillis: Long,
    urgent: Boolean,
    attemptCount: Int,
): Boolean =
    urgent ||
        attemptCount > 0 ||
        lastCheckedMillis <= 0L ||
        lastCheckedMillis > nowMillis ||
        nowMillis - lastCheckedMillis >= ENGINE_CHECK_MIN_INTERVAL_MILLIS

/**
 * Whether an observed-source worker run may start another source.
 * WorkManager stops a worker after roughly ten minutes, while one
 * source probe may run for its full timeout, so a run only starts a
 * source when the whole per-source reserve still fits the run budget.
 * Remaining due sources are handed to a continuation run instead of
 * being cut off mid-probe with their claim lease still held.
 */
fun observedRunCanStartAnotherSource(
    elapsedMillis: Long,
    budgetMillis: Long,
    reserveMillis: Long,
): Boolean =
    elapsedMillis.coerceAtLeast(0) + reserveMillis.coerceAtLeast(0) <=
        budgetMillis.coerceAtLeast(0)

/**
 * Stage of the continuation run that takes over deferred observed
 * sources. Continuations alternate between two unique-work names so
 * a run never enqueues its successor under its own name.
 */
fun nextObservedContinuationStage(stage: Int): Int =
    if (stage == 1) 0 else 1

/** Continuation runs one observed-source check may chain. */
const val MAX_OBSERVED_CONTINUATION_DEPTH = 4

/**
 * Whether a run at [depth] may hand deferred sources to a
 * continuation. The chain is bounded so sources that become due
 * again while it drains cannot keep it probing back to back past
 * the periodic cadence; anything left waits for the next periodic
 * run. The first run is depth 0.
 */
fun observedContinuationAllowed(depth: Int): Boolean =
    depth in 0 until MAX_OBSERVED_CONTINUATION_DEPTH

/**
 * The options a download runs with in Safe mode.
 *
 * Frequent per-download choices survive (mode, quality preset,
 * container, audio format, subtitles, SponsorBlock mode, trimming,
 * filename template, embed toggles). Everything that comes from
 * advanced defaults or can inject arguments, credentials, or an
 * external downloader is reset to stock: custom and extractor
 * arguments, custom command, aria2c, cookie profile, PO token,
 * proxy and header overrides, format selector/sort, remux/recode,
 * network and retry tuning, and playlist filters. A custom-format
 * or custom-command download falls back to a compatible video
 * download instead of failing. Stored settings are never modified;
 * turning Safe mode off restores the previous behavior.
 */
fun DownloadOptions.sanitizedForSafeMode(): DownloadOptions {
    val stock = DownloadOptions()
    return copy(
        format = format.copy(
            mode = if (mode == DownloadMode.CUSTOM) DownloadMode.VIDEO else mode,
            preset = if (preset == QualityPreset.CUSTOM_FORMAT) {
                QualityPreset.COMPATIBILITY
            } else {
                preset
            },
            formatSelector = "",
            formatSort = "",
            mergeOutputFormat = if (mode == DownloadMode.VIDEO ||
                mode == DownloadMode.CUSTOM
            ) {
                "mp4"
            } else {
                mergeOutputFormat
            },
            remuxVideo = "",
            recodeVideo = "",
            audioMultistreams = false,
            videoMultistreams = false,
            preferFreeFormats = false,
            checkFormatsMode = "",
            formatSortForce = false,
            keepVideo = false,
            convertThumbnails = "",
            fixupPolicy = "",
            hlsUseMpegts = false,
            cropAspect = CropAspect.OFF,
        ),
        metadata = metadata.copy(
            writeLinkFormat = "",
            writeComments = false,
            embedInfoJson = false,
            writePlaylistMetafiles = false,
            parseMetadata = "",
            replaceMetadataFields = "",
            replaceMetadataRegex = "",
            replaceMetadataReplacement = "",
            markWatchedMode = "",
            coverArtUrl = "",
            deArrow = false,
        ),
        sponsorBlock = sponsorBlock.copy(
            sponsorBlockApi = "",
            downloadSections = "",
            previewSegments = false,
        ),
        file = file.copy(
            restrictFilenames = false,
            trimFilenames = 0,
            downloadArchive = false,
            noOverwrites = false,
            continueDownload = true,
            forceOverwrites = false,
            windowsFilenames = false,
            noMtime = false,
            keepFragments = false,
            minFileSize = "",
            maxFileSize = "",
        ),
        auth = stock.auth,
        network = stock.network,
        playlist = playlist.copy(
            matchFilters = "",
            breakMatchFilters = "",
            liveFromStart = false,
            waitForVideoSeconds = 0,
            playlistReverse = false,
            playlistRandom = false,
            dateAfter = "",
            dateBefore = "",
            minViews = 0,
            maxViews = 0,
            matchTitle = "",
            rejectTitle = "",
            breakOnFilter = false,
            skipPlaylistAfterErrors = 0,
            lazyPlaylist = false,
            breakOnExisting = false,
            playlistItems = "",
            maxDownloads = 0,
        ),
        retry = stock.retry,
        custom = stock.custom,
    )
}

/** Stable format choices for sites with a well-known best container. */
enum class StableSitePreset {
    YOUTUBE_COMPATIBLE_MP4,
    SOCIAL_BEST_COMPATIBLE,
    SOUNDCLOUD_MP3,
}

/**
 * The stable preset for [url], or null for any other site. Host
 * matching is exact or a subdomain of the listed domain, so a
 * lookalike host such as `youtube.com.example.test` never matches.
 */
fun stableSitePresetForUrl(url: String): StableSitePreset? {
    val host = hostOf(url)
    fun matches(vararg domains: String): Boolean = domains.any { domain ->
        host == domain || host.endsWith(".$domain")
    }
    return when {
        matches("youtube.com", "youtu.be", "youtube-nocookie.com") ->
            StableSitePreset.YOUTUBE_COMPATIBLE_MP4
        matches("tiktok.com", "instagram.com") ->
            StableSitePreset.SOCIAL_BEST_COMPATIBLE
        matches("soundcloud.com") -> StableSitePreset.SOUNDCLOUD_MP3
        else -> null
    }
}

private fun hostOf(url: String): String {
    val withoutScheme = url.trim().substringAfter("://", url.trim())
    val authority = withoutScheme
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
    val hostAndPort = authority.substringAfterLast('@')
    return hostAndPort.substringBefore(':').trim().lowercase().trimEnd('.')
}

/**
 * Applies the stable preset for [url]'s site. Video sites get the
 * compatible preset (H.264 MP4 with AAC, falling back to the best
 * available format) merged to MP4; SoundCloud gets MP3 audio.
 * An explicit audio or subtitles choice is kept on video sites,
 * and a subtitles choice is kept everywhere.
 */
fun DownloadOptions.withStableSitePreset(url: String): DownloadOptions =
    when (stableSitePresetForUrl(url)) {
        null -> this
        StableSitePreset.YOUTUBE_COMPATIBLE_MP4,
        StableSitePreset.SOCIAL_BEST_COMPATIBLE,
        -> if (mode == DownloadMode.AUDIO || mode == DownloadMode.SUBTITLES) {
            copy(formatSelector = "", formatSort = "")
        } else {
            copy(
                mode = DownloadMode.VIDEO,
                preset = QualityPreset.COMPATIBILITY,
                formatSelector = "",
                formatSort = "",
                mergeOutputFormat = "mp4",
                remuxVideo = "",
                recodeVideo = "",
            )
        }
        StableSitePreset.SOUNDCLOUD_MP3 ->
            if (mode == DownloadMode.SUBTITLES) {
                copy(formatSelector = "", formatSort = "")
            } else {
                copy(
                    mode = DownloadMode.AUDIO,
                    formatSelector = "",
                    formatSort = "",
                    audioFormat = "mp3",
                    audioQuality = "0",
                )
            }
    }

/**
 * Whether a stored payload from [payloadVersion] should be preserved
 * before it is rewritten in [currentVersion] form. A snapshot is
 * taken once per source version: an existing snapshot from the same
 * or a newer source version is kept, so the first pre-migration
 * original is never replaced by a later rewrite.
 */
fun shouldSnapshotBeforeMigration(
    payloadVersion: Int,
    existingSnapshotVersion: Int?,
    currentVersion: Int,
): Boolean = payloadVersion in 1 until currentVersion &&
    (existingSnapshotVersion == null || existingSnapshotVersion < payloadVersion)

/**
 * The SQLite `user_version` from a database file header (big-endian
 * integer at byte offset 60), or null when [header] is not a SQLite
 * database header. Reading the header avoids opening the database,
 * which would itself start the migration being guarded.
 */
fun sqliteUserVersion(header: ByteArray): Int? {
    val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    if (header.size < 64) return null
    if (!header.copyOfRange(0, magic.size).contentEquals(magic)) return null
    return (header[60].toInt() and 0xFF shl 24) or
        (header[61].toInt() and 0xFF shl 16) or
        (header[62].toInt() and 0xFF shl 8) or
        (header[63].toInt() and 0xFF)
}

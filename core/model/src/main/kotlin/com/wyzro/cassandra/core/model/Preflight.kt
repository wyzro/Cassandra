package com.wyzro.cassandra.core.model

import java.net.URI

/** Why a new download was refused before it entered the queue. */
enum class PreflightRejection {
    INVALID_URL,
    DESTINATION_UNAVAILABLE,
    INSUFFICIENT_STORAGE,
}

/**
 * A preflight refusal with a stable [reason] the UI localizes. The
 * message stays a plain English fallback for callers that only show
 * exception text.
 */
class PreflightException(
    val reason: PreflightRejection,
) : IllegalArgumentException(
    when (reason) {
        PreflightRejection.INVALID_URL ->
            "This link cannot be downloaded. Check the address and try again."
        PreflightRejection.DESTINATION_UNAVAILABLE ->
            "The download folder is unavailable. Choose it again in Settings."
        PreflightRejection.INSUFFICIENT_STORAGE ->
            "Not enough free storage for this download."
    },
)

/**
 * Device conditions that can defer a download start. A null battery
 * level means the platform did not report one; unknown conditions
 * never block work. [thermalStatus] mirrors the platform thermal
 * scale: 0 none, 1 light, 2 moderate, 3 severe, 4 critical,
 * 5 emergency, 6 shutdown.
 */
data class DeviceState(
    val batteryPercent: Int? = null,
    val charging: Boolean = false,
    val thermalStatus: Int = 0,
)

/**
 * Pure preflight and start-guard rules shared by enqueue admission
 * and the queue owner, so a download is judged by the same limits
 * when it is added and when it is about to run.
 */
object DownloadGuard {
    /** At or below this level an unplugged device defers new starts. */
    const val LOW_BATTERY_PERCENT = 15

    /** Severe thermal status or worse defers every new start. */
    const val THERMAL_DEFER_STATUS = 3

    /**
     * Free space that must remain after a download lands, so a large
     * file cannot fill the device to the point where the system and
     * other apps stop working.
     */
    const val STORAGE_RESERVE_BYTES: Long = 256L * 1024 * 1024

    const val MAX_URL_LENGTH = 8_192

    /**
     * Why a start must wait under [state], or null when it may run.
     * Severe heat defers even a download the user explicitly resumed;
     * low battery only defers automatic starts, so a manual resume
     * ([urgent]) is honored while unplugged.
     */
    fun deviceBlock(state: DeviceState, urgent: Boolean = false): QueueBlockReason? =
        when {
            state.thermalStatus >= THERMAL_DEFER_STATUS -> QueueBlockReason.THERMAL
            !urgent && !state.charging &&
                state.batteryPercent != null &&
                state.batteryPercent <= LOW_BATTERY_PERCENT ->
                QueueBlockReason.LOW_BATTERY
            else -> null
        }

    /**
     * A link the engine can be handed as one argument: http or https
     * with a host, no whitespace or control characters, and bounded
     * length. Signed addresses with credentials in the authority are
     * accepted; they still reach the engine as a single token.
     */
    fun isDownloadableUrl(url: String): Boolean {
        if (url.isBlank() || url.length > MAX_URL_LENGTH) return false
        if (url.any { it.isWhitespace() || it.isISOControl() }) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        if (!uri.scheme.equals("http", ignoreCase = true) &&
            !uri.scheme.equals("https", ignoreCase = true)
        ) {
            return false
        }
        if (uri.port != -1 && uri.port !in 1..65_535) return false
        if (!uri.host.isNullOrBlank()) return true
        // URI.host is null for hosts yt-dlp accepts: underscores in
        // a label and internationalized (non-ASCII) names. Judge the
        // authority directly instead of refusing those links.
        return hasUsableAuthorityHost(uri.rawAuthority)
    }

    private fun hasUsableAuthorityHost(rawAuthority: String?): Boolean {
        if (rawAuthority.isNullOrBlank()) return false
        val hostPort = rawAuthority.substringAfterLast('@')
        val host: String
        val portText: String?
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            if (close <= 1) return false
            host = hostPort.substring(1, close)
            val rest = hostPort.substring(close + 1)
            portText = when {
                rest.isEmpty() -> null
                rest.startsWith(":") -> rest.substring(1)
                else -> return false
            }
            // Bracketed form is an IP literal; hex, colons, dots.
            if (!host.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' ||
                    it == ':' || it == '.' }) {
                return false
            }
        } else {
            host = hostPort.substringBefore(':')
            portText = hostPort.substringAfter(':', "").ifEmpty { null }
            if (hostPort.count { it == ':' } > 1) return false
            if (host.isBlank() || host.startsWith(".") || host.endsWith(".")) {
                // A trailing root dot is legal; a leading dot is not.
                if (!host.endsWith(".") || host.length < 2 ||
                    host.startsWith(".")
                ) {
                    return false
                }
            }
            val labels = host.trimEnd('.').split('.')
            if (labels.any { label ->
                    label.isEmpty() || label.length > 63 ||
                        label.startsWith("-") || label.endsWith("-") ||
                        !label.all { it.isLetterOrDigit() || it == '-' ||
                            it == '_' }
                }
            ) {
                return false
            }
            // Internationalized labels must encode to a valid
            // punycode label; underscore labels skip IDN (already
            // character-checked above).
            val ascii = runCatching {
                java.net.IDN.toASCII(host.trimEnd('.').replace('_', '-'))
            }.getOrNull() ?: return false
            if (ascii.isBlank() || ascii.length > 253) return false
        }
        return portText == null ||
            portText.toIntOrNull()?.let { it in 1..65_535 } == true
    }

    /** Free bytes a download needs: its remaining estimate plus reserve. */
    fun requiredFreeBytes(estimatedBytes: Long, downloadedBytes: Long = 0): Long {
        val remaining = (estimatedBytes - downloadedBytes.coerceAtLeast(0))
            .coerceAtLeast(0)
        return saturatingAdd(remaining, STORAGE_RESERVE_BYTES)
    }

    /**
     * Whether [availableBytes] leaves the reserve intact. Unknown
     * free space (null) never blocks; only a measured shortage does.
     */
    fun hasStorageReserve(
        availableBytes: Long?,
        estimatedBytes: Long,
        downloadedBytes: Long = 0,
    ): Boolean = availableBytes == null ||
        availableBytes >= requiredFreeBytes(estimatedBytes, downloadedBytes)

    /**
     * The first reason a batch must be refused at enqueue, or null to
     * admit it. [destinationWritable] is null when the folder could
     * not be probed; an unprobed folder is admitted and rechecked
     * before the download starts.
     */
    fun enqueueRejection(
        urls: List<String>,
        totalEstimatedBytes: Long,
        destinationWritable: Boolean?,
        availableBytes: Long?,
    ): PreflightRejection? = when {
        urls.any { !isDownloadableUrl(it) } -> PreflightRejection.INVALID_URL
        destinationWritable == false -> PreflightRejection.DESTINATION_UNAVAILABLE
        !hasStorageReserve(availableBytes, totalEstimatedBytes) ->
            PreflightRejection.INSUFFICIENT_STORAGE
        else -> null
    }

    /** Saturating sum for batch size estimates. */
    fun totalEstimatedBytes(estimates: List<Long>): Long =
        estimates.fold(0L) { total, estimate ->
            saturatingAdd(total, estimate.coerceAtLeast(0))
        }

    private fun saturatingAdd(left: Long, right: Long): Long =
        if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right
}

/**
 * The same options with every numeric field clamped to the range the
 * form accepts. Applied when a stored download runs, so a task saved
 * by an older build with out-of-range values still downloads with
 * bounded settings instead of failing; new form input is rejected
 * outright instead of being silently rewritten.
 */
fun DownloadOptions.withNumericRangesClamped(): DownloadOptions {
    val sleepInterval = network.sleepIntervalSeconds.coerceIn(0, 3_600)
    val minViews = playlist.minViews.coerceIn(0, 1_000_000_000)
    return copy(
        file = file.copy(
            trimFilenames = file.trimFilenames.coerceIn(0, 255),
        ),
        auth = auth.copy(
            ageLimit = auth.ageLimit.coerceIn(0, 99),
        ),
        network = network.copy(
            aria2cConnections = network.aria2cConnections.coerceIn(1, 16),
            concurrentFragments = network.concurrentFragments.coerceIn(1, 16),
            socketTimeoutSeconds = network.socketTimeoutSeconds.coerceIn(1, 600),
            sleepRequestsSeconds = network.sleepRequestsSeconds.coerceIn(0, 3_600),
            sleepIntervalSeconds = sleepInterval,
            maxSleepIntervalSeconds = when {
                network.maxSleepIntervalSeconds <= 0 -> 0
                network.maxSleepIntervalSeconds < sleepInterval -> sleepInterval
                else -> network.maxSleepIntervalSeconds.coerceAtMost(3_600)
            },
        ),
        playlist = playlist.copy(
            waitForVideoSeconds = playlist.waitForVideoSeconds.coerceIn(0, 86_400),
            maxDownloads = playlist.maxDownloads.coerceIn(0, 10_000),
            minViews = minViews,
            maxViews = when {
                playlist.maxViews <= 0 -> 0
                playlist.maxViews < minViews -> minViews
                else -> playlist.maxViews.coerceAtMost(1_000_000_000)
            },
            skipPlaylistAfterErrors =
                playlist.skipPlaylistAfterErrors.coerceIn(0, 1_000),
        ),
        retry = retry.copy(
            retries = retry.retries.coerceIn(0, 100),
            fragmentRetries = retry.fragmentRetries.coerceIn(0, 100),
            extractorRetries = retry.extractorRetries.coerceIn(0, 100),
            fileAccessRetries = retry.fileAccessRetries.coerceIn(0, 100),
        ),
    )
}

/** Whether every numeric option is already inside its accepted range. */
fun DownloadOptions.numericRangesValid(): Boolean =
    withNumericRangesClamped() == this

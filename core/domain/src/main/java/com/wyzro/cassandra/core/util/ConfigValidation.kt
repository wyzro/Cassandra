package com.wyzro.cassandra.core.util

import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.settings.AppSettings
import java.net.URI

/**
 * Settings values the app can safely run with. Ranges match the
 * bounds backup import already enforces, so a restored backup and a
 * form edit are judged by the same limits.
 */
private data class ConfigField(
    val value: (AppSettings) -> Any?,
    val error: (AppSettings) -> String?,
)

private fun rangeField(
    label: String,
    min: Long,
    max: Long,
    unit: String,
    value: (AppSettings) -> Long,
): ConfigField = ConfigField(value) { settings ->
    val current = value(settings)
    if (current in min..max) {
        null
    } else {
        "$label must be from $min to $max $unit."
    }
}

private fun destinationField(
    label: String,
    value: (AppSettings) -> String,
): ConfigField = ConfigField(value) { settings ->
    val uri = value(settings)
    if (uri.isEmpty() || isTreeUri(uri)) {
        null
    } else {
        "$label folder is not a valid destination."
    }
}

private fun isTreeUri(uri: String): Boolean {
    if (uri.length > 2_048 || uri.any { it.isWhitespace() || it.isISOControl() }) {
        return false
    }
    val parsed = runCatching { URI(uri) }.getOrNull() ?: return false
    // A destination must be a Storage Access Framework tree URI
    // (content://<provider>/tree/<document>), not any content URI:
    // a document or settings URI cannot be listed or written as a
    // folder and would fail every download at publish time.
    val path = parsed.rawPath.orEmpty()
    return parsed.scheme.equals("content", ignoreCase = true) &&
        !parsed.authority.isNullOrBlank() &&
        (path.startsWith("/tree/") || "/tree/" in path) &&
        path.substringAfter("/tree/").isNotBlank()
}

/**
 * A PO token provider address the engine may contact: http only for
 * loopback, https otherwise, and never credentials, a query, or a
 * fragment (the value is embedded in extractor arguments).
 */
private fun potProviderUrlError(settings: AppSettings): String? {
    val value = settings.potProviderBaseUrl.trim()
    if (value.isEmpty()) {
        return if (settings.potProviderEnabled) {
            "PO token provider needs a server address."
        } else {
            null
        }
    }
    if (value.length > 2_048 ||
        value.any { it.isWhitespace() || it.isISOControl() || it in ",;=\\" }
    ) {
        return "PO token provider address is not valid."
    }
    val parsed = runCatching { URI(value) }.getOrNull()
        ?: return "PO token provider address is not valid."
    val scheme = parsed.scheme?.lowercase()
    val host = parsed.host?.lowercase()?.trimEnd('.')
    val loopback = host == "localhost" || host?.endsWith(".localhost") == true ||
        host == "::1" || host?.startsWith("127.") == true
    return when {
        scheme != "http" && scheme != "https" ->
            "PO token provider address is not valid."
        host.isNullOrBlank() -> "PO token provider address is not valid."
        parsed.userInfo != null || parsed.rawQuery != null ||
            parsed.rawFragment != null ->
            "PO token provider address is not valid."
        parsed.port != -1 && parsed.port !in 1..65_535 ->
            "PO token provider address is not valid."
        scheme == "http" && !loopback ->
            "PO token provider must use HTTPS unless it runs on this device."
        else -> null
    }
}

private fun automationError(settings: AppSettings): String? {
    val token = settings.automationToken
    if (token.isNotEmpty() &&
        (token.length > 256 ||
            token.any { it.isWhitespace() || it.isISOControl() })
    ) {
        return "Automation token is not valid."
    }
    // The automation surface rejects tokens shorter than 32
    // characters, so enabling it with one would silently never work.
    if (settings.automationEnabled && token.length < 32) {
        return "Automation needs a token of at least 32 characters."
    }
    return null
}

private val CONFIG_FIELDS: List<ConfigField> = listOf(
    rangeField("Concurrent downloads", 1, 5, "downloads") {
        it.maxConcurrentDownloads.toLong()
    },
    rangeField("Automatic retries", 0, 10, "retries") {
        it.maxAutoRetries.toLong()
    },
    rangeField("Heavy download threshold", 1, 1_000_000, "MB") {
        it.heavyThresholdMb.toLong()
    },
    rangeField("History limit", 0, LoadCaps.MAX_HISTORY_LIMIT.toLong(), "items") {
        it.historyLimit.toLong()
    },
    rangeField(
        "Log retention",
        0,
        LoadCaps.MAX_LOG_RETENTION_DAYS.toLong(),
        "days",
    ) {
        it.logRetentionDays.toLong()
    },
    rangeField("Storage budget", 0, 100_000, "GB") {
        it.storageBudgetGb.toLong()
    },
    rangeField("Retention", 0, 3_650, "days") {
        it.retentionDays.toLong()
    },
    rangeField("Engine check time", 0, Long.MAX_VALUE, "milliseconds") {
        it.engineLastCheckedMillis
    },
    rangeField("Engine update time", 0, Long.MAX_VALUE, "milliseconds") {
        it.engineLastUpdatedMillis
    },
    destinationField("Download") { it.destinationUri },
    destinationField("Video download") { it.videoDestinationUri },
    destinationField("Audio download") { it.audioDestinationUri },
    ConfigField({ it.searchHistory }) { settings ->
        // Entries are persisted encoded as SOURCE<TAB>query, so the
        // separator tab and the source prefix are part of the stored
        // form, not query text: validate the decoded query against
        // the query cap and require a known source prefix.
        fun entryInvalid(entry: String): Boolean {
            val separator = entry.indexOf('\t')
            if (separator <= 0) return true
            val source = entry.substring(0, separator)
            val query = entry.substring(separator + 1)
            return SearchSource.entries.none { it.name == source } ||
                query.isBlank() ||
                query.length > LoadCaps.MAX_SEARCH_QUERY_CHARS ||
                query.any { char -> char.isISOControl() }
        }
        when {
            settings.searchHistory.size > LoadCaps.MAX_SEARCH_HISTORY_ENTRIES ->
                "Search history holds too many entries."
            settings.searchHistory.any(::entryInvalid) ->
                "A search history entry is not valid."
            else -> null
        }
    },
    ConfigField(
        { it.potProviderEnabled to it.potProviderBaseUrl },
    ) { settings -> potProviderUrlError(settings) },
    ConfigField(
        { it.automationEnabled to it.automationToken },
    ) { settings -> automationError(settings) },
    ConfigField({ it.defaultOptions }) { settings ->
        Arguments.validateFormOptions(settings.defaultOptions)
    },
)

/** The first configuration problem in these settings, or null when valid. */
fun AppSettings.configError(): String? =
    CONFIG_FIELDS.firstNotNullOfOrNull { it.error(this) }

/**
 * The settings to store for an update from [current] to [proposed].
 *
 * A value that was already stored out of range may be carried over
 * unchanged, so an unrelated edit never traps the user or rewrites
 * their stored configuration behind their back. Introducing a new
 * out-of-range or unsafe value, or changing one invalid value to
 * another, is rejected with a clear message.
 */
fun guardedSettingsUpdate(
    current: AppSettings,
    proposed: AppSettings,
): AppSettings {
    for (field in CONFIG_FIELDS) {
        val proposedError = field.error(proposed) ?: continue
        val carriedOver = field.error(current) != null &&
            field.value(current) == field.value(proposed)
        if (!carriedOver) throw IllegalArgumentException(proposedError)
    }
    return proposed
}


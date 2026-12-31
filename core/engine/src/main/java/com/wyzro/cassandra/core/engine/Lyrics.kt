package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.util.BoundedHttp
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Lyrics found for one track; either form may be missing. */
data class LyricsResult(
    val plain: String = "",
    val synced: String = "",
    val provider: String = "",
    /** Provider record duration, used only to rank search matches. */
    val recordDurationSeconds: Long = 0,
) {
    val isEmpty: Boolean get() = plain.isBlank() && synced.isBlank()

    /** Text for the embedded lyrics tag: plain when available. */
    val embedText: String
        get() = plain.ifBlank { stripSyncedLyrics(synced) }

    /** Text for the .lrc sidecar: synced when available. */
    val sidecarText: String
        get() = synced.ifBlank { plain }
}

data class LyricsQuery(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationSeconds: Long = 0,
) {
    val isUsable: Boolean get() = title.isNotBlank()

    companion object {
        /**
         * Lookup hints come from the edited music fields first and the
         * probed specification second. The specification itself is never
         * rewritten, so the original title and uploader stay on record.
         */
        fun fromSpec(spec: DownloadSpec): LyricsQuery {
            val options = spec.options
            var title = cleanTrackTitle(
                options.metadataTitle.ifBlank { spec.title },
            )
            var artist = cleanArtistName(
                options.metadataArtist.ifBlank { spec.uploader },
            )
            if (artist.isBlank() && " - " in title) {
                val parts = title.split(" - ", limit = 2)
                artist = cleanArtistName(parts[0])
                title = cleanTrackTitle(parts[1])
            }
            return LyricsQuery(
                title = title,
                artist = artist,
                album = options.metadataAlbum.trim(),
                durationSeconds = spec.durationSeconds,
            )
        }
    }
}

/** One keyless lyrics source. Implementations return null on any miss. */
fun interface LyricsProvider {
    fun fetch(query: LyricsQuery): LyricsResult?
}

/**
 * Tries each provider in order and returns the first usable result.
 * A provider failure is a miss, never a download failure.
 */
class LyricsFetcher(
    private val providers: List<LyricsProvider> = listOf(
        LrclibLyricsProvider(),
        LyricsOvhProvider(),
    ),
) {
    fun fetch(query: LyricsQuery): LyricsResult? {
        if (!query.isUsable) return null
        for (provider in providers) {
            val result = runCatching { provider.fetch(query) }.getOrNull()
            if (result != null && !result.isEmpty) return result
        }
        return null
    }
}

private const val LYRICS_USER_AGENT =
    "Cassandra/1.0.0 (https://github.com/wyzro/Cassandra)"
private const val MAX_LYRICS_RESPONSE_BYTES = 512 * 1024
private const val LYRICS_REQUEST_DEADLINE_MILLIS = 15_000L
internal const val MAX_LYRICS_CHARS = 30_000

/** Blocking HTTPS GET with a bounded body; null on any failure. */
internal fun httpGetText(url: String): String? {
    val deadlineNanos = System.nanoTime() +
        LYRICS_REQUEST_DEADLINE_MILLIS * 1_000_000L
    var connection: HttpURLConnection? = null
    return try {
        connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", LYRICS_USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
        val bytes = connection.inputStream.use { input ->
            // Remaining request deadline, not just the per-read
            // socket timeout, so a trickling host cannot hold
            // preparation indefinitely.
            val remainingMillis =
                (deadlineNanos - System.nanoTime()) / 1_000_000L
            if (remainingMillis <= 0) {
                null
            } else {
                BoundedHttp.readBounded(
                    input,
                    MAX_LYRICS_RESPONSE_BYTES.toLong(),
                    maxMillis = remainingMillis,
                )
            }
        } ?: return null
        bytes.toString(Charsets.UTF_8)
    } catch (error: Exception) {
        null
    } finally {
        connection?.disconnect()
    }
}

private fun encode(value: String): String =
    URLEncoder.encode(value, Charsets.UTF_8.name())

/**
 * LRCLIB (lrclib.net) is the primary source: its public API needs no key
 * and returns both plain and time-synced lyrics. The exact-signature
 * endpoint needs album and duration, so search is the fallback inside
 * this provider when either is unknown or the exact lookup misses.
 */
class LrclibLyricsProvider(
    private val get: (String) -> String? = ::httpGetText,
) : LyricsProvider {
    override fun fetch(query: LyricsQuery): LyricsResult? {
        if (query.artist.isNotBlank() && query.album.isNotBlank() &&
            query.durationSeconds > 0
        ) {
            val url = "https://lrclib.net/api/get" +
                "?track_name=${encode(query.title)}" +
                "&artist_name=${encode(query.artist)}" +
                "&album_name=${encode(query.album)}" +
                "&duration=${query.durationSeconds}"
            get(url)?.let { body ->
                parseLrclib(body, query.durationSeconds)?.let { return it }
            }
        }
        val searchUrl = buildString {
            append("https://lrclib.net/api/search?track_name=")
            append(encode(query.title))
            if (query.artist.isNotBlank()) {
                append("&artist_name=")
                append(encode(query.artist))
            }
        }
        return get(searchUrl)?.let { parseLrclib(it, query.durationSeconds) }
    }
}

/**
 * lyrics.ovh is the plain-text fallback: GET /v1/{artist}/{title} with
 * no key. It needs both names, so an unknown artist is a miss.
 */
class LyricsOvhProvider(
    private val get: (String) -> String? = ::httpGetText,
) : LyricsProvider {
    override fun fetch(query: LyricsQuery): LyricsResult? {
        if (query.artist.isBlank()) return null
        val url = "https://api.lyrics.ovh/v1/" +
            "${encodePathSegment(query.artist)}/${encodePathSegment(query.title)}"
        return get(url)?.let { parseLyricsOvh(it) }
    }

    private fun encodePathSegment(value: String): String =
        encode(value).replace("+", "%20")
}

private val lyricsJson = Json { ignoreUnknownKeys = true }

/** Parses one LRCLIB record or a search array of records. */
fun parseLrclib(body: String, durationSeconds: Long = 0): LyricsResult? {
    val root = runCatching { lyricsJson.parseToJsonElement(body) }.getOrNull()
        ?: return null
    val records: List<JsonObject> = when (root) {
        is JsonObject -> listOf(root)
        is JsonArray -> root.mapNotNull { it as? JsonObject }
        else -> return null
    }
    return records
        .mapNotNull { record -> lrclibRecord(record) }
        .maxWithOrNull(
            compareBy<LyricsResult> { it.synced.isNotBlank() }
                .thenBy { durationScore(it, durationSeconds) },
        )
        ?.takeIf { !it.isEmpty }
}

private fun durationScore(result: LyricsResult, durationSeconds: Long): Int {
    val recordDuration = result.recordDurationSeconds
    if (durationSeconds <= 0 || recordDuration <= 0) return 0
    val difference = kotlin.math.abs(recordDuration - durationSeconds)
    return when {
        difference <= 2 -> 3
        difference <= 10 -> 2
        difference <= 30 -> 1
        else -> 0
    }
}

private fun lrclibRecord(record: JsonObject): LyricsResult? {
    val instrumental = record["instrumental"]?.jsonPrimitive
        ?.contentOrNull?.toBooleanStrictOrNull() == true
    if (instrumental) return null
    val plain = normalizeLyrics(
        record["plainLyrics"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    )
    val synced = normalizeLyrics(
        record["syncedLyrics"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    )
    if (plain.isBlank() && synced.isBlank()) return null
    val duration = record["duration"]?.jsonPrimitive?.longOrNull
        ?: record["duration"]?.jsonPrimitive?.contentOrNull
            ?.toDoubleOrNull()?.toLong()
        ?: 0
    return LyricsResult(
        plain = plain,
        synced = synced,
        provider = "lrclib",
        recordDurationSeconds = duration,
    )
}

/** Parses a lyrics.ovh response body. */
fun parseLyricsOvh(body: String): LyricsResult? {
    val root = runCatching { lyricsJson.parseToJsonElement(body) }.getOrNull()
        as? JsonObject ?: return null
    val plain = normalizeLyrics(
        root["lyrics"]?.jsonPrimitive?.contentOrNull.orEmpty(),
    )
    if (plain.isBlank()) return null
    return LyricsResult(plain = plain, provider = "lyrics.ovh")
}

internal fun normalizeLyrics(value: String): String {
    val lines = value
        .replace("\r\n", "\n")
        .replace('\r', '\n')
        .lines()
        .map { it.trimEnd() }
    val collapsed = mutableListOf<String>()
    for (line in lines) {
        if (line.isBlank() && collapsed.lastOrNull()?.isBlank() == true) continue
        collapsed += line
    }
    return collapsed.joinToString("\n").trim().take(MAX_LYRICS_CHARS).trim()
}

private val syncedLinePrefix =
    Regex("""^(\[\d{1,3}:\d{2}(?:[.:]\d{1,3})?\])+\s?""")
private val lrcMetadataLine =
    Regex("""^\[(ti|ar|al|by|offset|length|re|ve):.*\]$""", RegexOption.IGNORE_CASE)

fun isSyncedLyrics(value: String): Boolean =
    value.lineSequence().any { syncedLinePrefix.containsMatchIn(it.trim()) }

/** Plain text from synced LRC: timestamps and header tags removed. */
fun stripSyncedLyrics(value: String): String {
    if (value.isBlank()) return ""
    val lines = value.lines().mapNotNull { raw ->
        val line = raw.trim()
        when {
            line.isBlank() -> ""
            lrcMetadataLine.matches(line) -> null
            else -> syncedLinePrefix.replace(line, "").trim()
        }
    }
    return normalizeLyrics(lines.joinToString("\n"))
}

private val bracketNoise = Regex(
    """[\[(][^\])]*\b(official|video|audio|lyrics?|visualizer|remaster(?:ed)?|hd|4k|mv|m/v)\b[^\])]*[\])]""",
    RegexOption.IGNORE_CASE,
)
private val featuringSuffix = Regex(
    """\s*[\[(]?\b(?:feat\.?|ft\.?|featuring)\b.*$""",
    RegexOption.IGNORE_CASE,
)

/** Title without release packaging that defeats lyrics lookup. */
fun cleanTrackTitle(value: String): String = value
    .replace(bracketNoise, " ")
    .replace(featuringSuffix, "")
    .replace(Regex("""\s+"""), " ")
    .trim(' ', '-', '–', '—', '|')

/** Artist without channel suffixes and featured-artist tails. */
fun cleanArtistName(value: String): String = value
    .trim()
    .removeSuffix(" - Topic")
    .removeSuffix("VEVO")
    .replace(featuringSuffix, "")
    .split(Regex("""\s*(?:,|&|\band\b)\s*""", RegexOption.IGNORE_CASE))
    .firstOrNull()
    .orEmpty()
    .replace(Regex("""\s+"""), " ")
    .trim(' ', '-', '–', '—', '|')

package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.Chapter
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.SubtitleTrack
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

private const val MAX_SINGLE_OUTPUT_CHARS = 16 * 1024 * 1024
private const val MAX_FLAT_OUTPUT_CHARS = 64 * 1024 * 1024
private const val MAX_ENTRIES = 50_000
private const val MAX_FORMATS = 2_000
private const val MAX_CHAPTERS = 10_000
private const val MAX_SUBTITLE_LANGUAGES = 1_000
private const val MAX_SUBTITLE_VARIANTS = 100
private const val MAX_THUMBNAILS = 100
private const val MAX_DESCRIPTION_CHARS = 100_000

class ProbeParser(private val json: Json) {
    fun parse(output: String, flatPlaylist: Boolean = false): MediaMetadata {
        val maxChars = if (flatPlaylist) {
            MAX_FLAT_OUTPUT_CHARS
        } else {
            MAX_SINGLE_OUTPUT_CHARS
        }
        if (output.length > maxChars) {
            throw IllegalArgumentException("The download engine returned too much metadata.")
        }
        val jsonText = extractJsonObject(output)
            ?: throw IllegalArgumentException("The download engine did not return media metadata.")
        val root = json.parseToJsonElement(jsonText) as? JsonObject
            ?: throw IllegalArgumentException("The download engine returned invalid metadata.")
        val rawEntries = root.array("entries")
        require(rawEntries.size <= MAX_ENTRIES) {
            "This playlist is too large to analyze (${rawEntries.size} items)."
        }
        val entries = rawEntries
            .mapIndexedNotNull { index, element ->
                val entry = element as? JsonObject ?: return@mapIndexedNotNull null
                val url = entry.string("webpage_url")
                    .ifBlank { entry.string("url") }
                    .ifBlank { entry.string("original_url") }
                val id = entry.string("id")
                if (url.isBlank() && id.isBlank()) return@mapIndexedNotNull null
                PlaylistEntry(
                    id = id,
                    url = url,
                    title = entry.string("title")
                        .ifBlank { entry.string("fulltitle") }
                        .ifBlank { entry.descriptionTitle() }
                        .ifBlank { "Untitled" },
                    thumbnailUrl = entry.thumbnailUrl().ifBlank {
                        youtubeThumbnailUrl(id, url)
                    },
                    durationSeconds = entry.long("duration"),
                    uploader = entry.string("uploader")
                        .ifBlank { entry.string("channel") }
                        .ifBlank { entry.string("artist") }
                        .ifBlank { entry.string("creator") },
                    index = entry.long("playlist_index").toInt().takeIf { it > 0 } ?: index + 1,
                )
            }
        return MediaMetadata(
            id = root.string("id"),
            title = root.string("title")
                .ifBlank { root.string("fulltitle") }
                .ifBlank { root.string("playlist_title") }
                .ifBlank { root.descriptionTitle() }
                .ifBlank { "Untitled" },
            description = root.string("description").take(MAX_DESCRIPTION_CHARS),
            thumbnailUrl = root.thumbnailUrl().ifBlank {
                youtubeThumbnailUrl(root.string("id"), root.string("webpage_url"))
            },
            uploader = root.string("uploader")
                .ifBlank { root.string("artist") }
                .ifBlank { root.string("creator") },
            channel = root.string("channel"),
            extractor = root.string("extractor"),
            extractorKey = root.string("extractor_key"),
            webpageUrl = root.string("webpage_url").ifBlank { root.string("original_url") },
            durationSeconds = root.long("duration"),
            uploadDate = root.string("upload_date"),
            viewCount = root.long("view_count"),
            likeCount = root.long("like_count"),
            isLive = root.boolean("is_live"),
            wasLive = root.boolean("was_live"),
            availability = root.string("availability"),
            formats = root.array("formats").take(MAX_FORMATS).mapNotNull { parseFormat(it) },
            subtitles = parseSubtitles(root),
            chapters = root.array("chapters").take(MAX_CHAPTERS).mapNotNull { element ->
                val chapter = element as? JsonObject ?: return@mapNotNull null
                Chapter(
                    title = chapter.string("title").ifBlank { "Chapter" },
                    startSeconds = chapter.double("start_time"),
                    endSeconds = chapter.double("end_time"),
                )
            },
            playlistTitle = root.string("playlist_title").ifBlank {
                if (entries.isNotEmpty()) root.string("title") else ""
            },
            playlistId = root.string("playlist_id").ifBlank {
                if (entries.isNotEmpty()) root.string("id") else ""
            },
            playlistEntries = entries,
            fetchedAtMillis = System.currentTimeMillis(),
        )
    }

    private fun parseFormat(element: JsonElement): MediaFormat? {
        val format = element as? JsonObject ?: return null
        val formatId = format.string("format_id")
        if (formatId.isBlank()) return null
        return MediaFormat(
            formatId = formatId,
            extension = format.string("ext"),
            width = format.long("width").toInt(),
            height = format.long("height").toInt(),
            fps = format.double("fps"),
            videoCodec = format.string("vcodec"),
            audioCodec = format.string("acodec"),
            videoBitrateKbps = format.double("vbr"),
            audioBitrateKbps = format.double("abr"),
            totalBitrateKbps = format.double("tbr"),
            fileSizeBytes = format.long("filesize"),
            approximateFileSizeBytes = format.long("filesize_approx"),
            language = format.string("language"),
            formatNote = format.string("format_note"),
            protocol = format.string("protocol"),
            dynamicRange = format.string("dynamic_range"),
            audioChannels = format.long("audio_channels").toInt(),
            sampleRate = format.long("asr").toInt(),
        )
    }

    private fun parseSubtitles(root: JsonObject): List<SubtitleTrack> {
        fun tracks(key: String, automatic: Boolean): List<SubtitleTrack> {
            val container = root[key] as? JsonObject ?: return emptyList()
            return container.entries.take(MAX_SUBTITLE_LANGUAGES).map { (language, element) ->
                val variants = (element as? JsonArray).orEmpty().take(MAX_SUBTITLE_VARIANTS)
                    .mapNotNull { it as? JsonObject }
                SubtitleTrack(
                    language = language,
                    name = variants.firstOrNull()?.string("name").orEmpty(),
                    formats = variants.map { it.string("ext") }.filter { it.isNotBlank() }.distinct(),
                    automatic = automatic,
                )
            }
        }
        return (tracks("subtitles", false) + tracks("automatic_captions", true))
            .sortedWith(compareBy<SubtitleTrack> { it.automatic }.thenBy { it.language })
    }

    private fun extractJsonObject(output: String): String? {
        val trimmed = output.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return trimmed.substring(start, end + 1)
    }
}

private fun JsonObject.string(key: String): String {
    val primitive = this[key] as? JsonPrimitive ?: return ""
    return primitive.contentOrNull.orEmpty()
}

private fun JsonObject.long(key: String): Long {
    val primitive = this[key] as? JsonPrimitive ?: return 0
    return primitive.longOrNull ?: primitive.doubleOrNull?.toLong() ?: primitive.contentOrNull?.toLongOrNull() ?: 0
}

private fun JsonObject.double(key: String): Double {
    val primitive = this[key] as? JsonPrimitive ?: return 0.0
    return primitive.doubleOrNull ?: primitive.contentOrNull?.toDoubleOrNull() ?: 0.0
}

private fun JsonObject.boolean(key: String): Boolean {
    val primitive = this[key] as? JsonPrimitive ?: return false
    return primitive.contentOrNull.equals("true", ignoreCase = true)
}

private fun JsonObject.array(key: String): JsonArray = this[key] as? JsonArray ?: JsonArray(emptyList())

private fun JsonObject.thumbnailUrl(): String {
    val direct = string("thumbnail")
    if (direct.isNotBlank()) return direct
    return array("thumbnails").take(MAX_THUMBNAILS)
        .mapNotNull { it as? JsonObject }
        .maxByOrNull { it.long("width") * it.long("height") }
        ?.string("url")
        .orEmpty()
}

/**
 * Flat YouTube and YouTube Music entries carry only an id, a title, and
 * a watch URL. The standard thumbnail address is derived from the id
 * so results never render as placeholders.
 */
internal fun youtubeThumbnailUrl(id: String, url: String): String {
    val videoId = when {
        id.matches(Regex("[A-Za-z0-9_-]{11}")) -> id
        else -> Regex("[?&]v=([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1)
            ?: Regex("youtu\\.be/([A-Za-z0-9_-]{11})").find(url)?.groupValues?.get(1)
            ?: return ""
    }
    if (!url.contains("youtube") && !url.contains("youtu.be")) return ""
    return "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
}

private fun JsonObject.descriptionTitle(): String =
    string("description")
        .lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotBlank() }
        ?.take(120)
        .orEmpty()

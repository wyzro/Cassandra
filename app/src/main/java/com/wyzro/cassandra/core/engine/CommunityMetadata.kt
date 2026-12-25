package com.wyzro.cassandra.core.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLEncoder

/** One SponsorBlock segment, in seconds from the start of the video. */
data class SponsorSegment(
    val startSeconds: Double,
    val endSeconds: Double,
    val category: String,
    val actionType: String = "skip",
)

/** Community replacement title and thumbnail for a video, when trusted. */
data class DeArrowBranding(
    val title: String? = null,
    val thumbnailUrl: String? = null,
)

/**
 * Read-only SponsorBlock and DeArrow lookups for the media preview.
 *
 * Every call is fail-soft: offline, a non-YouTube video, an unknown
 * video, or a malformed response yields an empty result and the preview
 * keeps the original metadata. Only the video ID is sent, and only when
 * the matching option is enabled in the preview.
 */
object CommunityMetadata {
    const val DEFAULT_API_BASE = "https://sponsor.ajay.app"
    private const val THUMBNAIL_BASE = "https://dearrow-thumb.ajay.app"
    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
    private val CATEGORY = Regex("[a-z_]+")

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * The YouTube video ID for a preview, from the probed media ID when
     * the extractor is YouTube, otherwise from the URL. Null for other
     * sites, playlists, and unrecognized URLs.
     */
    fun youtubeVideoId(url: String, extractor: String, mediaId: String): String? {
        if (extractor.contains("youtube", ignoreCase = true) && VIDEO_ID.matches(mediaId)) {
            return mediaId
        }
        val patterns = listOf(
            Regex("""[?&]v=([A-Za-z0-9_-]{11})"""),
            Regex("""youtu\.be/([A-Za-z0-9_-]{11})"""),
            Regex("""youtube(?:-nocookie)?\.com/(?:shorts|live|embed|v)/([A-Za-z0-9_-]{11})"""),
        )
        for (pattern in patterns) {
            pattern.find(url)?.groupValues?.get(1)?.let { return it }
        }
        return null
    }

    fun fetchSegments(
        videoId: String,
        categories: String,
        apiBase: String = "",
    ): List<SponsorSegment> {
        if (!VIDEO_ID.matches(videoId)) return emptyList()
        val wanted = categories.split(',')
            .map { it.trim().lowercase() }
            .filter { CATEGORY.matches(it) }
            .ifEmpty { listOf("sponsor") }
        val encodedCategories = URLEncoder.encode(
            wanted.joinToString(",", prefix = "[", postfix = "]") { "\"$it\"" },
            "UTF-8",
        )
        val body = get(
            "${base(apiBase)}/api/skipSegments?videoID=$videoId" +
                "&categories=$encodedCategories",
        ) ?: return emptyList()
        return parseSegments(body)
    }

    fun fetchBranding(videoId: String, apiBase: String = ""): DeArrowBranding? {
        if (!VIDEO_ID.matches(videoId)) return null
        val body = get("${base(apiBase)}/api/branding?videoID=$videoId") ?: return null
        return parseBranding(body, videoId)
    }

    fun parseSegments(body: String): List<SponsorSegment> {
        if (body.length > MAX_BODY_CHARS) return emptyList()
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val array = root as? JsonArray ?: return emptyList()
        return array.take(MAX_SEGMENTS).mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val range = (item["segment"] as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.doubleOrNull }
                ?: return@mapNotNull null
            if (range.size < 2) return@mapNotNull null
            val category = item["category"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { CATEGORY.matches(it) } ?: return@mapNotNull null
            val start = range[0].coerceAtLeast(0.0)
            val end = range[1]
            if (end <= start) return@mapNotNull null
            SponsorSegment(
                startSeconds = start,
                endSeconds = end,
                category = category,
                actionType = item["actionType"]?.jsonPrimitive?.contentOrNull ?: "skip",
            )
        }.sortedBy { it.startSeconds }
    }

    /**
     * Picks the first trusted community title and thumbnail. The API
     * returns submissions in order; an entry is trusted when it is
     * locked or has non-negative votes. Original entries mean "keep the
     * original", so they never replace the preview metadata.
     */
    fun parseBranding(body: String, videoId: String): DeArrowBranding? {
        if (body.length > MAX_BODY_CHARS) return null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return null
        val title = (root["titles"] as? JsonArray)
            ?.take(MAX_BRANDING_ENTRIES)?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { it.isTrustedReplacement() }
            ?.get("title")?.jsonPrimitive?.contentOrNull
            ?.trim()?.takeIf { it.isNotEmpty() }
        val timestamp = (root["thumbnails"] as? JsonArray)
            ?.take(MAX_BRANDING_ENTRIES)?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { it.isTrustedReplacement() }
            ?.get("timestamp")?.jsonPrimitive?.doubleOrNull
            ?.takeIf { it >= 0 }
        if (title == null && timestamp == null) return null
        return DeArrowBranding(
            title = title,
            thumbnailUrl = timestamp?.let {
                "$THUMBNAIL_BASE/api/v1/getThumbnail?videoID=$videoId&time=$it"
            },
        )
    }

    private fun JsonObject.isTrustedReplacement(): Boolean {
        if (this["original"]?.jsonPrimitive?.booleanOrNull == true) return false
        val locked = this["locked"]?.jsonPrimitive?.booleanOrNull == true
        val votes = this["votes"]?.jsonPrimitive?.intOrNull ?: 0
        return locked || votes >= 0
    }

    private fun base(apiBase: String): String {
        val trimmed = apiBase.trim().trimEnd('/')
        val host = runCatching { URL(trimmed).host.lowercase() }.getOrNull()
            ?: return DEFAULT_API_BASE
        return when {
            trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("http://") && isLocalHost(host) -> trimmed
            else -> DEFAULT_API_BASE
        }
    }

    private fun isLocalHost(host: String): Boolean {
        if (host == "localhost" || host == "::1" || host.endsWith(".local")) {
            return true
        }
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        return parts[0] == 127 || parts[0] == 10 ||
            (parts[0] == 172 && parts[1] in 16..31) ||
            (parts[0] == 192 && parts[1] == 168)
    }

    private fun get(url: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 5_000
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            if (connection.contentLengthLong > MAX_BODY_BYTES) return null
            val bytes = connection.inputStream.use { input ->
                readBounded(input, MAX_BODY_BYTES, MAX_READ_MILLIS)
            } ?: return null
            bytes.toString(Charsets.UTF_8)
                .takeIf { it.length <= MAX_BODY_CHARS }
        } catch (error: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    internal fun readBounded(
        input: InputStream,
        maxBytes: Int,
        maxMillis: Long,
    ): ByteArray? {
        val deadline = System.nanoTime() + maxMillis * 1_000_000L
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            if (System.nanoTime() > deadline) return null
            val read = input.read(buffer)
            if (read < 0) break
            if (output.size() + read > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private const val MAX_BODY_CHARS = 512 * 1024
    // 512K UTF-8 chars can need up to about 1.5 MiB; keep every body the
    // character cap would have accepted.
    private const val MAX_BODY_BYTES = 2 * 1024 * 1024
    private const val MAX_READ_MILLIS = 15_000L
    private const val MAX_SEGMENTS = 1_000
    private const val MAX_BRANDING_ENTRIES = 100
}

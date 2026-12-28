package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.util.BoundedHttp
import com.wyzro.cassandra.core.util.SearchSource
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Fills in title, author, thumbnail, and duration for search results
 * whose flat entries carry only an id and a URL. Every lookup is
 * fail-soft: a failed request keeps the original entry.
 */
object SearchMetadataEnricher {
    private val json = Json { ignoreUnknownKeys = true }
    private const val MAX_BODY_BYTES = 256L * 1024
    private const val TIMEOUT_MILLIS = 5_000
    private const val MAX_ATTEMPTS = 3
    private const val MAX_CACHED = 256
    private val cache = LinkedHashMap<String, PlaylistEntry>()

    suspend fun enrich(
        source: SearchSource,
        entries: List<PlaylistEntry>,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        fetch: (String, Map<String, String>) -> String? = ::fetchText,
    ): List<PlaylistEntry> {
        if (source != SearchSource.YOUTUBE_MUSIC && source != SearchSource.BILIBILI) {
            return entries
        }
        val semaphore = Semaphore(8)
        return coroutineScope {
            entries.map { entry ->
                async {
                    val key = cacheKey(source, entry)
                    cached(key)?.let { return@async it }
                    semaphore.withPermit {
                        withContext(dispatcher) {
                            var result = entry
                            for (attempt in 1..MAX_ATTEMPTS) {
                                result = try {
                                    enrichEntry(source, result, fetch)
                                } catch (error: CancellationException) {
                                    throw error
                                } catch (_: Exception) {
                                    result
                                }
                                if (isComplete(result)) break
                                if (attempt < MAX_ATTEMPTS) {
                                    delay(300L * attempt)
                                }
                            }
                            // Official fallback: when the metadata
                            // provider failed or returned no thumbnail,
                            // YouTube's image CDN serves the thumbnail
                            // for a known video id without another
                            // request. Bounded by the retry loop above;
                            // this adds no fetch and cannot loop.
                            if (source == SearchSource.YOUTUBE_MUSIC &&
                                result.thumbnailUrl.isBlank()
                            ) {
                                officialYouTubeThumbnail(result.id)?.let { thumbnail ->
                                    result = result.copy(thumbnailUrl = thumbnail)
                                }
                            }
                            if (isComplete(result)) store(key, result)
                            result
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun isComplete(entry: PlaylistEntry): Boolean =
        entry.title.isNotBlank() && entry.title != "Untitled" &&
            entry.uploader.isNotBlank() && entry.thumbnailUrl.isNotBlank()

    private fun cacheKey(source: SearchSource, entry: PlaylistEntry): String =
        source.name + ":" + entry.id.ifBlank { entry.url }

    @Synchronized
    private fun cached(key: String): PlaylistEntry? = cache[key]

    @Synchronized
    private fun store(key: String, entry: PlaylistEntry) {
        cache[key] = entry
        while (cache.size > MAX_CACHED) {
            cache.remove(cache.keys.first())
        }
    }

    private fun enrichEntry(
        source: SearchSource,
        entry: PlaylistEntry,
        fetch: (String, Map<String, String>) -> String?,
    ): PlaylistEntry {
        return when (source) {
            SearchSource.YOUTUBE_MUSIC -> {
                if (entry.uploader.isNotBlank() && entry.thumbnailUrl.isNotBlank()) {
                    entry
                } else {
                    val watchUrl = "https://www.youtube.com/watch?v=${entry.id}"
                    val body = fetch(
                        "https://www.youtube.com/oembed?url=" +
                            URLEncoder.encode(watchUrl, "UTF-8") + "&format=json",
                        emptyMap(),
                    ) ?: return entry
                    applyYouTubeOEmbed(entry, body)
                }
            }
            SearchSource.BILIBILI -> {
                val bvid = Regex("(BV[0-9A-Za-z]+)").find(entry.url)?.groupValues?.get(1)
                    ?: entry.id.takeIf { it.startsWith("BV") }
                    ?: return entry
                val body = fetch(
                    "https://api.bilibili.com/x/web-interface/view?bvid=$bvid",
                    mapOf(
                        "Cookie" to "buvid3=${UUID.randomUUID()}infoc",
                        "Referer" to "https://www.bilibili.com/",
                    ),
                ) ?: return entry
                applyBilibiliView(entry, body)
            }
            else -> entry
        }
    }

    /**
     * Thumbnail on YouTube's official image CDN for a video id, or
     * null when the id is not a plausible video id. The id is strictly
     * validated so it can never alter the URL path.
     */
    fun officialYouTubeThumbnail(videoId: String): String? {
        val id = videoId.trim()
        if (id.length !in 6..20 || !id.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            return null
        }
        return "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    }

    fun applyYouTubeOEmbed(entry: PlaylistEntry, body: String): PlaylistEntry {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }
            .getOrNull() ?: return entry
        return entry.copy(
            title = entry.title.takeIf { it.isNotBlank() && it != "Untitled" }
                ?: root.text("title").ifBlank { entry.title },
            thumbnailUrl = root.text("thumbnail_url").ifBlank { entry.thumbnailUrl },
            uploader = root.text("author_name").ifBlank { entry.uploader },
        )
    }

    fun applyBilibiliView(entry: PlaylistEntry, body: String): PlaylistEntry {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }
            .getOrNull() ?: return entry
        val data = root["data"] as? JsonObject ?: return entry
        val owner = data["owner"] as? JsonObject
        val picture = data.text("pic").replaceFirst("http://", "https://")
        return entry.copy(
            title = data.text("title").ifBlank { entry.title },
            thumbnailUrl = picture.ifBlank { entry.thumbnailUrl },
            durationSeconds = data.number("duration").takeIf { it > 0 }
                ?: entry.durationSeconds,
            uploader = owner?.text("name").orEmpty().ifBlank { entry.uploader },
        )
    }

    private fun fetchText(url: String, headers: Map<String, String>): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MILLIS
                readTimeout = TIMEOUT_MILLIS
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36",
                )
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val bytes = connection.inputStream.use { input ->
                BoundedHttp.readBounded(input, MAX_BODY_BYTES, TIMEOUT_MILLIS.toLong())
            } ?: return null
            bytes.toString(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun JsonObject.text(key: String): String {
        val primitive = this[key] as? JsonPrimitive ?: return ""
        return primitive.contentOrNull.orEmpty()
    }

    private fun JsonObject.number(key: String): Long {
        val primitive = this[key] as? JsonPrimitive ?: return 0
        return primitive.longOrNull ?: 0
    }
}

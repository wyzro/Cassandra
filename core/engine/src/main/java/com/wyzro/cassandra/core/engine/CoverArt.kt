package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.util.BoundedHttp
import com.wyzro.cassandra.core.util.Urls
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException

/**
 * Custom cover art for audio downloads. yt-dlp only embeds the
 * thumbnail it fetched itself, so the chosen image is downloaded into
 * the task directory and remuxed into the finished file with the
 * bundled ffmpeg. Every step is fail-soft: a bad address, a non-image
 * response, or a failed remux leaves the download untouched.
 */
object CoverArt {
    const val INTERNAL_PREFIX = ".cassandra-"
    private const val MAX_COVER_BYTES = 10 * 1024 * 1024
    private const val MAX_REDIRECTS = 3
    private const val EMBED_TIMEOUT_MILLIS = 120_000L

    // Whole download, redirects included: a trickling host must not
    // hold a queue slot in preparation. The per-read socket timeout
    // alone never fires while bytes keep arriving.
    private const val DOWNLOAD_DEADLINE_MILLIS = 45_000L

    /** Image extension from magic bytes, or null when not an image. */
    fun imageExtension(bytes: ByteArray): String? = when {
        bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte() -> "jpg"
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> "png"
        bytes.size >= 12 &&
            bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "RIFF" &&
            bytes.copyOfRange(8, 12).toString(Charsets.US_ASCII) == "WEBP" ->
            "webp"
        else -> null
    }

    /**
     * Downloads [url] into [directory] as an internal file that the
     * publisher never picks up. HTTPS redirects only, bounded size,
     * type decided by the bytes. Null on any failure.
     */
    fun download(url: String, directory: File): File? {
        if (!Urls.isValidCoverArtUrl(url)) return null
        val deadlineNanos = System.nanoTime() +
            DOWNLOAD_DEADLINE_MILLIS * 1_000_000L
        var current = url.trim()
        repeat(MAX_REDIRECTS + 1) {
            val remainingMillis =
                (deadlineNanos - System.nanoTime()) / 1_000_000L
            if (remainingMillis <= 0) return null
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(current).openConnection() as HttpURLConnection)
                    .apply {
                        // Socket timeouts shrink with the deadline so
                        // connect and header phases count against it.
                        connectTimeout = minOf(8_000L, remainingMillis).toInt()
                        readTimeout = minOf(15_000L, remainingMillis).toInt()
                        instanceFollowRedirects = false
                        setRequestProperty(
                            "User-Agent",
                            "Cassandra/1.0.0 (https://github.com/wyzro/Cassandra)",
                        )
                        setRequestProperty("Accept", "image/jpeg,image/png,image/webp")
                    }
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val bytes = readBounded(connection, deadlineNanos)
                            ?: return null
                        val extension = imageExtension(bytes) ?: return null
                        directory.mkdirs()
                        val file = File(
                            directory,
                            "${INTERNAL_PREFIX}cover.$extension",
                        )
                        file.writeBytes(bytes)
                        return file
                    }
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307,
                    308,
                    -> {
                        val location = connection.getHeaderField("Location")
                            ?: return null
                        val next = URL(URL(current), location).toString()
                        if (!Urls.isValidCoverArtUrl(next)) return null
                        current = next
                    }
                    else -> return null
                }
            } catch (error: Exception) {
                return null
            } finally {
                connection?.disconnect()
            }
        }
        return null
    }

    private fun readBounded(
        connection: HttpURLConnection,
        deadlineNanos: Long,
    ): ByteArray? {
        if (connection.contentLengthLong > MAX_COVER_BYTES) return null
        val remainingMillis =
            (deadlineNanos - System.nanoTime()) / 1_000_000L
        if (remainingMillis <= 0) return null
        return connection.inputStream.use { input ->
            BoundedHttp.readBounded(
                input,
                MAX_COVER_BYTES.toLong(),
                maxMillis = remainingMillis,
                rejectEmpty = true,
            )
        }
    }

    /**
     * ffmpeg remux that adds [cover] as the attached picture. Only
     * containers with a standard attached-picture form are supported;
     * anything else returns null and the file keeps its own artwork.
     */
    fun embedCommand(
        ffmpegPath: String,
        media: File,
        cover: File,
        output: File,
    ): List<String>? {
        val base = listOf(
            ffmpegPath, "-y", "-v", "error",
            "-i", media.absolutePath,
            "-i", cover.absolutePath,
            "-map", "0:a", "-map", "1:v",
            "-c", "copy",
        )
        val tail = when (media.extension.lowercase()) {
            "mp3" -> listOf(
                "-id3v2_version", "3",
                "-metadata:s:v", "title=Album cover",
                "-metadata:s:v", "comment=Cover (front)",
            )
            "m4a", "m4b", "mp4", "flac" -> listOf(
                "-disposition:v:0", "attached_pic",
            )
            else -> return null
        }
        return base + tail + output.absolutePath
    }

    /**
     * Replaces [media] with a covered copy on success. The original is
     * kept whenever ffmpeg is missing, fails, or produces nothing.
     */
    suspend fun embed(ffmpegPath: String, media: File, cover: File): Boolean {
        if (ffmpegPath.isBlank() || !File(ffmpegPath).canExecute()) return false
        if (!media.isFile || !cover.isFile) return false
        val output = File(
            media.parentFile,
            "${INTERNAL_PREFIX}cover-out.${media.extension}",
        )
        val command = embedCommand(ffmpegPath, media, cover, output)
            ?: return false
        return try {
            val outcome = ProcessRunner.runCancellable(command, EMBED_TIMEOUT_MILLIS)
            if (outcome.timedOut || outcome.exitCode != 0 || !output.isFile ||
                output.length() == 0L
            ) {
                output.delete()
                return false
            }
            if (!AtomicFileReplace.replace(output, media)) {
                output.delete()
                return false
            }
            true
        } catch (error: CancellationException) {
            output.delete()
            throw error
        } catch (error: Exception) {
            output.delete()
            false
        }
    }
}

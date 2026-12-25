package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.util.Urls
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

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

    /** Image extension from magic bytes, or null when not an image. */
    internal fun imageExtension(bytes: ByteArray): String? = when {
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
        var current = url.trim()
        repeat(MAX_REDIRECTS + 1) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(current).openConnection() as HttpURLConnection)
                    .apply {
                        connectTimeout = 8_000
                        readTimeout = 15_000
                        instanceFollowRedirects = false
                        setRequestProperty(
                            "User-Agent",
                            "Cassandra/1.0.0 (https://github.com/wyzro/Cassandra)",
                        )
                        setRequestProperty("Accept", "image/jpeg,image/png,image/webp")
                    }
                when (connection.responseCode) {
                    HttpURLConnection.HTTP_OK -> {
                        val bytes = readBounded(connection) ?: return null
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
                    307, 308 -> {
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

    private fun readBounded(connection: HttpURLConnection): ByteArray? {
        if (connection.contentLengthLong > MAX_COVER_BYTES) return null
        return connection.inputStream.use { input ->
            val buffer = ByteArray(MAX_COVER_BYTES + 1)
            var total = 0
            while (total < buffer.size) {
                val read = input.read(buffer, total, buffer.size - total)
                if (read < 0) break
                total += read
            }
            if (total == 0 || total > MAX_COVER_BYTES) null
            else buffer.copyOf(total)
        }
    }

    /**
     * ffmpeg remux that adds [cover] as the attached picture. Only
     * containers with a standard attached-picture form are supported;
     * anything else returns null and the file keeps its own artwork.
     */
    internal fun embedCommand(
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

    /** Polls for exit; Process.waitFor(timeout) needs API 26. */
    private fun awaitExit(process: Process, timeoutMillis: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            try {
                process.exitValue()
                return true
            } catch (stillRunning: IllegalThreadStateException) {
                Thread.sleep(250)
            }
        }
        return try {
            process.exitValue()
            true
        } catch (stillRunning: IllegalThreadStateException) {
            false
        }
    }

    /**
     * Replaces [media] with a covered copy on success. The original is
     * kept whenever ffmpeg is missing, fails, or produces nothing.
     */
    fun embed(ffmpegPath: String, media: File, cover: File): Boolean {
        if (ffmpegPath.isBlank() || !File(ffmpegPath).canExecute()) return false
        if (!media.isFile || !cover.isFile) return false
        val output = File(
            media.parentFile,
            "${INTERNAL_PREFIX}cover-out.${media.extension}",
        )
        val command = embedCommand(ffmpegPath, media, cover, output)
            ?: return false
        return try {
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            process.inputStream.readBytes()
            if (!awaitExit(process, TimeUnit.SECONDS.toMillis(120))) {
                process.destroy()
                output.delete()
                return false
            }
            if (process.exitValue() != 0 || !output.isFile ||
                output.length() == 0L
            ) {
                output.delete()
                return false
            }
            if (!output.renameTo(media)) {
                output.copyTo(media, overwrite = true)
                output.delete()
            }
            true
        } catch (error: Exception) {
            output.delete()
            false
        }
    }
}

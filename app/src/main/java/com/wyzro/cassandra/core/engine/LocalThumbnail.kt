package com.wyzro.cassandra.core.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * Extracts a still image from a finished media file: a video frame, or
 * the embedded cover art of an audio file. Implementations are
 * fail-soft and return null when no image can be read.
 */
interface ThumbnailFrameExtractor {
    fun extract(source: File): Bitmap?
    fun extract(context: Context, source: Uri): Bitmap?
}

/** [MediaMetadataRetriever] backed extractor, API 24 safe. */
class MediaMetadataFrameExtractor : ThumbnailFrameExtractor {
    override fun extract(source: File): Bitmap? =
        extractWith { retriever -> retriever.setDataSource(source.absolutePath) }

    override fun extract(context: Context, source: Uri): Bitmap? =
        extractWith { retriever -> retriever.setDataSource(context, source) }

    private fun extractWith(open: (MediaMetadataRetriever) -> Unit): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            open(retriever)
            val hasVideo = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO,
            ) == "yes"
            val frame = if (hasVideo) {
                val durationMillis = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION,
                )?.toLongOrNull() ?: 0L
                // A second in, or halfway for very short clips, avoids
                // the black first frame many social videos start with.
                val atMicros = minOf(1_000_000L, durationMillis * 500L)
                    .coerceAtLeast(0L)
                retriever.getFrameAtTime(
                    atMicros,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: retriever.frameAtTime
            } else {
                null
            }
            frame ?: retriever.embeddedPicture?.let { bytes ->
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}

/**
 * Bounded local thumbnail cache in app-private storage, one JPEG per
 * task. Remote social thumbnail addresses are signed and expire, so a
 * finished download keeps a frame of its own file for queue, history,
 * and detail display. Files are removed with their task.
 */
class LocalThumbnailStore(
    context: Context,
    private val extractor: ThumbnailFrameExtractor = MediaMetadataFrameExtractor(),
) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, DIRECTORY_NAME)

    fun fileFor(taskId: String): File =
        File(directory, "${taskId.replace(UNSAFE_CHARS, "_")}.jpg")

    /** Captures from a local media file; returns the stored path or "". */
    fun capture(taskId: String, source: File): String =
        store(taskId) { extractor.extract(source) }

    /** Captures from a published media URI; returns the stored path or "". */
    fun capture(taskId: String, source: Uri): String =
        store(taskId) { extractor.extract(appContext, source) }

    fun delete(taskId: String) {
        runCatching { fileFor(taskId).delete() }
    }

    /** Removes cached thumbnails whose task row no longer exists. */
    fun deleteOrphans(validTaskIds: Set<String>) {
        val files = runCatching { directory.listFiles() }.getOrNull() ?: return
        val validNames = validTaskIds.mapTo(mutableSetOf()) { fileFor(it).name }
        files.filter { it.isFile && it.name !in validNames }
            .forEach { runCatching { it.delete() } }
    }

    private fun store(taskId: String, extract: () -> Bitmap?): String {
        val bitmap = try {
            extract()
        } catch (_: Exception) {
            null
        } ?: return ""
        return try {
            val scaled = scaleDown(bitmap)
            directory.mkdirs()
            val target = fileFor(taskId)
            val temporary = File(directory, "${target.name}.tmp")
            FileOutputStream(temporary).use { stream ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
            }
            if (temporary.length() == 0L || temporary.length() > MAX_BYTES) {
                temporary.delete()
                return ""
            }
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
            if (scaled !== bitmap) scaled.recycle()
            target.absolutePath
        } catch (_: Exception) {
            ""
        } finally {
            runCatching { bitmap.recycle() }
        }
    }

    private fun scaleDown(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= MAX_DIMENSION_PX) return bitmap
        val scale = MAX_DIMENSION_PX.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }

    companion object {
        private const val DIRECTORY_NAME = "thumbnails"
        private const val MAX_DIMENSION_PX = 512
        private const val MAX_BYTES = 512L * 1024L
        private const val JPEG_QUALITY = 80
        private val UNSAFE_CHARS = Regex("[^A-Za-z0-9-]")
    }
}

/**
 * The media file a thumbnail should be taken from: an explicit engine
 * output when present, otherwise the largest media file in the task
 * directory. Sidecars (subtitles, descriptions, cover images, partial
 * files) never qualify.
 */
internal fun primaryMediaFile(
    directory: File,
    outputPaths: List<String>,
): File? {
    val explicit = outputPaths.map { File(it) }
        .filter { it.isFile && it.length() > 0 && isMediaFile(it.name) }
    if (explicit.isNotEmpty()) return explicit.maxByOrNull { it.length() }
    return directory.walkTopDown()
        .filter { it.isFile && it.length() > 0 && isMediaFile(it.name) }
        .maxByOrNull { it.length() }
}

private fun isMediaFile(name: String): Boolean {
    val lower = name.lowercase()
    if (lower.startsWith(".cassandra-")) return false
    return MEDIA_EXTENSIONS.any { lower.endsWith(it) }
}

private val MEDIA_EXTENSIONS = listOf(
    ".mp4", ".mkv", ".webm", ".mov", ".m4v", ".avi", ".ts",
    ".mp3", ".m4a", ".opus", ".ogg", ".flac", ".wav", ".aac",
)

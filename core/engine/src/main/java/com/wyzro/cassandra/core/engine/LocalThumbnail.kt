package com.wyzro.cassandra.core.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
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

/** [MediaMetadataRetriever] backed extractor. */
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
                // Decode at thumbnail size where the platform can: a
                // full-resolution 4K/8K frame is tens of megabytes held
                // only to shrink it to 512 px afterwards. Android 8.0
                // has no scaled extraction, so there a frame is taken
                // only when its dimensions are known and modest.
                val scaledFrame =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            atMicros,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            THUMBNAIL_MAX_DIMENSION_PX,
                            THUMBNAIL_MAX_DIMENSION_PX,
                        )
                    } else {
                        null
                    }
                // Scaled extraction can refuse some codecs; a modest
                // full frame is still a safe fallback.
                if (scaledFrame != null) {
                    scaledFrame
                } else if (
                    fullFrameWithinBudget(
                        retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
                        )?.toIntOrNull(),
                        retriever.extractMetadata(
                            MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT,
                        )?.toIntOrNull(),
                    )
                ) {
                    retriever.getFrameAtTime(
                        atMicros,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    ) ?: retriever.frameAtTime
                } else {
                    null
                }
            } else {
                null
            }
            frame ?: retriever.embeddedPicture?.let { bytes ->
                decodeEmbeddedPicture(bytes)
            }
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            // A thumbnail is optional; never let its decode take the
            // finished download down with it.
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
        } catch (_: OutOfMemoryError) {
            null
        } ?: return ""
        var scaled: Bitmap? = null
        return try {
            val scaledBitmap = scaleDown(bitmap)
            scaled = scaledBitmap
            directory.mkdirs()
            val target = fileFor(taskId)
            val temporary = File(directory, "${target.name}.tmp")
            FileOutputStream(temporary).use { stream ->
                scaledBitmap.compress(
                    Bitmap.CompressFormat.JPEG,
                    JPEG_QUALITY,
                    stream,
                )
            }
            if (temporary.length() == 0L || temporary.length() > MAX_BYTES) {
                temporary.delete()
                return ""
            }
            if (!temporary.renameTo(target)) {
                temporary.copyTo(target, overwrite = true)
                temporary.delete()
            }
            target.absolutePath
        } catch (_: Exception) {
            ""
        } catch (_: OutOfMemoryError) {
            ""
        } finally {
            if (scaled !== bitmap) {
                runCatching { scaled?.recycle() }
            }
            runCatching { bitmap.recycle() }
        }
    }

    private fun scaleDown(bitmap: Bitmap): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= THUMBNAIL_MAX_DIMENSION_PX) return bitmap
        val scale = THUMBNAIL_MAX_DIMENSION_PX.toFloat() / longest
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }

    companion object {
        private const val DIRECTORY_NAME = "thumbnails"
        private const val MAX_BYTES = 512L * 1024L
        private const val JPEG_QUALITY = 80
        private val UNSAFE_CHARS = Regex("[^A-Za-z0-9-]")
    }
}

private const val THUMBNAIL_MAX_DIMENSION_PX = 512

// Embedded art is sampled to at most this long side before the final
// scale, so a huge cover never decodes at full size.
private const val EMBEDDED_DECODE_MAX_DIMENSION_PX = 1024
private const val MAX_EMBEDDED_PICTURE_BYTES = 20 * 1024 * 1024

// Full frames (Android 8.0 only) are capped at about 1080p: roughly
// 8 MB as ARGB, against 33 MB for 4K and 132 MB for 8K.
private const val MAX_FULL_FRAME_PIXELS = 1920L * 1080L

/** Whether a full-resolution frame of this size is safe to decode. */
fun fullFrameWithinBudget(width: Int?, height: Int?): Boolean =
    width != null && height != null && width > 0 && height > 0 &&
        width.toLong() * height.toLong() <= MAX_FULL_FRAME_PIXELS

/**
 * Power-of-two [BitmapFactory.Options.inSampleSize] that brings the
 * long side of a [width] x [height] image to at most [maxDimension].
 */
fun thumbnailDecodeSampleSize(
    width: Int,
    height: Int,
    maxDimension: Int,
): Int {
    var sampleSize = 1
    val longest = maxOf(width, height)
    while ((longest + sampleSize - 1) / sampleSize > maxDimension &&
        sampleSize < (1 shl 30)
    ) {
        sampleSize *= 2
    }
    return sampleSize
}

/** Decodes embedded cover art sampled down, never at full size. */
private fun decodeEmbeddedPicture(bytes: ByteArray): Bitmap? {
    if (bytes.isEmpty() || bytes.size > MAX_EMBEDDED_PICTURE_BYTES) {
        return null
    }
    val bounds = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
    }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = thumbnailDecodeSampleSize(
            bounds.outWidth,
            bounds.outHeight,
            EMBEDDED_DECODE_MAX_DIMENSION_PX,
        )
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/**
 * The media file a thumbnail should be taken from: an explicit engine
 * output when present, otherwise the largest media file in the task
 * directory. Sidecars (subtitles, descriptions, cover images, partial
 * files) never qualify.
 */
fun primaryMediaFile(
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

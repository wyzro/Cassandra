package com.wyzro.cassandra.core.engine

import java.io.File
import kotlinx.coroutines.CancellationException

/**
 * Renders a downloaded subtitle file into the video picture with the
 * bundled ffmpeg (built with libass). Runs after the download, before
 * publishing, on the task's own files. Every failure keeps the
 * original video untouched and reports false so the caller can warn
 * instead of failing the download.
 */
object BurnSubtitles {
    private val videoExtensions = setOf("mp4", "mkv", "mov", "m4v")
    private val subtitleExtensions = setOf("srt", "vtt", "ass", "ssa")
    private const val BURN_TIMEOUT_MILLIS = 30L * 60 * 1000

    /** Largest video file and first subtitle file among [outputPaths]. */
    internal fun pickFiles(outputPaths: List<String>): Pair<File, File>? {
        val files = outputPaths.map { File(it) }.filter { it.isFile && it.length() > 0 }
        val video = files
            .filter { it.extension.lowercase() in videoExtensions }
            .maxByOrNull { it.length() }
            ?: return null
        val subtitle = files
            .filter { it.extension.lowercase() in subtitleExtensions }
            .sortedWith(
                compareBy<File> { if (it.extension.lowercase() == "srt") 0 else 1 }
                    .thenBy { it.name },
            )
            .firstOrNull()
            ?: return null
        return video to subtitle
    }

    /** Escapes a path for use inside an ffmpeg filter argument. */
    fun filterPath(path: String): String =
        path.replace("\\", "\\\\")
            .replace(":", "\\:")
            .replace("'", "\\'")

    fun burnCommand(
        ffmpegPath: String,
        video: File,
        subtitle: File,
        output: File,
    ): List<String> = listOf(
        ffmpegPath, "-y", "-v", "error",
        "-i", video.absolutePath,
        "-vf", "subtitles='${filterPath(subtitle.absolutePath)}'",
        "-c:v", "libx264",
        "-preset", "veryfast",
        "-crf", "18",
        "-c:a", "copy",
        output.absolutePath,
    )

    /**
     * Replaces [video] with a subtitled copy on success. The original
     * is kept whenever ffmpeg is missing, fails, times out, or
     * produces nothing.
     */
    suspend fun burn(ffmpegPath: String, video: File, subtitle: File): Boolean {
        if (ffmpegPath.isBlank() || !File(ffmpegPath).canExecute()) return false
        if (!video.isFile || !subtitle.isFile) return false
        val output = File(
            video.parentFile,
            ".cassandra-burn-out.${video.extension}",
        )
        return try {
            val outcome = ProcessRunner.runCancellable(
                burnCommand(ffmpegPath, video, subtitle, output),
                BURN_TIMEOUT_MILLIS,
            )
            if (outcome.timedOut || outcome.exitCode != 0 || !output.isFile ||
                output.length() == 0L
            ) {
                output.delete()
                return false
            }
            if (!AtomicFileReplace.replace(output, video)) {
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

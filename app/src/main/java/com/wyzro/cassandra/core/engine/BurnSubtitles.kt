package com.wyzro.cassandra.core.engine

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Renders a downloaded subtitle file into the video picture with the
 * bundled ffmpeg (built with libass). Runs after the download, before
 * publishing, on the task's own files. Every failure keeps the
 * original video untouched and reports false so the caller can warn
 * instead of failing the download.
 */
internal object BurnSubtitles {
    private val videoExtensions = setOf("mp4", "mkv", "mov", "m4v")
    private val subtitleExtensions = setOf("srt", "vtt", "ass", "ssa")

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
    internal fun filterPath(path: String): String =
        path.replace("\\", "\\\\")
            .replace(":", "\\:")
            .replace("'", "\\'")

    internal fun burnCommand(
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
     * Replaces [video] with a subtitled copy on success. The original
     * is kept whenever ffmpeg is missing, fails, times out, or
     * produces nothing.
     */
    fun burn(ffmpegPath: String, video: File, subtitle: File): Boolean {
        if (ffmpegPath.isBlank() || !File(ffmpegPath).canExecute()) return false
        if (!video.isFile || !subtitle.isFile) return false
        val output = File(
            video.parentFile,
            ".cassandra-burn-out.${video.extension}",
        )
        return try {
            val process = ProcessBuilder(
                burnCommand(ffmpegPath, video, subtitle, output),
            )
                .redirectErrorStream(true)
                .start()
            // Drain output so a chatty ffmpeg cannot block on a full pipe.
            val drain = Thread { process.inputStream.readBytes() }
            drain.isDaemon = true
            drain.start()
            if (!awaitExit(process, TimeUnit.MINUTES.toMillis(30))) {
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
            if (!output.renameTo(video)) {
                output.copyTo(video, overwrite = true)
                output.delete()
            }
            true
        } catch (error: Exception) {
            output.delete()
            false
        }
    }
}

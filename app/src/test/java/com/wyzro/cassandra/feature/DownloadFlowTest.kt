package com.wyzro.cassandra.feature

import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.feature.downloads.LogFilter
import com.wyzro.cassandra.feature.downloads.logMatchesFilter
import com.wyzro.cassandra.feature.options.literalFilename
import com.wyzro.cassandra.feature.options.manualFilenameTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFlowTest {
    @Test
    fun manualFilenameStripsExtensionAndEscapesTemplate() {
        assertEquals(
            "My Video.%(ext)s",
            manualFilenameTemplate("My Video.mp4"),
        )
        assertEquals(
            "100%% sure.%(ext)s",
            manualFilenameTemplate("100% sure"),
        )
        assertEquals(
            "a b.%(ext)s",
            manualFilenameTemplate("a/b"),
        )
        assertEquals("", manualFilenameTemplate("  "))
    }

    @Test
    fun literalFilenameRoundTripsManualNamesOnly() {
        assertEquals(
            "100% sure",
            literalFilename(manualFilenameTemplate("100% sure")),
        )
        assertNull(literalFilename("%(title)s.%(ext)s"))
        assertNull(literalFilename("%(title)s"))
    }

    @Test
    fun logFiltersSeparateErrorsFromProgress() {
        fun log(level: String, message: String) = TaskLogUi(
            taskId = "task",
            level = level,
            message = message,
            createdAtMillis = 0,
        )
        val error = log("error", "Download failed")
        val warning = log("warning", "Retrying fragment")
        val progress = log("info", "Download started.")
        val engine = log("engine", "Merging formats")
        val other = log("info", "Cookie profile loaded")

        assertTrue(logMatchesFilter(error, LogFilter.ERRORS))
        assertTrue(logMatchesFilter(warning, LogFilter.ERRORS))
        assertFalse(logMatchesFilter(progress, LogFilter.ERRORS))
        assertTrue(logMatchesFilter(progress, LogFilter.PROGRESS))
        assertTrue(logMatchesFilter(engine, LogFilter.PROGRESS))
        assertFalse(logMatchesFilter(error, LogFilter.PROGRESS))
        assertFalse(logMatchesFilter(other, LogFilter.PROGRESS))
        assertTrue(logMatchesFilter(other, LogFilter.ALL))

        val encodingNoise = log(
            "yt-dlp|download|error",
            "[debug] Encodings: locale utf-8, error utf-8 (No ANSI)",
        )
        assertFalse(logMatchesFilter(encodingNoise, LogFilter.ALL))
        assertFalse(logMatchesFilter(encodingNoise, LogFilter.ERRORS))
        assertFalse(
            logMatchesFilter(encodingNoise, LogFilter.ALL, "Encodings"),
        )
    }
}

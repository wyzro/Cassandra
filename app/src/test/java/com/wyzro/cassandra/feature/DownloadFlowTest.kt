package com.wyzro.cassandra.feature

import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.feature.downloads.LogFilter
import com.wyzro.cassandra.feature.downloads.filterTaskLogs
import com.wyzro.cassandra.feature.downloads.logMatchesFilter
import com.wyzro.cassandra.feature.downloads.logViewIsTruncated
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

    @Test
    fun filterTaskLogsMatchesPerLogFilterAndCountsAllErrors() {
        fun log(id: Long, level: String, message: String) = TaskLogUi(
            id = id,
            taskId = "task",
            level = level,
            message = message,
            createdAtMillis = 0,
        )
        val logs = listOf(
            log(1, "error", "Download FAILED"),
            log(2, "warning", "Retrying fragment"),
            log(3, "info", "Download started."),
            log(
                4,
                "yt-dlp|download|error",
                "[debug] Encodings: locale utf-8, error utf-8 (No ANSI)",
            ),
        )
        for (filter in LogFilter.entries) {
            for (query in listOf("", "download", "FAILED", "yt-dlp")) {
                val (visible, errorCount) =
                    filterTaskLogs(logs, filter, query, "")
                assertEquals(
                    logs.filter { logMatchesFilter(it, filter, query) },
                    visible,
                )
                // The count covers every log, not only visible rows,
                // and never the hidden encoding noise.
                assertEquals(2, errorCount)
            }
        }
    }

    @Test
    fun logTruncationNoticeKeysOnTheObservedWindow() {
        // The page observes at most MAX_LOG_ROWS_OBSERVED rows, so
        // the notice must trigger at that cap; keying it on the
        // larger storage cap would never show it.
        assertFalse(logViewIsTruncated(0))
        assertFalse(
            logViewIsTruncated(LoadCaps.MAX_LOG_ROWS_OBSERVED - 1),
        )
        assertTrue(logViewIsTruncated(LoadCaps.MAX_LOG_ROWS_OBSERVED))
    }
}

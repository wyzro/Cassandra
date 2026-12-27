package com.wyzro.cassandra.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LogLabelsTest {
    @Test
    fun `classifies yt-dlp download and probe lines`() {
        assertEquals(
            LogLabel("yt-dlp", "download", "info"),
            LogLabel.classifyEngineLine("[download] 42.0% of 10MiB at 1MiB/s ETA 00:05"),
        )
        assertEquals(
            "probe",
            LogLabel.classifyEngineLine("[youtube] abc: Downloading webpage").stage,
        )
    }

    @Test
    fun `classifies ffmpeg post and aria2 lines`() {
        assertEquals(
            LogLabel("ffmpeg", "post", "info"),
            LogLabel.classifyEngineLine("[Merger] Merging formats into \"x.mp4\" [ffmpeg]"),
        )
        assertEquals(
            "aria2c",
            LogLabel.classifyEngineLine("[#a1b2 1MiB/10MiB(10%) CN:4 DL:1MiB]").source,
        )
    }

    @Test
    fun `severity and round trip and legacy rows`() {
        val label = LogLabel.classifyEngineLine("WARNING: unable to download thumbnail")
        assertEquals("warning", label.severity)
        assertEquals(label, LogLabel.parse(label.encode()))
        assertEquals(
            LogLabel("app", "download", "error"),
            LogLabel.parse("error", "failed"),
        )
        assertEquals(
            "ffmpeg",
            LogLabel.parse("engine", "[ffmpeg] Converting").source,
        )
    }
}

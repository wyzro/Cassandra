package com.wyzro.cassandra.feature

import com.wyzro.cassandra.core.domain.SelfTestInputs
import com.wyzro.cassandra.core.domain.SelfTestLogic
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.StorageCompletedRow
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.StorageTotals
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.feature.settings.HealthCheckId
import com.wyzro.cassandra.feature.settings.HealthCookieSummary
import com.wyzro.cassandra.feature.settings.HealthDiagnosticsRequest
import com.wyzro.cassandra.feature.settings.HealthInputs
import com.wyzro.cassandra.feature.settings.HealthPlatformSnapshot
import com.wyzro.cassandra.feature.settings.HealthStatus
import com.wyzro.cassandra.feature.settings.SettingsHealthLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsHealthTest {
    private val now = 1_700_000_000_000L

    private fun task(
        id: String,
        status: TaskStatus,
        updatedAtMillis: Long = now,
    ) = TaskSummary(
        id = id,
        url = "https://example.com/$id",
        title = "Title $id",
        status = status,
        phase = DownloadPhase.DOWNLOADING,
        createdAtMillis = now - 60_000,
        updatedAtMillis = updatedAtMillis,
    )

    private fun inputs(
        engineState: EngineState = EngineState.READY,
        engineVersion: String = "2026.01.01",
        tools: Map<String, Boolean> = mapOf("ffmpeg" to true, "aria2c" to true),
        platform: HealthPlatformSnapshot = HealthPlatformSnapshot(
            storageWritable = true,
            destinationLabel = "Download/Cassandra",
            networkAvailable = true,
            meteredNetwork = false,
            batteryRestricted = false,
        ),
        cookies: HealthCookieSummary = HealthCookieSummary(total = 2, needsAttention = 0),
        queueTasks: List<TaskSummary> = emptyList(),
        runningCount: Int = 0,
    ) = HealthInputs(
        engineVersion = engineVersion,
        engineState = engineState,
        tools = tools,
        platform = platform,
        cookies = cookies,
        queueTasks = queueTasks,
        runningCount = runningCount,
        nowMillis = now,
        selfTest = SelfTestLogic.evaluate(
            SelfTestInputs(
                engineVersion = "2026.01.01",
                ffmpegAvailable = true,
                aria2cAvailable = true,
                databaseReadable = true,
                storageWritable = true,
                stuckCount = 0,
                crashPresent = false,
            ),
            now,
        ),
    )

    @Test
    fun healthyInputsAreAllOk() {
        val results = SettingsHealthLogic.evaluate(inputs())
        assertEquals(HealthCheckId.entries.size, results.size)
        assertTrue(results.all { it.status == HealthStatus.OK })
    }

    @Test
    fun failedEngineAndMissingFfmpegAreErrors() {
        val results = SettingsHealthLogic.evaluate(
            inputs(
                engineState = EngineState.FAILED,
                tools = mapOf("ffmpeg" to false),
            ),
        ).associateBy { it.id }
        assertEquals(HealthStatus.ERROR, results.getValue(HealthCheckId.ENGINE).status)
        assertEquals(HealthStatus.ERROR, results.getValue(HealthCheckId.FFMPEG).status)
        // aria2c was not reported, so its state stays unknown.
        assertEquals(HealthStatus.UNKNOWN, results.getValue(HealthCheckId.ARIA2C).status)
    }

    @Test
    fun missingAria2cAndOfflineAreWarnings() {
        val results = SettingsHealthLogic.evaluate(
            inputs(
                tools = mapOf("FFmpeg" to true, "aria2" to false),
                platform = HealthPlatformSnapshot(
                    storageWritable = false,
                    destinationLabel = "Movies",
                    networkAvailable = false,
                    batteryRestricted = true,
                ),
                cookies = HealthCookieSummary(total = 3, needsAttention = 1),
            ),
        ).associateBy { it.id }
        assertEquals(HealthStatus.OK, results.getValue(HealthCheckId.FFMPEG).status)
        assertEquals(HealthStatus.WARNING, results.getValue(HealthCheckId.ARIA2C).status)
        assertEquals(HealthStatus.ERROR, results.getValue(HealthCheckId.STORAGE).status)
        assertEquals(HealthStatus.WARNING, results.getValue(HealthCheckId.NETWORK).status)
        assertEquals(HealthStatus.WARNING, results.getValue(HealthCheckId.COOKIES).status)
        assertEquals(HealthStatus.WARNING, results.getValue(HealthCheckId.BATTERY).status)
    }

    @Test
    fun stuckCountCoversInterruptedAndOrphanedRunningOnly() {
        val tasks = listOf(
            task("interrupted", TaskStatus.INTERRUPTED),
            task("running", TaskStatus.RUNNING),
            task("queued", TaskStatus.QUEUED, updatedAtMillis = now - 86_400_000),
            task("paused", TaskStatus.PAUSED, updatedAtMillis = now - 86_400_000),
        )
        // No live job owns the running task, so it is stuck too.
        assertEquals(2, SettingsHealthLogic.stuckCount(tasks, runningCount = 0, nowMillis = now))
        // A live job with fresh progress is not stuck.
        assertEquals(1, SettingsHealthLogic.stuckCount(tasks, runningCount = 1, nowMillis = now))
        // A live job with stale progress is stuck again.
        val stale = listOf(
            task(
                "stale",
                TaskStatus.RUNNING,
                updatedAtMillis = now - SettingsHealthLogic.STUCK_AFTER_MILLIS - 1,
            ),
        )
        assertEquals(1, SettingsHealthLogic.stuckCount(stale, runningCount = 1, nowMillis = now))
    }

    @Test
    fun cookieSummaryCountsExpiredAndInvalidProfiles() {
        fun profile(id: String, status: String, expiry: Long = 0) = CookieProfileUi(
            id = id,
            label = id,
            siteKey = "example.com",
            status = status,
            earliestExpiryMillis = expiry,
            createdAtMillis = now,
            updatedAtMillis = now,
        )
        val summary = HealthCookieSummary.from(
            listOf(
                profile("ok", "valid", expiry = now + 86_400_000),
                profile("invalid", "invalid"),
                profile("expired", "needs-login", expiry = now - 1),
                profile("unknown", "unknown"),
            ),
            nowMillis = now,
        )
        assertEquals(4, summary.total)
        assertEquals(2, summary.needsAttention)
    }

    @Test
    fun verificationSummarySeparatesMissingAndZeroByteFiles() {
        val projection = StorageProjection(
            totals = StorageTotals(missingCount = 1),
            completedRows = listOf(
                StorageCompletedRow(id = "ok", outputSizeBytes = 100),
                StorageCompletedRow(id = "zero", outputSizeBytes = 0),
                StorageCompletedRow(id = "gone", outputSizeBytes = 0, outputMissing = true),
            ),
            missingIds = listOf("gone"),
        )
        val summary = SettingsHealthLogic.verificationSummary(projection)
        assertEquals(3, summary.checkedCompleted)
        assertEquals(1, summary.missing)
        assertEquals(1, summary.corruptSuspect)
    }

    @Test
    fun sanitizeLogLineRemovesSecretsLinksAndPaths() {
        val line = "GET https://cdn.example.com/video.mp4?token=abc123 " +
            "Authorization: Bearer secretvalue123 " +
            "saved to /storage/emulated/0/Download/video.mp4 " +
            "content://media/external/video/42 user@example.com"
        val clean = SettingsHealthLogic.sanitizeLogLine(line)
        assertFalse(clean.contains("abc123"))
        assertFalse(clean.contains("secretvalue123"))
        assertFalse(clean.contains("/storage/"))
        assertFalse(clean.contains("content://"))
        assertFalse(clean.contains("user@example.com"))
        assertTrue(clean.contains("https://cdn.example.com/[redacted]"))
    }

    @Test
    fun diagnosticJsonHasCountsAndNoSecretsOrTitles() {
        val json = SettingsHealthLogic.diagnosticJson(
            request = HealthDiagnosticsRequest(
                appVersion = "1.3.0",
                androidRelease = "14",
                androidSdk = 34,
                abis = listOf("arm64-v8a"),
                platform = HealthPlatformSnapshot(
                    storageWritable = true,
                    destinationLabel = "Private Folder",
                    networkAvailable = true,
                ),
                cookies = HealthCookieSummary(total = 2, needsAttention = 1),
            ),
            generatedAtMillis = now,
            engineVersion = "2026.01.01",
            engineState = EngineState.READY,
            tools = mapOf("ffmpeg" to true, "aria2c" to false),
            queueTasks = listOf(task("a", TaskStatus.INTERRUPTED)),
            runningCount = 0,
            historyCount = 5,
            projection = StorageProjection(
                totals = StorageTotals(downloadedBytes = 100, missingCount = 1),
                missingIds = listOf("gone"),
            ),
            recentLogs = listOf("failed https://example.com/watch?v=secret123"),
        )
        assertTrue(json.contains("\"appVersion\": \"1.3.0\""))
        assertTrue(json.contains("\"stuck\": 1"))
        assertTrue(json.contains("\"missing\": 1"))
        assertFalse(json.contains("Private Folder"))
        assertFalse(json.contains("Title a"))
        assertFalse(json.contains("secret123"))
    }
}

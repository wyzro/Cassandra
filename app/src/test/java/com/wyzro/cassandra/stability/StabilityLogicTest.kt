package com.wyzro.cassandra.stability

import com.wyzro.cassandra.core.domain.CrashReport
import com.wyzro.cassandra.core.domain.CrashReportLogic
import com.wyzro.cassandra.core.domain.SelfTestInputs
import com.wyzro.cassandra.core.domain.SelfTestLogic
import com.wyzro.cassandra.core.domain.SelfTestStatus
import com.wyzro.cassandra.core.domain.WatchdogActionKind
import com.wyzro.cassandra.core.domain.WatchdogLogic
import com.wyzro.cassandra.core.domain.WatchdogReason
import com.wyzro.cassandra.core.domain.WatchdogTask
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.feature.settings.HealthCheckId
import com.wyzro.cassandra.feature.settings.HealthCookieSummary
import com.wyzro.cassandra.feature.settings.HealthDiagnosticsRequest
import com.wyzro.cassandra.feature.settings.HealthInputs
import com.wyzro.cassandra.feature.settings.HealthPlatformSnapshot
import com.wyzro.cassandra.feature.settings.HealthStatus
import com.wyzro.cassandra.feature.settings.SettingsHealthLogic
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StabilityLogicTest {
    private val now = 1_700_000_000_000L

    @Test
    fun crashReportRedactsAndBounds() {
        val error = IllegalStateException(
            "failed https://cdn.example.com/video.mp4?token=fake-token-value " +
                "Authorization: Bearer fake-bearer-value " +
                "at /storage/emulated/0/Download/video.mp4 for user@example.com " +
                "x".repeat(2_000),
            RuntimeException("cause password=fake-password-value"),
        )
        val report = CrashReportLogic.fromThrowable(error, now, "1.4.4", "main")
        assertEquals(now, report.atMillis)
        assertEquals("java.lang.IllegalStateException", report.exceptionClass)
        assertTrue(report.message.length <= CrashReportLogic.MAX_MESSAGE_LENGTH)
        assertFalse(report.message.contains("fake-token-value"))
        assertFalse(report.message.contains("fake-bearer-value"))
        assertFalse(report.message.contains("/storage/"))
        assertFalse(report.message.contains("user@example.com"))
        assertTrue(report.frames.size <= CrashReportLogic.MAX_FRAMES)
        assertEquals(1, report.causes.size)
        assertFalse(report.causes.single().contains("fake-password-value"))

        val formatted = CrashReportLogic.format(report)
        assertTrue(formatted.length <= CrashReportLogic.MAX_REPORT_LENGTH)
        assertEquals(report, CrashReportLogic.parse(formatted))
        // Re-sanitizing a stored report must not mangle its markers.
        val reparsed = CrashReportLogic.parse(formatted)!!
        assertEquals(report, CrashReportLogic.parse(CrashReportLogic.format(reparsed)))
    }

    @Test
    fun crashReportParseRejectsGarbageAndResanitizes() {
        assertNull(CrashReportLogic.parse(""))
        assertNull(CrashReportLogic.parse("not a report"))
        assertNull(CrashReportLogic.parse("atMillis=0\nexceptionClass=java.lang.Exception"))
        val parsed = CrashReportLogic.parse(
            "atMillis=$now\n" +
                "exceptionClass=java.lang.Exception\n" +
                "message=see https://example.com/watch?v=fake-value\n" +
                "frame=" + "f".repeat(500) + "\n",
        )
        assertNotNull(parsed)
        assertFalse(parsed!!.message.contains("fake-value"))
        assertTrue(parsed.frames.single().length <= 200)
    }

    private fun watchdogTask(
        id: String,
        status: TaskStatus,
        updatedAtMillis: Long = now,
        phase: DownloadPhase = DownloadPhase.DOWNLOADING,
        attemptCount: Int = 0,
        incognito: Boolean = false,
    ) = WatchdogTask(
        id = id,
        status = status,
        phase = phase,
        updatedAtMillis = updatedAtMillis,
        attemptCount = attemptCount,
        incognito = incognito,
    )

    @Test
    fun watchdogRequeuesInterruptedWithinBudgetOnly() {
        val actions = WatchdogLogic.decide(
            tasks = listOf(
                watchdogTask("interrupted", TaskStatus.INTERRUPTED),
                watchdogTask(
                    "exhausted",
                    TaskStatus.INTERRUPTED,
                    attemptCount = WatchdogLogic.MAX_ATTEMPTS,
                ),
                watchdogTask("incognito", TaskStatus.INTERRUPTED, incognito = true),
                watchdogTask("queued", TaskStatus.QUEUED, updatedAtMillis = 0),
                watchdogTask("paused", TaskStatus.PAUSED, updatedAtMillis = 0),
            ),
            liveTaskIds = emptySet(),
            nowMillis = now,
        ).associateBy { it.taskId }
        assertEquals(WatchdogActionKind.REQUEUE, actions.getValue("interrupted").kind)
        assertEquals(WatchdogReason.INTERRUPTED, actions.getValue("interrupted").reason)
        assertEquals(WatchdogActionKind.PAUSE, actions.getValue("exhausted").kind)
        assertEquals(WatchdogReason.ATTEMPT_BUDGET, actions.getValue("exhausted").reason)
        assertFalse(actions.containsKey("incognito"))
        assertFalse(actions.containsKey("queued"))
        assertFalse(actions.containsKey("paused"))
    }

    @Test
    fun watchdogSettlesOrphanedAndPausesStaleLive() {
        val stale = now - WatchdogLogic.STALE_AFTER_MILLIS - 1
        val actions = WatchdogLogic.decide(
            tasks = listOf(
                watchdogTask("orphan", TaskStatus.RUNNING, updatedAtMillis = stale),
                watchdogTask("live", TaskStatus.RUNNING, updatedAtMillis = stale),
                watchdogTask("fresh", TaskStatus.RUNNING, updatedAtMillis = now),
                watchdogTask("probing", TaskStatus.PROBING, updatedAtMillis = stale),
            ),
            liveTaskIds = setOf("live", "fresh"),
            nowMillis = now,
        ).associateBy { it.taskId }
        assertEquals(WatchdogActionKind.REQUEUE, actions.getValue("orphan").kind)
        assertTrue(actions.getValue("orphan").settleFirst)
        assertEquals(WatchdogActionKind.PAUSE, actions.getValue("live").kind)
        assertEquals(WatchdogReason.STALE_LIVE, actions.getValue("live").reason)
        assertFalse(actions.getValue("live").settleFirst)
        assertFalse(actions.containsKey("fresh"))
        assertEquals(WatchdogActionKind.REQUEUE, actions.getValue("probing").kind)
    }

    @Test
    fun watchdogGivesPostProcessingALongerWindow() {
        val staleForDownload = now - WatchdogLogic.STALE_AFTER_MILLIS - 1
        val merging = watchdogTask(
            "merging",
            TaskStatus.RUNNING,
            updatedAtMillis = staleForDownload,
            phase = DownloadPhase.MERGING,
        )
        assertTrue(
            WatchdogLogic.decide(listOf(merging), setOf("merging"), now).isEmpty(),
        )
        val veryStale = merging.copy(
            updatedAtMillis = now -
                WatchdogLogic.POST_PROCESSING_STALE_AFTER_MILLIS - 1,
        )
        val actions = WatchdogLogic.decide(listOf(veryStale), setOf("merging"), now)
        assertEquals(WatchdogActionKind.PAUSE, actions.single().kind)
    }

    @Test
    fun watchdogNeverResurrectsACancel() {
        val stale = now - WatchdogLogic.STALE_AFTER_MILLIS - 1
        val orphanCancel = watchdogTask(
            "canceling",
            TaskStatus.CANCELING,
            updatedAtMillis = stale,
        )
        val action = WatchdogLogic.decide(
            listOf(orphanCancel),
            liveTaskIds = emptySet(),
            nowMillis = now,
        ).single()
        assertEquals(WatchdogActionKind.PAUSE, action.kind)
        assertTrue(action.settleFirst)
        // A live cancel is left to finish.
        assertTrue(
            WatchdogLogic.decide(listOf(orphanCancel), setOf("canceling"), now)
                .isEmpty(),
        )
    }

    @Test
    fun watchdogActionsAreBoundedOldestFirst() {
        val tasks = (1..20).map { index ->
            watchdogTask(
                "task-$index",
                TaskStatus.INTERRUPTED,
                updatedAtMillis = now - index * 1_000L,
            )
        }
        val actions = WatchdogLogic.decide(tasks, emptySet(), now)
        assertEquals(WatchdogLogic.MAX_ACTIONS, actions.size)
        assertEquals("task-20", actions.first().taskId)
        assertEquals(20, WatchdogLogic.stuckCount(tasks, emptySet(), now))
    }

    private fun selfTestInputs(
        engineVersion: String = "2026.01.01",
        ffmpegAvailable: Boolean? = true,
        aria2cAvailable: Boolean? = true,
        databaseReadable: Boolean = true,
        storageWritable: Boolean = true,
        stuckCount: Int = 0,
        crashPresent: Boolean = false,
    ) = SelfTestInputs(
        engineVersion = engineVersion,
        ffmpegAvailable = ffmpegAvailable,
        aria2cAvailable = aria2cAvailable,
        databaseReadable = databaseReadable,
        storageWritable = storageWritable,
        stuckCount = stuckCount,
        crashPresent = crashPresent,
    )

    @Test
    fun selfTestPassWarningAndFailure() {
        assertEquals(
            SelfTestStatus.PASS,
            SelfTestLogic.evaluate(selfTestInputs(), now).status,
        )
        val warning = SelfTestLogic.evaluate(
            selfTestInputs(aria2cAvailable = false, stuckCount = 2, crashPresent = true),
            now,
        )
        assertEquals(SelfTestStatus.WARNING, warning.status)
        assertEquals(listOf("aria2c", "queue", "crash"), warning.problemCodes)
        assertEquals(
            SelfTestStatus.FAILED,
            SelfTestLogic.evaluate(selfTestInputs(ffmpegAvailable = false), now).status,
        )
        assertEquals(
            SelfTestStatus.FAILED,
            SelfTestLogic.evaluate(selfTestInputs(engineVersion = ""), now).status,
        )
        assertEquals(
            SelfTestStatus.FAILED,
            SelfTestLogic.evaluate(selfTestInputs(databaseReadable = false), now).status,
        )
        assertEquals(
            SelfTestStatus.WARNING,
            SelfTestLogic.evaluate(selfTestInputs(ffmpegAvailable = null), now).status,
        )
    }

    @Test
    fun selfTestRecordRoundTripsAndGoesStale() {
        val record = SelfTestLogic.evaluate(
            selfTestInputs(stuckCount = 1),
            now,
        )
        assertEquals(record, SelfTestLogic.parse(SelfTestLogic.format(record)))
        assertNull(SelfTestLogic.parse("garbage"))
        assertFalse(SelfTestLogic.isStale(record, now + 1_000))
        assertTrue(
            SelfTestLogic.isStale(
                record,
                now + SelfTestLogic.STALE_AFTER_MILLIS + 1,
            ),
        )
    }

    @Test
    fun healthSurfacesCrashAndSelfTest() {
        val crash = CrashReport(
            atMillis = now - 1_000,
            appVersion = "1.4.4",
            exceptionClass = "java.lang.IllegalStateException",
            message = "boom",
        )
        val selfTest = SelfTestLogic.evaluate(
            selfTestInputs(aria2cAvailable = false),
            now - 2_000,
        )
        val results = SettingsHealthLogic.evaluate(
            HealthInputs(
                engineVersion = "2026.01.01",
                engineState = EngineState.READY,
                tools = mapOf("ffmpeg" to true, "aria2c" to true),
                platform = HealthPlatformSnapshot(
                    storageWritable = true,
                    networkAvailable = true,
                ),
                cookies = HealthCookieSummary(),
                queueTasks = emptyList(),
                runningCount = 0,
                nowMillis = now,
                crashReport = crash,
                selfTest = selfTest,
            ),
        ).associateBy { it.id }
        assertEquals(HealthStatus.WARNING, results.getValue(HealthCheckId.CRASH).status)
        assertEquals(
            "IllegalStateException",
            results.getValue(HealthCheckId.CRASH).detail,
        )
        assertEquals(
            HealthStatus.WARNING,
            results.getValue(HealthCheckId.SELF_TEST).status,
        )
        assertEquals("aria2c", results.getValue(HealthCheckId.SELF_TEST).detail)

        val clean = SettingsHealthLogic.evaluate(
            HealthInputs(
                engineVersion = "2026.01.01",
                engineState = EngineState.READY,
                tools = mapOf("ffmpeg" to true, "aria2c" to true),
                platform = HealthPlatformSnapshot(
                    storageWritable = true,
                    networkAvailable = true,
                ),
                cookies = HealthCookieSummary(),
                queueTasks = emptyList(),
                runningCount = 0,
                nowMillis = now,
            ),
        ).associateBy { it.id }
        assertEquals(HealthStatus.OK, clean.getValue(HealthCheckId.CRASH).status)
        assertEquals(
            HealthStatus.UNKNOWN,
            clean.getValue(HealthCheckId.SELF_TEST).status,
        )
    }

    @Test
    fun diagnosticsIncludeCrashAndSelfTestWithoutSecrets() {
        val crash = CrashReportLogic.fromThrowable(
            IllegalStateException("boom token=fake-token-value"),
            now,
            "1.4.4",
            "main",
        )
        val json = SettingsHealthLogic.diagnosticJson(
            request = HealthDiagnosticsRequest(
                appVersion = "1.4.4",
                androidRelease = "14",
                androidSdk = 34,
                abis = listOf("arm64-v8a"),
                platform = HealthPlatformSnapshot(storageWritable = true),
                cookies = HealthCookieSummary(),
            ),
            generatedAtMillis = now,
            engineVersion = "2026.01.01",
            engineState = EngineState.READY,
            tools = mapOf("ffmpeg" to true),
            queueTasks = emptyList(),
            runningCount = 0,
            historyCount = 0,
            projection = StorageProjection(),
            recentLogs = emptyList(),
            crashReport = crash,
            selfTest = SelfTestLogic.evaluate(selfTestInputs(), now),
        )
        assertTrue(json.contains("\"lastCrash\""))
        assertTrue(json.contains("\"lastSelfTest\""))
        assertFalse(json.contains("fake-token-value"))
    }

    @Test
    fun stabilityFilesRoundTripAndClear() = runTest {
        val directory = Files.createTempDirectory("stability-test").toFile()
        try {
            val files = StabilityFiles(File(directory, "stability"))
            assertNull(files.latestCrash())
            assertNull(files.latestSelfTest())
            assertFalse(files.hasCrashReport())

            val crash = CrashReportLogic.fromThrowable(
                IllegalStateException("boom"),
                now,
                "1.4.4",
                "main",
            )
            files.writeCrash(crash)
            assertTrue(files.hasCrashReport())
            assertEquals(crash, files.latestCrash())

            val record = SelfTestLogic.evaluate(selfTestInputs(), now)
            files.writeSelfTest(record)
            assertEquals(record, files.latestSelfTest())

            files.clearCrash()
            assertNull(files.latestCrash())
            assertFalse(files.hasCrashReport())
            // Clearing the crash leaves the self-test record alone.
            assertEquals(record, files.latestSelfTest())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun watchdogHonorsSleepAndWaitAllowance() {
        val sleeping = watchdogTask(
            "sleeping",
            TaskStatus.RUNNING,
            updatedAtMillis = now - WatchdogLogic.STALE_AFTER_MILLIS - 1,
        ).copy(silentAllowanceMillis = 60 * 60 * 1000L)
        assertTrue(
            WatchdogLogic.decide(listOf(sleeping), setOf("sleeping"), now)
                .isEmpty(),
        )
        val overslept = sleeping.copy(
            updatedAtMillis = now - 2 * 60 * 60 * 1000L,
        )
        assertEquals(
            WatchdogActionKind.PAUSE,
            WatchdogLogic.decide(listOf(overslept), setOf("sleeping"), now)
                .single().kind,
        )
    }

    @Test
    fun crashSanitizerDropsUrlHost() {
        val report = CrashReportLogic.fromThrowable(
            IllegalStateException(
                "failed https://private-cdn.example.com/v.mp4?sig=x " +
                    "and cdn.example.com/other.mp4",
            ),
            now,
            "1.5.0",
            "main",
        )
        assertFalse(report.message.contains("private-cdn"))
        assertFalse(report.message.contains("example.com"))
    }

}

package com.wyzro.cassandra.feature

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.R
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.engine.TaskProgressReporter
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.quickDownloadOptions
import com.wyzro.cassandra.quickDownloadUrls
import com.wyzro.cassandra.sharedTextFrom
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StateHandlingTest {
    private lateinit var database: CassandraDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CassandraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun settings() = AppSettings(
        destinationUri = "content://default",
        videoDestinationUri = "content://video",
        audioDestinationUri = "content://audio",
        incognito = true,
        captionFirst = true,
        autoWifiForHeavy = true,
        heavyThresholdMb = 10,
    )

    @Test
    fun quickAndHomeUrlPlansAreIdentical() {
        val options = DownloadOptions(mode = DownloadMode.AUDIO, audioFormat = "mp3")
        val urls = listOf("https://example.test/watch?v=1")
        val home = EnqueueDownloads.planUrls(settings(), urls, options, meteredNetwork = true)
        val quick = EnqueueDownloads.planUrls(
            settings(),
            urls,
            options,
            meteredNetwork = true,
            titleFallback = { "shared text" },
        )
        assertEquals(home.specs, quick.specs)
        assertEquals(true, home.wifiOnly)
        val spec = home.specs.single()
        assertEquals("content://audio", spec.destinationUri)
        assertTrue(spec.incognito)
        assertTrue(spec.options.writeSubtitles)
        assertTrue(spec.options.writeAutoSubtitles)
        assertTrue(spec.options.embedSubtitles)
    }

    @Test
    fun metadataPlanAppliesCaptionDestinationAndHeavyWifi() {
        val metadata = MediaMetadata(
            id = "abc",
            title = "Video",
            webpageUrl = "https://example.test/watch?v=abc",
            extractor = "example",
            formats = listOf(
                MediaFormat(
                    formatId = "1",
                    height = 1080,
                    videoCodec = "avc1",
                    audioCodec = "mp4a",
                    fileSizeBytes = 50L * 1024 * 1024,
                ),
            ),
        )
        val plan = EnqueueDownloads.planMetadata(
            settings = settings(),
            url = metadata.webpageUrl,
            metadata = metadata,
            selectedEntries = emptyList(),
            options = DownloadOptions(preset = QualityPreset.BEST),
        )
        assertEquals(true, plan.wifiOnly)
        assertEquals("content://video", plan.specs.single().destinationUri)
        assertTrue(plan.specs.single().options.embedSubtitles)
        assertTrue(plan.specs.single().incognito)

        val light = EnqueueDownloads.planMetadata(
            settings = settings().copy(captionFirst = false),
            url = metadata.webpageUrl,
            metadata = metadata.copy(
                formats = listOf(
                    MediaFormat(
                        formatId = "1",
                        height = 360,
                        videoCodec = "avc1",
                        audioCodec = "mp4a",
                        fileSizeBytes = 1024,
                    ),
                ),
            ),
            selectedEntries = emptyList(),
            options = DownloadOptions(),
        )
        assertEquals(null, light.wifiOnly)
        assertFalse(light.specs.single().options.writeSubtitles)
    }

    @Test
    fun submitGateRejectsDoubleSubmitUntilReleased() {
        val gate = SubmitGate()
        assertTrue(gate.tryBegin("share-1"))
        assertFalse(gate.tryBegin("share-1"))
        assertFalse(gate.tryBegin("share-2"))
        gate.finish("share-2")
        assertTrue(gate.isActive("share-1"))
        gate.finish("share-1")
        assertTrue(gate.tryBegin("share-1"))
    }

    @Test
    fun templateApplyUsesFullOptionsJsonAndArguments() {
        val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val templateOptions = DownloadOptions(
            mode = DownloadMode.AUDIO,
            audioFormat = "flac",
            preset = QualityPreset.P720,
            writeSubtitles = true,
        )
        val template = TemplateUi(
            id = "t1",
            name = "Template",
            arguments = "--write-description",
            options = templateOptions,
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        val applied = DownloadOptions(mode = DownloadMode.VIDEO).applyTemplate(template)
        assertEquals(DownloadMode.AUDIO, applied.mode)
        assertEquals("flac", applied.audioFormat)
        assertEquals(QualityPreset.P720, applied.preset)
        assertTrue(applied.writeSubtitles)
        assertEquals("--write-description", applied.customArguments)

        val argumentsOnly = template.copy(options = null)
        val kept = DownloadOptions(mode = DownloadMode.VIDEO, audioFormat = "opus")
            .applyTemplate(argumentsOnly)
        assertEquals(DownloadMode.VIDEO, kept.mode)
        assertEquals("opus", kept.audioFormat)
        assertEquals("--write-description", kept.customArguments)
    }

    @Test
    fun oneShotEventsDeliverIdenticalMessagesTwice() = runTest {
        val events = OneShotEvents<UiMessage>()
        val received = async {
            withTimeout(5_000) { events.flow.take(2).toList() }
        }
        events.emit(UiMessage.Resource(R.string.msg_added_to_queue))
        events.emit(UiMessage.Resource(R.string.msg_added_to_queue))
        assertEquals(2, received.await().size)
    }

    @Test
    fun processRegistryCancelsEveryStageAndGuardsStaleRuns() {
        val registry = ProcessRegistry("probe")
        val first = registry.begin(stageCount = 3)
        assertEquals(3, first.processIds.toSet().size)
        assertEquals(first.processIds, registry.registeredIds())
        assertTrue(registry.isCurrent(first))

        val canceled = mutableListOf<String>()
        registry.cancelAll { canceled += it }
        assertEquals(first.processIds, canceled)
        assertFalse(registry.isCurrent(first))
        assertTrue(registry.registeredIds().isEmpty())

        val second = registry.begin(stageCount = 2)
        registry.finish(first)
        assertEquals(second.processIds, registry.registeredIds())
        assertTrue(registry.isCurrent(second))
        registry.finish(second)
        assertTrue(registry.registeredIds().isEmpty())
    }

    @Test
    fun logReporterBatchesBoundedLines() = runTest {
        val batches = mutableListOf<List<String>>()
        val reporter = TaskProgressReporter(
            applyProgress = {},
            applyLogs = { batches += it },
            clock = { testScheduler.currentTime },
            logBatchWindowMillis = 10,
        )
        reporter.start(this)
        repeat(120) { reporter.onLog("line $it") }
        reporter.closeAndJoin()
        assertEquals(120, batches.sumOf { it.size })
        assertTrue(batches.all { it.size <= TaskProgressReporter.LOG_BATCH_SIZE })
        assertTrue(batches.size < 120)
    }

    private fun task(id: String, status: String, updated: Long = 1) = DownloadTaskEntity(
        id = id,
        url = "https://example.test/$id",
        title = "Video $id",
        specJson = "{\"large\":\"spec\"}",
        specHash = id,
        status = status,
        phase = "QUEUED",
        incognito = status == "COMPLETED" && id == "incognito-done",
        createdAtMillis = updated,
        updatedAtMillis = updated,
        sortOrder = updated,
    )

    @Test
    fun projectionQueriesAndActiveCount() = runTest {
        listOf(
            task("queued", "QUEUED", 1),
            task("running", "RUNNING", 2),
            task("scheduled", "SCHEDULED", 3),
            task("paused", "PAUSED", 4),
            task("done", "COMPLETED", 5),
            task("incognito-done", "COMPLETED", 6),
            task("failed", "FAILED", 7),
        ).forEach { database.downloadTasks().insert(it) }

        assertEquals(3, database.downloadTasks().observeActiveCount().first())
        assertEquals(
            setOf("queued", "running", "scheduled", "paused"),
            database.downloadTasks().observeQueueSummaries().first().map { it.id }.toSet(),
        )
        assertEquals(
            setOf("done", "failed"),
            database.downloadTasks().observeHistorySummaries().first().map { it.id }.toSet(),
        )
        val notification = database.downloadTasks().getNotificationState()
        assertEquals(3, notification.shownCount)
        assertEquals(2, notification.activeCount)
        assertEquals(1, notification.queuedCount)
        assertEquals(1, notification.pausedCount)
        assertEquals("running", notification.primaryId)
        assertEquals(
            setOf("queued", "running", "scheduled", "paused"),
            database.downloadTasks().getProtectedTaskIds().toSet(),
        )
        assertEquals(
            listOf("queued", "scheduled", "paused"),
            database.downloadTasks().getReorderCandidates().map { it.id },
        )
    }

    @Test
    fun historyIncludesSocialAndUnidentifiedCompletedTasks() = runTest {
        listOf(
            task("tiktok-done", "COMPLETED", 1).copy(
                extractor = "TikTok",
                mediaId = "t1",
            ),
            task("instagram-done", "COMPLETED", 2).copy(
                extractor = "Instagram",
                mediaId = "i1",
            ),
            task("unidentified-done", "COMPLETED", 3),
            task("incognito-done", "COMPLETED", 4),
        ).forEach { database.downloadTasks().insert(it) }

        assertEquals(
            setOf("tiktok-done", "instagram-done", "unidentified-done"),
            database.downloadTasks().observeHistorySummaries().first()
                .map { it.id }.toSet(),
        )
        val counts = database.downloadTasks().observeTaskListCounts().first()
        assertEquals(3, counts.history)
        assertEquals(3, counts.completed)
        // Recent on Home follows the same rule: finished incognito
        // work does not linger as an untitled placeholder.
        assertEquals(
            setOf("tiktok-done", "instagram-done", "unidentified-done"),
            database.downloadTasks().observeRecentSummaries().first()
                .map { it.id }.toSet(),
        )
    }

    @Test
    fun cappedQueueAndAggregatesKeepExactCounts() = runTest {
        database.downloadTasks().insertAll(
            (0 until 1005).map { index ->
                task("queued-%04d".format(index), "QUEUED", index.toLong())
            },
        )
        database.downloadTasks().insert(
            task("running", "RUNNING", 2000).copy(
                downloadedBytes = 250,
                totalBytes = 1000,
                speedBytesPerSecond = 2048,
                etaSeconds = 65,
            ),
        )
        database.downloadTasks().insert(
            task("paused", "PAUSED", 2001).copy(
                downloadedBytes = 10,
                totalBytes = 100,
            ),
        )
        database.downloadTasks().insert(
            task("done-a", "COMPLETED", 2002).copy(
                extractor = "TikTok",
                mediaId = "t1",
                outputSizeBytes = 500,
                completedAtMillis = 10,
            ),
        )
        database.downloadTasks().insert(
            task("done-b", "COMPLETED", 2003).copy(
                extractor = "TikTok",
                mediaId = "t1",
                outputSizeBytes = 300,
                completedAtMillis = 20,
            ),
        )
        database.downloadTasks().insert(
            task("done-unique", "COMPLETED", 2004).copy(
                extractor = "youtube",
                mediaId = "y1",
                outputSizeBytes = 200,
                completedAtMillis = 30,
            ),
        )
        database.downloadTasks().insert(task("failed", "FAILED", 2005))

        assertEquals(
            1000,
            database.downloadTasks().observeQueueSummaries().first().size,
        )
        assertEquals(
            3,
            database.downloadTasks().observeActiveQueueSummaries().first().size,
        )
        val counts = database.downloadTasks().observeTaskListCounts().first()
        assertEquals(1007, counts.queue)
        assertEquals(4, counts.history)
        assertEquals(3, counts.completed)
        assertEquals(1, counts.failed)

        val notification = database.downloadTasks().getNotificationState()
        assertEquals(1007, notification.shownCount)
        assertEquals(1006, notification.activeCount)
        assertEquals(1005, notification.queuedCount)
        assertEquals(1, notification.pausedCount)
        assertEquals("running", notification.primaryId)
        assertEquals(260L, notification.runningDownloadedBytes)
        assertEquals(1100L, notification.runningTotalBytes)

        val totals = database.downloadTasks().observeStorageTotals().first()
        assertEquals(1000L, totals.downloadedBytes)
        assertEquals(840L, totals.queuedEstimateBytes)
        assertEquals(
            listOf("done-a", "done-b"),
            database.downloadTasks().observeDuplicateCandidates().first()
                .map { it.id },
        )
        assertEquals(
            listOf("failed"),
            database.downloadTasks().observeFailedTaskIds().first(),
        )
        assertEquals(
            listOf("done-a", "done-b", "done-unique"),
            database.downloadTasks().observeCompletedStorageRows().first()
                .map { it.id },
        )
    }

    @Test
    fun duplicateCandidatesMatchCaseAndSkipMissingSiblings() = runTest {
        val dao = database.downloadTasks()
        dao.insert(
            task("pair-a", "COMPLETED", 1).copy(extractor = "YouTube", mediaId = "v1"),
        )
        dao.insert(
            task("pair-b", "COMPLETED", 2).copy(extractor = "youtube", mediaId = "v1"),
        )
        dao.insert(task("unidentified", "COMPLETED", 3))
        dao.insert(
            task("lonely", "COMPLETED", 4).copy(extractor = "vimeo", mediaId = "v2"),
        )
        dao.insert(
            task("missing-sibling", "COMPLETED", 5).copy(
                extractor = "vimeo",
                mediaId = "v3",
            ),
        )
        dao.insert(
            task("missing", "COMPLETED", 6).copy(
                extractor = "vimeo",
                mediaId = "v3",
                outputMissing = true,
            ),
        )
        dao.insert(
            task("failed-sibling", "COMPLETED", 7).copy(
                extractor = "vimeo",
                mediaId = "v4",
            ),
        )
        dao.insert(
            task("failed", "FAILED", 8).copy(extractor = "vimeo", mediaId = "v4"),
        )
        dao.insert(
            task("no-extractor", "COMPLETED", 9).copy(mediaId = "v1"),
        )
        dao.insert(
            task("no-media", "COMPLETED", 10).copy(extractor = "youtube"),
        )
        dao.insert(
            task("media-case", "COMPLETED", 11).copy(
                extractor = "youtube",
                mediaId = "V1",
            ),
        )
        dao.insert(
            task("pair-c", "COMPLETED", 12).copy(extractor = "YOUTUBE", mediaId = "v1"),
        )

        assertEquals(
            listOf("pair-a", "pair-b", "unidentified", "no-extractor", "no-media", "pair-c"),
            dao.observeDuplicateCandidates().first().map { it.id },
        )
    }

    @Test
    fun logCapTrimsToNewestRows() = runTest {
        database.downloadTasks().insert(task("logged", "RUNNING"))
        val logs = (1..30).map { index ->
            TaskLogEntity(
                taskId = "logged",
                level = "engine",
                message = "line $index",
                createdAtMillis = index.toLong(),
            )
        }
        database.taskLogs().insertAll(logs)
        assertEquals(30, database.taskLogs().countForTask("logged"))
        database.taskLogs().trimForTask("logged", limit = 10)
        val remaining = database.taskLogs().getForTask("logged")
        assertEquals(10, remaining.size)
        assertEquals("line 21", remaining.first().message)
        assertEquals("line 30", remaining.last().message)
        assertEquals(10, database.taskLogs().observeForTask("logged").first().size)
    }

    @Test
    fun sharedTextPrefersProcessTextThenTextSubjectData() {
        assertEquals(
            "process",
            sharedTextFrom(" process ", "text", "subject", "data"),
        )
        assertEquals("text", sharedTextFrom(" ", "text", "subject", "data"))
        assertEquals("subject", sharedTextFrom(null, "", "subject", "data"))
        assertEquals(
            "https://a.example/watch",
            sharedTextFrom(null, null, null, "https://a.example/watch"),
        )
        assertEquals("", sharedTextFrom(null, " ", "", null))
    }

    @Test
    fun urlsAreExtractedFromSharedText() {
        assertEquals(
            listOf("https://a.example/watch?v=1"),
            quickDownloadUrls("watch this https://a.example/watch?v=1 now"),
        )
        assertEquals(
            listOf(
                "https://a.example/1",
                "https://b.example/2",
            ),
            quickDownloadUrls("https://a.example/1 and https://b.example/2"),
        )
    }

    @Test
    fun plainTextBecomesSearchAndBlankStaysEmpty() {
        assertEquals(
            listOf("ytsearch5:lofi beats"),
            quickDownloadUrls("lofi beats"),
        )
        assertEquals(
            listOf("ytsearch10:cats"),
            quickDownloadUrls("ytsearch10:cats"),
        )
        assertTrue(quickDownloadUrls("   ").isEmpty())
        assertTrue(quickDownloadUrls("").isEmpty())
    }

    @Test
    fun savedPresetAppliesOverDefaultsAndClearsFormatSelector() {
        val defaults = DownloadOptions(formatSelector = "best[height<=720]")
        val capped = quickDownloadOptions(defaults, "P720")
        assertEquals(QualityPreset.P720, capped.preset)
        assertEquals("", capped.formatSelector)

        val fallback = quickDownloadOptions(defaults, "not-a-preset")
        assertEquals(QualityPreset.BEST, fallback.preset)
        assertEquals("", fallback.formatSelector)
    }

    // Shared social links enqueue as ordinary history-bound tasks:
    // incognito follows the setting only, never the source site.
    @Test
    fun socialSharePlanKeepsHistoryFlags() {
        val urls = quickDownloadUrls(
            "watch https://www.tiktok.com/@user/video/7300 and " +
                "https://www.instagram.com/reel/abc/",
        )
        val plan = EnqueueDownloads.planUrls(
            settings = AppSettings(),
            urls = urls,
            options = DownloadOptions(),
            meteredNetwork = false,
        )
        assertEquals(2, plan.specs.size)
        assertTrue(plan.specs.none { it.incognito })
        assertEquals(
            listOf("tiktok.com", "instagram.com"),
            plan.specs.map { it.title },
        )

        val incognitoPlan = EnqueueDownloads.planUrls(
            settings = AppSettings(incognito = true),
            urls = urls,
            options = DownloadOptions(),
            meteredNetwork = false,
        )
        assertTrue(incognitoPlan.specs.all { it.incognito })
    }
}

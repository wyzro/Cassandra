package com.wyzro.cassandra

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.engine.TaskProgressReporter
import com.wyzro.cassandra.core.model.DownloadMode
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.MediaFormat
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.QualityPreset
import com.wyzro.cassandra.core.security.AesGcmSecretCipher
import com.wyzro.cassandra.core.model.SecretProtection
import com.wyzro.cassandra.core.model.SecretProtector
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.feature.EnqueueDownloads
import com.wyzro.cassandra.feature.OneShotEvents
import com.wyzro.cassandra.feature.ProcessRegistry
import com.wyzro.cassandra.feature.SubmitGate
import com.wyzro.cassandra.feature.UiMessage
import com.wyzro.cassandra.feature.applyTemplate
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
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
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StateHandlingTest {
    private lateinit var database: CassandraDatabase

    private lateinit var secretVault: SecretVault
    private var previousProtector: SecretProtector? = null

    @Before
    fun setUp() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        secretVault = SecretVault(AesGcmSecretCipher { key })
        previousProtector = SecretProtection.protector
        SecretProtection.protector = secretVault
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, CassandraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
        SecretProtection.protector = previousProtector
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
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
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
    fun oneShotEventsDeliverIdenticalMessagesTwice() = runBlocking {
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
    fun logReporterBatchesBoundedLines() = runBlocking {
        val batches = mutableListOf<List<String>>()
        val reporter = TaskProgressReporter(
            applyProgress = {},
            applyLogs = { batches += it },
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
    fun projectionQueriesAndActiveCount() = runBlocking {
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
        assertEquals(
            setOf("queued", "running", "paused"),
            database.downloadTasks().getNotificationSummaries().map { it.id }.toSet(),
        )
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
    fun logCapTrimsToNewestRows() = runBlocking {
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
}

package com.wyzro.cassandra.fakes

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.wyzro.cassandra.core.domain.AppUpdateGateway
import com.wyzro.cassandra.core.domain.BackupFileStore
import com.wyzro.cassandra.core.domain.CookieRepository
import com.wyzro.cassandra.core.domain.DownloadGateway
import com.wyzro.cassandra.core.domain.EngineGateway
import com.wyzro.cassandra.core.domain.ObservedSourceRepository
import com.wyzro.cassandra.core.domain.PlatformActions
import com.wyzro.cassandra.core.domain.SettingsRepository
import com.wyzro.cassandra.core.domain.TaskRepository
import com.wyzro.cassandra.core.domain.TemplateRepository
import com.wyzro.cassandra.core.domain.TemporaryFileCleaner
import com.wyzro.cassandra.core.engine.EngineGateway as BlockingEngineGateway
import com.wyzro.cassandra.core.engine.GatewayResponse
import com.wyzro.cassandra.core.engine.ThumbnailFrameExtractor
import com.wyzro.cassandra.core.model.AppUpdateChannel
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.CookieRecord
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineCanceledException
import com.wyzro.cassandra.core.model.EngineFreshnessResult
import com.wyzro.cassandra.core.model.EngineFreshnessStatus
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.core.model.ObservedSourceUi
import com.wyzro.cassandra.core.model.PotPingResult
import com.wyzro.cassandra.core.model.PotProviderInjection
import com.wyzro.cassandra.core.model.SecretProtector
import com.wyzro.cassandra.core.model.StorageCompletedRow
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.StorageTotals
import com.wyzro.cassandra.core.model.TaskDetailUi
import com.wyzro.cassandra.core.model.TaskListCounts
import com.wyzro.cassandra.core.model.TaskLogUi
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.model.TemplateUi
import com.wyzro.cassandra.core.model.UpdateChannel
import com.wyzro.cassandra.core.model.UpdateInfo
import com.wyzro.cassandra.core.model.secretProtectionModule
import com.wyzro.cassandra.core.security.AesGcmSecretCipher
import com.wyzro.cassandra.core.security.SecretVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.feature.MessageSink
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.serialization.json.Json

/** A vault backed by a fresh in-memory key, for tests that store secrets. */
fun testSecretVault(): SecretVault {
    val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    return SecretVault(AesGcmSecretCipher { key })
}

/**
 * The application JSON configuration. Pass a protector when the test reads
 * or writes secret-bearing models; without one, secret fields fail closed
 * exactly as they do in production code that has no protector installed.
 */
fun testJson(protector: SecretProtector? = null): Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    if (protector != null) {
        serializersModule = secretProtectionModule(protector)
    }
}

/**
 * Robolectric gives each test a fresh external files directory, but
 * FileProvider caches its path strategy per authority in a static map
 * shared across tests in the same sandbox. Clearing it keeps legacy
 * publish roots pointed at the current test directory.
 */
fun clearFileProviderCache() {
    val cacheField = androidx.core.content.FileProvider::class.java
        .getDeclaredField("sCache")
    cacheField.isAccessible = true
    (cacheField.get(null) as MutableMap<*, *>).clear()
}

class FakeSettingsRepository(
    initial: AppSettings = AppSettings(),
) : SettingsRepository {
    private val state = MutableStateFlow(initial)

    var value: AppSettings
        get() = state.value
        set(settings) {
            state.value = settings
        }

    var replacements = 0
        private set

    /** When set, the next replace fails once and the flag clears itself. */
    var failNextReplace = false

    /**
     * When set, the next replace writes the new value and only then
     * fails, like a store error reported after the write landed.
     */
    var landThenThrowNextReplace = false

    override val settings: Flow<AppSettings> = state

    override suspend fun current(): AppSettings = state.value

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        state.value = transform(state.value)
    }

    override suspend fun replace(settings: AppSettings) {
        if (failNextReplace) {
            failNextReplace = false
            throw IllegalStateException("replace failed")
        }
        replacements++
        state.value = settings
        if (landThenThrowNextReplace) {
            landThenThrowNextReplace = false
            throw IllegalStateException("replace landed then failed")
        }
    }

    override suspend fun restoreIfCurrent(
        expected: AppSettings,
        restored: AppSettings,
    ): Boolean {
        if (state.value != expected) return false
        replacements++
        state.value = restored
        return true
    }
}

class FakeTemplateRepository : TemplateRepository {
    val saved = mutableListOf<TemplateUi>()

    /** When set, the next save fails once and the flag clears itself. */
    var failNextSave = false

    /** Runs inside save, after the item is stored. */
    var onSave: (() -> Unit)? = null

    /** When set, save suspends on it after storing the item. */
    var saveGate: CompletableDeferred<Unit>? = null

    override fun observeAll(): Flow<List<TemplateUi>> = flowOf(saved)

    override suspend fun getAll(): List<TemplateUi> = saved.toList()

    override suspend fun save(
        id: String?,
        name: String,
        arguments: String,
        options: DownloadOptions?,
    ) {
        if (failNextSave) {
            failNextSave = false
            throw IllegalStateException("save failed")
        }
        val item = TemplateUi(id ?: "t${saved.size}", name, arguments, options, 1, 1)
        saved.removeAll { it.id == item.id }
        saved += item
        onSave?.invoke()
        saveGate?.await()
    }

    override suspend fun delete(id: String) {
        saved.removeAll { it.id == id }
    }

    override suspend fun deleteIfMatches(
        id: String,
        name: String,
        arguments: String,
        options: DownloadOptions?,
    ): Boolean = saved.removeAll {
        it.id == id && it.name == name && it.arguments == arguments &&
            it.options == options
    }
}

class FakeObservedSourceRepository : ObservedSourceRepository {
    val saved = mutableListOf<ObservedSourceUi>()

    /** When set, the next save fails once and the flag clears itself. */
    var failNextSave = false

    /** Runs inside save, before the item is stored. */
    var onSave: (() -> Unit)? = null

    override fun observeAll(): Flow<List<ObservedSourceUi>> = flowOf(saved)

    override suspend fun getAll(): List<ObservedSourceUi> = saved.toList()

    override suspend fun save(
        id: String?,
        label: String,
        url: String,
        options: DownloadOptions,
        destinationUri: String,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ) {
        onSave?.invoke()
        if (failNextSave) {
            failNextSave = false
            throw IllegalStateException("save failed")
        }
        val item = ObservedSourceUi(
            id = id ?: "s${saved.size}",
            label = label,
            url = url,
            options = options,
            destinationUri = destinationUri,
            enabled = enabled,
            intervalMinutes = intervalMinutes,
            wifiOnly = wifiOnly,
            chargingOnly = chargingOnly,
            createdAtMillis = 1,
            updatedAtMillis = 1,
        )
        saved.removeAll { it.id == item.id }
        saved += item
    }

    override suspend fun delete(id: String) {
        saved.removeAll { it.id == id }
    }

    override suspend fun deleteIfMatches(
        id: String,
        label: String,
        url: String,
        options: DownloadOptions,
        destinationUri: String,
        intervalMinutes: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        enabled: Boolean,
    ): Boolean = saved.removeAll {
        it.id == id && it.label == label && it.url == url &&
            it.options == options && it.destinationUri == destinationUri &&
            it.intervalMinutes == intervalMinutes && it.wifiOnly == wifiOnly &&
            it.chargingOnly == chargingOnly && it.enabled == enabled
    }
}

class FakeTaskRepository(
    private val tasks: List<TaskSummary> = emptyList(),
    private val details: Map<String, TaskDetailUi> = emptyMap(),
    private val logs: Map<String, List<TaskLogUi>> = emptyMap(),
) : TaskRepository {
    var queueSummariesSubscriptions = 0
    var historySummariesSubscriptions = 0
    var queueSummariesActiveSubscriptions = 0
    var historySummariesActiveSubscriptions = 0

    // Never-completing, like the Room flows, so tests can prove
    // an upstream subscription actually ends.
    override fun queueSummaries(): Flow<List<TaskSummary>> =
        MutableStateFlow(
            tasks.filter { it.status in TaskStatuses.queue }
                .sortedWith(
                    compareBy({ it.sortOrder }, { it.createdAtMillis }),
                ),
        ).onStart {
            queueSummariesSubscriptions++
            queueSummariesActiveSubscriptions++
        }.onCompletion { queueSummariesActiveSubscriptions-- }

    override fun historySummaries(): Flow<List<TaskSummary>> =
        MutableStateFlow(
            tasks.filter {
                it.status in TaskStatuses.terminal && !it.incognito
            }.sortedByDescending { it.updatedAtMillis },
        ).onStart {
            historySummariesSubscriptions++
            historySummariesActiveSubscriptions++
        }.onCompletion { historySummariesActiveSubscriptions-- }

    override fun recentSummaries(): Flow<List<TaskSummary>> = flowOf(
        tasks.filter { it.status in TaskStatuses.recent }
            .sortedByDescending { it.updatedAtMillis }
            .take(3),
    )

    override fun activeQueueSummaries(): Flow<List<TaskSummary>> = flowOf(
        tasks.filter { it.status in TaskStatuses.active }
            .sortedWith(compareBy({ it.sortOrder }, { it.createdAtMillis }))
            .take(3),
    )

    override fun taskListCounts(): Flow<TaskListCounts> = flowOf(
        TaskListCounts(
            queue = tasks.count { it.status in TaskStatuses.queue },
            history = tasks.count {
                it.status in TaskStatuses.terminal && !it.incognito
            },
            completed = tasks.count {
                it.status == TaskStatus.COMPLETED && !it.incognito
            },
            failed = tasks.count {
                (it.status == TaskStatus.FAILED ||
                    it.status == TaskStatus.CANCELED) && !it.incognito
            },
        ),
    )

    var storageProjectionSubscriptions = 0

    override fun storageProjection(): Flow<StorageProjection> {
        val completed = tasks.filter { it.status == TaskStatus.COMPLETED }
            .sortedWith(compareBy({ it.sortOrder }, { it.createdAtMillis }))
        fun row(task: TaskSummary) = StorageCompletedRow(
            id = task.id,
            title = task.title,
            url = task.url,
            extractor = task.extractor,
            mediaId = task.mediaId,
            outputSizeBytes = task.outputSizeBytes,
            completedAtMillis = task.completedAtMillis,
        )
        return flowOf(
            StorageProjection(
                totals = StorageTotals(
                    downloadedBytes = completed.sumOf { it.outputSizeBytes },
                    queuedEstimateBytes = tasks.filter {
                        it.status in setOf(
                            TaskStatus.QUEUED,
                            TaskStatus.RUNNING,
                            TaskStatus.PROBING,
                            TaskStatus.SCHEDULED,
                            TaskStatus.PAUSED,
                        )
                    }.sumOf {
                        (it.totalBytes - it.downloadedBytes).coerceAtLeast(0)
                    },
                ),
                duplicateCandidates = completed.map(::row),
                failedIds = tasks.filter {
                    it.status == TaskStatus.FAILED ||
                        it.status == TaskStatus.CANCELED
                }.sortedWith(
                    compareBy({ it.sortOrder }, { it.createdAtMillis }),
                ).map { it.id },
                completedRows = completed.map {
                    StorageCompletedRow(
                        id = it.id,
                        completedAtMillis = it.completedAtMillis,
                    )
                },
            ),
        ).onStart { storageProjectionSubscriptions++ }
    }

    override fun activeCount(): Flow<Int> =
        flowOf(tasks.count { it.status in TaskStatuses.active })

    override fun observeTask(taskId: String): Flow<TaskDetailUi?> =
        flowOf(details[taskId])

    override fun observeLogs(taskId: String): Flow<List<TaskLogUi>> =
        flowOf(logs[taskId].orEmpty())

    override suspend fun protectedTaskIds(): Set<String> = emptySet()
    override suspend fun verifyStoredOutputs() = Unit

    override suspend fun provenanceJson(taskId: String): String = "{}"

    override suspend fun clearHistory() = Unit

    override suspend fun clearLogs() = Unit

    override suspend fun clearTaskLogs(taskId: String) = Unit

    override suspend fun clearDownloadArchive() = Unit
}

class FakeCookieRepository(
    private val profiles: List<CookieProfileUi> = emptyList(),
    private val resolvedProfileId: String? = null,
) : CookieRepository {
    val resolveUrls = mutableListOf<String>()
    val materializedProfileIds = mutableListOf<String>()
    val markedStatuses = mutableListOf<Pair<String, String>>()
    var markStatusFailure: Throwable? = null
    var readBackFailure: Throwable? = null
    var markStatusAttempts = 0
    var readBackAttempts = 0
    override fun observeProfiles(): Flow<List<CookieProfileUi>> = flowOf(profiles)

    override suspend fun profile(profileId: String): CookieProfileUi? =
        profiles.firstOrNull { it.id == profileId }

    override suspend fun saveProfile(
        existingId: String?,
        label: String,
        siteKey: String,
        records: List<CookieRecord>,
        captureMode: String,
        isDefaultForSite: Boolean,
    ) = Unit

    override suspend fun resolveProfileId(
        explicitProfileId: String?,
        url: String,
    ): String? {
        resolveUrls += url
        return explicitProfileId ?: resolvedProfileId
    }

    override suspend fun materialize(profileId: String, jobId: String): File {
        materializedProfileIds += profileId
        return File.createTempFile("cookies", ".txt")
    }

    override suspend fun readBackAndDelete(profileId: String, file: File) {
        readBackAttempts++
        file.delete()
        readBackFailure?.let { throw it }
    }

    override suspend fun exportText(profileId: String): String = ""

    override suspend fun markStatus(profileId: String, status: String) {
        markStatusAttempts++
        markStatusFailure?.let { throw it }
        markedStatuses += profileId to status
    }

    override suspend fun setDefault(profileId: String, isDefault: Boolean) = Unit

    override suspend fun delete(profileId: String) = Unit

    override suspend fun clearAll() = Unit
}

class FakeEngineGateway(
    private val versionName: String = "2026.01.01",
    private val updateResult: String? = null,
    private val probeGate: CompletableDeferred<Unit>? = null,
    private val probeFailure: Throwable? = null,
    private val probeLines: List<String> = emptyList(),
) : EngineGateway {
    var probeCalls = 0
        private set
    val probeFlatFlags = mutableListOf<Boolean>()
    val probeTimeouts = mutableListOf<Long?>()
    val probeCookieFiles = mutableListOf<Boolean>()

    /** Holds a provider ping open until the test completes it. */
    val pingGates = mutableMapOf<String, CompletableDeferred<PotPingResult>>()
    var pingResult: PotPingResult = PotPingResult.UNREACHABLE

    override val state: StateFlow<EngineState> = MutableStateFlow(EngineState.READY)

    override fun version(): String = versionName

    override fun isStale(version: String): Boolean = false

    override suspend fun initialize() = Unit

    override suspend fun probe(
        url: String,
        flatPlaylist: Boolean,
        options: DownloadOptions,
        cookieFile: File?,
        processId: String,
        potProvider: PotProviderInjection?,
        onLog: ((String) -> Unit)?,
        timeoutMillis: Long?,
    ): MediaMetadata {
        probeCalls += 1
        probeFlatFlags += flatPlaylist
        probeTimeouts += timeoutMillis
        probeCookieFiles += cookieFile != null
        probeLines.forEach { line -> onLog?.invoke(line) }
        probeFailure?.let { throw it }
        probeGate?.await()
        return MediaMetadata(id = "id", title = "Title", webpageUrl = url)
    }

    override suspend fun pingPotProvider(baseUrl: String): PotPingResult =
        pingGates[baseUrl]?.await() ?: pingResult

    override fun cancel(processId: String): Boolean = true

    override fun classifyError(output: String, exitCode: Int) =
        if ("cookies are no longer valid" in output.lowercase()) {
            com.wyzro.cassandra.core.model.ClassifiedError(
                com.wyzro.cassandra.core.model.ErrorKind.COOKIE_INVALID,
                "The saved cookie session is no longer valid.",
                output,
                needsCookies = true,
            )
        } else if ("sign in" in output.lowercase()) {
            com.wyzro.cassandra.core.model.ClassifiedError(
                com.wyzro.cassandra.core.model.ErrorKind.AUTH_REQUIRED,
                "This media requires an account session. Add a cookie profile and retry.",
                output,
                needsCookies = true,
            )
        } else {
            super.classifyError(output, exitCode)
        }

    override suspend fun update(channel: UpdateChannel): String =
        updateResult ?: versionName

    override suspend fun ensureFresh(channel: UpdateChannel): EngineFreshnessResult =
        EngineFreshnessResult(EngineFreshnessStatus.CURRENT, version(), version(), "")
}

class FakeDownloadGateway : DownloadGateway {
    val enqueued = mutableListOf<DownloadSpec>()
    var started = false
        private set

    /** Overrides the returned task ids, e.g. archive skips. */
    var enqueueResult: ((List<DownloadSpec>) -> List<String>)? = null

    /** Holds enqueueNow open so tests can act while queueing. */
    var enqueueGate: CompletableDeferred<Unit>? = null

    override suspend fun enqueueNow(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long,
        wifiOnly: Boolean?,
        chargingOnly: Boolean?,
    ): List<String> {
        enqueueGate?.await()
        enqueued += specs
        return enqueueResult?.invoke(specs)
            ?: specs.indices.map { "task-$it" }
    }

    override fun startService() {
        started = true
    }

    override fun pause(taskId: String) = Unit

    override fun resume(taskId: String) = Unit

    override fun cancel(taskId: String) = Unit

    override fun retry(taskId: String) = Unit

    override fun remove(taskId: String, deleteFile: Boolean) = Unit

    override fun reorder(taskId: String, direction: Int) = Unit

    override fun pauseAll() = Unit

    override fun resumeAll() = Unit

    override fun cancelAll() = Unit

    override suspend fun runningCount(): Int = 0
}

class FakePlatformActions(
    private val stringProvider: ((Int, Array<out Any>) -> String)? = null,
) : PlatformActions {
    override fun string(resId: Int, vararg args: Any): String =
        stringProvider?.invoke(resId, args) ?: "string-$resId"

    override fun isMeteredNetwork(): Boolean = false

    override fun schedulePeriodic() = Unit

    override fun checkObservedSourcesNow() = Unit
}

class FakeMessageSink : MessageSink {
    val shown = mutableListOf<String>()

    override fun show(message: String) {
        shown += message
    }

    override fun showRes(resId: Int, vararg args: Any) {
        shown += "res-$resId"
    }

    override fun showPlural(resId: Int, quantity: Int, vararg args: Any) {
        shown += "plural-$resId-$quantity"
    }
}

class FakeBackupFileStore(
    private val retain: Boolean = true,
) : BackupFileStore {
    var stored = ""
        private set

    override suspend fun write(uri: String, text: String) {
        if (retain) stored = text
    }

    override suspend fun read(uri: String): String = stored
}

class FakeTemporaryFileCleaner : TemporaryFileCleaner {
    override suspend fun clear(protectedTaskIds: suspend () -> Set<String>) = Unit
}

class FakeAppUpdateGateway(
    var updateInfo: UpdateInfo? = UpdateInfo(
        version = "2.0.0",
        notes = "notes",
        apkUrl = "https://example.com/app.apk",
        apkName = "app.apk",
    ),
    var checkFailure: Exception? = null,
) : AppUpdateGateway {
    var checkCalls = 0
        private set
    var lastForceRefresh = false
        private set

    /** When set, download suspends on it before returning. */
    var downloadGate: CompletableDeferred<Unit>? = null

    val downloadedVersions = mutableListOf<String>()

    override suspend fun check(
        currentVersion: String,
        channel: AppUpdateChannel,
        forceRefresh: Boolean,
    ): UpdateInfo? {
        checkCalls++
        lastForceRefresh = forceRefresh
        checkFailure?.let { throw it }
        return updateInfo
    }

    override suspend fun download(
        info: UpdateInfo,
        onProgress: (Float) -> Unit,
    ): File {
        downloadedVersions += info.version
        onProgress(0.5f)
        downloadGate?.await()
        return File.createTempFile("update", ".apk").apply { writeText("apk") }
    }
}

/** Frame extractor seam fake: a solid bitmap for any source. */
class FakeThumbnailExtractor : ThumbnailFrameExtractor {
    val fileSources = mutableListOf<File>()
    val uriSources = mutableListOf<Uri>()

    /** URI substrings whose extraction fails, as an unreadable file would. */
    val failingUriParts = mutableSetOf<String>()

    override fun extract(source: File): Bitmap {
        fileSources += source
        return Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
    }

    override fun extract(context: Context, source: Uri): Bitmap? {
        uriSources += source
        if (failingUriParts.any { source.toString().contains(it) }) return null
        return Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888)
    }
}

/** Blocking fake for the yt-dlp library surface. */
class FakeBlockingEngineGateway : BlockingEngineGateway {
    @Volatile var currentVersion: String = "2999.01.01"

    @Volatile var versionAfterUpdate: String = "2999.01.01"

    val executeStarted = CountDownLatch(1)

    @Volatile var executeRelease = CountDownLatch(1)

    val updateStarted = CountDownLatch(1)

    val updateRelease = CountDownLatch(1)

    @Volatile var blockExecute = false

    @Volatile var blockUpdate = false

    val destroyedProcessIds = mutableListOf<String>()

    private val destroyedLock = Any()

    val executeFinished = AtomicBoolean(false)

    val updateFinished = AtomicBoolean(false)

    @Volatile var executeFailure: Throwable? = null

    @Volatile var createPartialFile = false

    @Volatile var destroyUnblocks = true

    val executeCount = AtomicInteger(0)

    @Volatile var partialFileCreated = CountDownLatch(1)

    /** Probe JSON returned for --dump-single-json; null keeps default. */

    @Volatile var probeJson: String? = null

    /** When set, probe executions throw instead of returning JSON. */

    @Volatile var probeFailure: Throwable? = null

    /** When true, probe executions block until destroyed or released. */

    @Volatile var blockProbe = false

    /** Finished media file to create in the output directory. */

    @Volatile var outputFileName: String? = null

    override fun initialize() = Unit
    override fun version(): String = currentVersion

    override fun update(channel: UpdateChannel) {
        updateStarted.countDown()
        if (blockUpdate) {
            updateRelease.await(10, TimeUnit.SECONDS)
        }
        currentVersion = versionAfterUpdate
        updateFinished.set(true)
    }

    override fun execute(
        url: String,
        arguments: List<String>,
        processId: String,
        onProgress: (Float, Long, String) -> Unit,
    ): GatewayResponse {
        if ("--version" in arguments) {
            // Post-update canary: report the installed version
            // without blocking or counting as a download execution.
            return GatewayResponse(
                exitCode = 0,
                output = currentVersion,
                elapsedMillis = 1,
            )
        }
        if ("--dump-single-json" in arguments) {
            probeFailure?.let { throw it }
            if (blockProbe) {
                executeStarted.countDown()
                awaitReleaseOrDestroy(processId)
            }
            return GatewayResponse(
                exitCode = 0,
                output = probeJson
                    ?: "{\"id\":\"1\",\"title\":\"Video\"," +
                    "\"extractor\":\"Example\"}",
                elapsedMillis = 1,
            )
        }
        executeCount.incrementAndGet()
        if (createPartialFile) {
            val outputIndex = arguments.indexOf("--output")
            if (outputIndex >= 0 && outputIndex + 1 < arguments.size) {
                val parent = File(arguments[outputIndex + 1]).parentFile
                parent?.mkdirs()
                File(parent, "video.mp4.part").writeText("partial")
                partialFileCreated.countDown()
            }
        }
        executeStarted.countDown()
        if (blockExecute) {
            awaitReleaseOrDestroy(processId)
        }
        executeFailure?.let { throw it }
        outputFileName?.let { name ->
            val outputIndex = arguments.indexOf("--output")
            if (outputIndex >= 0 && outputIndex + 1 < arguments.size) {
                val parent = File(arguments[outputIndex + 1]).parentFile
                parent?.mkdirs()
                File(parent, name).writeBytes(ByteArray(2048) { 1 })
            }
        }
        executeFinished.set(true)
        return GatewayResponse(exitCode = 0, output = "", elapsedMillis = 1)
    }

    // Poll so destroyProcess can end the fake process like the real
    // library does.
    private fun awaitReleaseOrDestroy(processId: String) {
        while (!executeRelease.await(10, TimeUnit.MILLISECONDS)) {
            if (destroyUnblocks) {
                synchronized(destroyedLock) {
                    if (processId in destroyedProcessIds) {
                        throw EngineCanceledException()
                    }
                }
            }
        }
    }

    override fun destroyProcess(processId: String): Boolean {
        synchronized(destroyedLock) { destroyedProcessIds += processId }
        return true
    }

    fun destroyedSnapshot(): List<String> = synchronized(destroyedLock) {
        destroyedProcessIds.toList()
    }
}

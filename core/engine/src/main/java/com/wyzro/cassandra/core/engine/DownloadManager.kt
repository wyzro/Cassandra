package com.wyzro.cassandra.core.engine

import android.content.Context
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.model.DeviceState
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.QueueBlockReason
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.util.redactedMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json

/**
 * Facade over the download collaborators: [QueueOwnership] admits and
 * drains the queue, [TaskExecution] runs tasks, [TaskControlOperations]
 * handles pause/resume/cancel/remove/reorder, and [TaskRecovery] settles
 * interrupted state at startup. They share one [TaskRuntimeRegistry] and
 * persist through [TaskStateStore]; this class only wires them and keeps
 * the background scope whose failures are recorded, never thrown.
 */
class DownloadManager(
    context: Context,
    database: CassandraDatabase,
    private val settingsStore: SettingsStore,
    cookieVault: CookieVault,
    storagePublisher: StoragePublisher,
    engine: YtDlpEngine,
    notifications: DownloadNotifier,
    json: Json,
    canRunCheck: ((DownloadTaskEntity, Boolean) -> Boolean)? = null,
    serviceStarter: () -> Unit,
    private val settingsProvider: (suspend () -> AppSettings)? = null,
    private val settingsUpdater: (suspend ((AppSettings) -> AppSettings) -> Unit)? = null,
    /**
     * Persistent queue wakeup (WorkManager in production). Scheduled and
     * auto-retry work registers here so process death cannot lose the
     * wakeup; the in-process delay is only a fast path.
     */
    wakeupScheduler: ((
        scheduledAtMillis: Long,
        unmeteredOnly: Boolean,
        chargingOnly: Boolean,
    ) -> Unit)? = null,
    wakeupCanceler: (() -> Unit)? = null,
    deviceStateProvider: (() -> DeviceState)? = null,
    lyricsFetcher: LyricsFetcher = LyricsFetcher(),
    localThumbnails: LocalThumbnailStore = LocalThumbnailStore(context),
) {
    private val appContext = context.applicationContext

    @Volatile
    internal var lastBackgroundError: String? = null
        private set

    // Fire-and-forget control work must never crash the process: a
    // validation, storage, or database failure is recorded instead.
    private val backgroundExceptionHandler = CoroutineExceptionHandler { _, error ->
        if (error !is CancellationException) {
            lastBackgroundError = error.redactedMessage()
        }
    }
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + backgroundExceptionHandler,
    )
    private val registry = TaskRuntimeRegistry { processId -> engine.cancel(processId) }
    private val stateStore = TaskStateStore(database.downloadTasks(), database.taskLogs())
    private val recovery = TaskRecovery(
        database = database,
        registry = registry,
        stateStore = stateStore,
        storagePublisher = storagePublisher,
        localThumbnails = localThumbnails,
        backfillAttempts = SharedPreferencesMetadataBackfillAttemptStore(appContext),
    )

    // Queue ownership launches task bodies and execution signals the queue,
    // so the runner is bound after both sides exist.
    private lateinit var execution: TaskExecution
    private val queue = QueueOwnership(
        appContext = appContext,
        database = database,
        registry = registry,
        stateStore = stateStore,
        scope = scope,
        json = json,
        canRunCheck = canRunCheck,
        serviceStarter = serviceStarter,
        currentSettings = ::currentSettings,
        settingsFlow = settingsStore.settings,
        wakeupScheduler = wakeupScheduler,
        wakeupCanceler = wakeupCanceler,
        recoveryGate = recovery,
        storagePublisher = storagePublisher,
        deviceStateProvider = deviceStateProvider
            ?: { readDeviceState(appContext) },
        taskRunner = { execution },
        recordBackgroundError = ::recordBackgroundError,
        onOwnerAcquired = notifications::beginActive,
        onOwnerReleased = notifications::endActive,
    )
    private val controls = TaskControlOperations(
        database = database,
        registry = registry,
        stateStore = stateStore,
        scope = scope,
        storagePublisher = storagePublisher,
        localThumbnails = localThumbnails,
        json = json,
        queue = queue,
        recoveryGate = recovery,
        recordBackgroundError = ::recordBackgroundError,
    )

    init {
        execution = TaskExecution(
            appContext = appContext,
            database = database,
            registry = registry,
            stateStore = stateStore,
            scope = scope,
            cookieVault = cookieVault,
            storagePublisher = storagePublisher,
            engine = engine,
            notifications = notifications,
            json = json,
            localThumbnails = localThumbnails,
            lyricsFetcher = lyricsFetcher,
            queue = queue,
            controls = controls,
            currentSettings = ::currentSettings,
            updateSettings = ::updateSettings,
            recordBackgroundError = ::recordBackgroundError,
        )
    }

    private fun recordBackgroundError(message: String?) {
        lastBackgroundError = message
    }

    private suspend fun currentSettings(): AppSettings =
        settingsProvider?.invoke() ?: settingsStore.current()

    private suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updater = settingsUpdater
        if (updater != null) updater(transform) else settingsStore.update(transform)
    }

    /** Bumped on every enqueue/resume/wakeup so owners recheck before stopping. */
    val queueGeneration: StateFlow<Long> get() = queue.queueGeneration

    fun setNotificationOwnerActive(active: Boolean) =
        execution.setNotificationOwnerActive(active)

    fun notifyQueueChanged() = queue.notifyQueueChanged()

    fun enqueue(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        startService: Boolean = true,
    ) = queue.enqueue(specs, scheduledAtMillis, wifiOnly, chargingOnly, startService)

    suspend fun enqueueNow(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
    ): List<String> = queue.enqueueNow(specs, scheduledAtMillis, wifiOnly, chargingOnly)

    suspend fun refreshQueueWakeup() = queue.refreshQueueWakeup()

    fun startService() = queue.startService()

    suspend fun processQueue(): QueueOutcome = queue.processQueue()

    suspend fun stopActiveTasksForTimeout() = queue.stopActiveTasksForTimeout()

    internal suspend fun collectSettingsWakeups(
        settings: Flow<AppSettings>,
        retryDelayMillis: Long = 1_000,
    ) = queue.collectSettingsWakeups(settings, retryDelayMillis)

    internal fun networkSnapshot(): NetworkSnapshot = queue.networkSnapshot()

    internal fun blockedReason(
        task: DownloadTaskEntity,
        meteredAllowed: Boolean,
        snapshot: NetworkSnapshot,
        nowMillis: Long = System.currentTimeMillis(),
    ): QueueBlockReason? = queue.blockedReason(task, meteredAllowed, snapshot, nowMillis)

    suspend fun runningCount(): Int = queue.runningCount()

    fun liveRunningCount(): Int = registry.jobs.values.count { it.isActive }

    /** Tasks a live job in this process owns right now. */
    fun liveTaskIds(): Set<String> =
        registry.jobs.filterValues { it.isActive }.keys.toSet()

    suspend fun repairQueue(): Int {
        val recovered = recovery.recoverInterrupted()
        val requeued = stateStore.requeueInterrupted()
        if (requeued > 0) queue.notifyQueueChanged()
        return recovered + requeued
    }

    suspend fun queuedCount(): Int = queue.queuedCount()

    suspend fun activeCount(): Int = queue.activeCount()

    fun pause(taskId: String) = controls.pause(taskId)

    suspend fun pauseNow(taskId: String) = controls.pauseNow(taskId)

    fun resume(taskId: String) = controls.resume(taskId)

    suspend fun resumeNow(taskId: String) = controls.resumeNow(taskId)

    fun cancel(taskId: String, deletePartialFiles: Boolean = false) =
        controls.cancel(taskId, deletePartialFiles)

    suspend fun cancelNow(taskId: String, deletePartialFiles: Boolean = false) =
        controls.cancelNow(taskId, deletePartialFiles)

    fun retry(taskId: String) = controls.retry(taskId)

    fun pauseAll() = controls.pauseAll()

    fun resumeAll() = controls.resumeAll()

    fun cancelAll() = controls.cancelAll()

    fun remove(taskId: String, deleteDownloadedFile: Boolean) =
        controls.remove(taskId, deleteDownloadedFile)

    suspend fun removeNow(taskId: String, deleteDownloadedFile: Boolean) =
        controls.removeNow(taskId, deleteDownloadedFile)

    fun reorder(taskId: String, direction: Int) = controls.reorder(taskId, direction)

    suspend fun requeueInterrupted(taskId: String): Boolean =
        controls.requeueInterrupted(taskId)

    suspend fun pauseInterrupted(taskId: String): Boolean =
        controls.pauseInterrupted(taskId)

    suspend fun ensureRecovered() = recovery.ensureRecovered()

    suspend fun recoverInterrupted(): Int = recovery.recoverInterrupted()

    suspend fun backfillCompletedMetadata(limit: Int = 25): Int =
        recovery.backfillCompletedMetadata(limit)
}

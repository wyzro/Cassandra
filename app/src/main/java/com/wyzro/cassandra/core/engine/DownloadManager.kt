package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.model.EngineFreshnessStatus

import com.wyzro.cassandra.core.model.EngineFreshnessResult

import com.wyzro.cassandra.core.model.EngineExecutionException

import com.wyzro.cassandra.core.model.EngineCanceledException

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadArchiveEntity
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.activeIdentityKey
import com.wyzro.cassandra.core.data.TaskLogEntity
import com.wyzro.cassandra.core.data.withIncognitoScrub
import com.wyzro.cassandra.core.model.ClassifiedError
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.EngineResult
import com.wyzro.cassandra.core.model.ErrorKind
import com.wyzro.cassandra.core.model.QueueBlockReason
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.security.CookieVault
import com.wyzro.cassandra.core.model.withoutSecrets
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.settings.SettingsStore
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.KeyedMutex
import com.wyzro.cassandra.core.util.MediaTitles
import com.wyzro.cassandra.core.util.Redaction
import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.core.util.redactedMessage
import com.wyzro.cassandra.core.util.sha256Hex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Explicit result of one queue-owner pass. */
enum class QueueOutcome {
    /** No queued or running work remains. */
    DRAINED,

    /** Queued work remains but constraints (network, Wi-Fi, charging) block it. */
    BLOCKED,

    /** A foreground-service timeout halted the queue; work may remain. */
    HALTED,
}

internal class DownloadAttemptState(var currentSpec: DownloadSpec) {
    var freshRetries = 0
    var engineUpdateRetried = false
    var musicMetadataRetried = false
    var potProviderRetried = false
    var potProviderDisabled = false
    var mediaBytesSeen = false
}

class DownloadManager(
    context: Context,
    private val database: CassandraDatabase,
    private val settingsStore: SettingsStore,
    private val cookieVault: CookieVault,
    private val storagePublisher: StoragePublisher,
    private val engine: YtDlpEngine,
    private val notifications: DownloadNotifier,
    private val json: Json,
    private val canRunCheck: ((DownloadTaskEntity, Boolean) -> Boolean)? = null,
    private val serviceStarter: () -> Unit,
    private val settingsProvider: (suspend () -> AppSettings)? = null,
    private val settingsUpdater: (suspend ((AppSettings) -> AppSettings) -> Unit)? = null,
    /**
     * Persistent queue wakeup (WorkManager in production). Scheduled and
     * auto-retry work registers here so process death cannot lose the
     * wakeup; the in-process delay is only a fast path.
     */
    private val wakeupScheduler: ((
        scheduledAtMillis: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
    ) -> Unit)? = null,
    private val wakeupCanceler: (() -> Unit)? = null,
    private val lyricsFetcher: LyricsFetcher = LyricsFetcher(),
    private val localThumbnails: LocalThumbnailStore =
        LocalThumbnailStore(context),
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
    private val keepPublishedOnRemove: MutableSet<String> =
        ConcurrentHashMap.newKeySet()
    private val stateStore = TaskStateStore(database.downloadTasks(), database.taskLogs())
    private val publisher = TaskPublisher(storagePublisher, database.downloadArchive())
    private val jobs = ConcurrentHashMap<String, Job>()
    private val retryJobs = ConcurrentHashMap<String, Job>()
    private val desiredTerminalStatus = ConcurrentHashMap<String, TaskStatus>()
    private val deletePartialRequests = ConcurrentHashMap<String, Boolean>()
    private val activeProcessIds = ConcurrentHashMap<String, MutableSet<String>>()
    private val controlLocks = KeyedMutex()
    private val postProcessor = DownloadPostProcessor(appContext, lyricsFetcher) { id, level, message, incognito ->
        log(id, level, message, incognito)
    }

    // While the foreground service is alive it owns the active
    // notification; progress writes then skip their own rebuild.
    @Volatile
    private var notificationOwnerActive = false

    fun setNotificationOwnerActive(active: Boolean) {
        notificationOwnerActive = active
    }

    private val queueMutex = Mutex()
    private val queueStateLock = Any()
    private val queueHalted = AtomicBoolean(false)

    // Guarded by queueStateLock so the last-owner decrement and the
    // orphan snapshot are atomic against a new owner launching jobs.
    @Volatile
    private var queueOwners = 0
    private val _queueGeneration = MutableStateFlow(0L)

    /** Bumped on every enqueue/resume/wakeup so owners recheck before stopping. */
    val queueGeneration: StateFlow<Long> = _queueGeneration.asStateFlow()

    private val recoveryMutex = Mutex()
    private val recoveryDone = AtomicBoolean(false)

    private suspend fun currentSettings(): AppSettings =
        settingsProvider?.invoke() ?: settingsStore.current()

    private suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updater = settingsUpdater
        if (updater != null) updater(transform) else settingsStore.update(transform)
    }

    fun notifyQueueChanged() {
        _queueGeneration.update { it + 1 }
    }

    fun enqueue(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
        startService: Boolean = true,
    ) {
        scope.launch {
            enqueueNow(specs, scheduledAtMillis, wifiOnly, chargingOnly)
            if (startService && scheduledAtMillis <= System.currentTimeMillis()) {
                startService()
            }
        }
    }

    /**
     * Enqueues specs in one database transaction: archive check, dedupe
     * check, sort-order assignment, and inserts are atomic, and the
     * unique active identity makes concurrent enqueue of the same media
     * resolve to the existing task instead of a duplicate row.
     */
    suspend fun enqueueNow(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long = 0,
        wifiOnly: Boolean? = null,
        chargingOnly: Boolean? = null,
    ): List<String> {
        ensureRecovered()
        specs.forEach { spec ->
            Arguments.validateOptions(spec.options)?.let {
                throw IllegalArgumentException(it)
            }
        }
        val settings = currentSettings()
        val now = System.currentTimeMillis()
        val ids = database.withTransaction {
            var sortOrder = database.downloadTasks().maxSortOrder()
            val resultIds = mutableListOf<String>()
            val batchIdentities = mutableMapOf<String, String>()
            for (originalSpec in specs) {
                val spec = originalSpec.copy(
                    destinationUri = when {
                        originalSpec.destinationUri.isBlank() ->
                            settings.destinationFor(originalSpec.options.mode)
                        originalSpec.destinationUri == settings.destinationUri ->
                            settings.destinationFor(originalSpec.options.mode)
                        else -> originalSpec.destinationUri
                    },
                    incognito = originalSpec.incognito || settings.incognito,
                )
                if (!spec.incognito &&
                    (spec.options.downloadArchive || spec.options.breakOnExisting) &&
                    spec.extractor.isNotBlank() && spec.mediaId.isNotBlank() &&
                    database.downloadArchive().contains(spec.extractor, spec.mediaId)
                ) {
                    // Stop at the first archived item instead of skipping
                    // it and enqueueing the rest.
                    if (spec.options.breakOnExisting) break
                    continue
                }
                val persistedSpec = spec.scrubbedForIncognito()
                val specJson = json.encodeToString(persistedSpec)
                val specHash = sha256Hex(
                    json.encodeToString(
                        persistedSpec.copy(
                            options = persistedSpec.options.withoutSecrets(),
                        ),
                    ),
                )
                val status = if (scheduledAtMillis > now) {
                    TaskStatus.SCHEDULED
                } else {
                    TaskStatus.QUEUED
                }
                val identity = activeIdentityKey(
                    status = status.name,
                    extractor = persistedSpec.extractor,
                    mediaId = persistedSpec.mediaId,
                    specHash = specHash,
                    incognito = spec.incognito,
                )
                if (identity != null) {
                    val batchExisting = batchIdentities[identity]
                    if (batchExisting != null) {
                        resultIds += batchExisting
                        continue
                    }
                    val duplicate = database.downloadTasks().findDuplicate(
                        persistedSpec.extractor,
                        persistedSpec.mediaId,
                        specHash,
                    )
                    if (duplicate != null) {
                        batchIdentities[identity] = duplicate.id
                        resultIds += duplicate.id
                        continue
                    }
                }
                val id = UUID.randomUUID().toString()
                sortOrder += 1000
                val entity = DownloadTaskEntity(
                    id = id,
                    parentId = persistedSpec.playlistId.takeIf { it.isNotBlank() },
                    url = persistedSpec.url,
                    title = if (spec.incognito) "" else spec.title.ifBlank { spec.url },
                    thumbnailUrl = persistedSpec.thumbnailUrl,
                    extractor = persistedSpec.extractor,
                    mediaId = persistedSpec.mediaId,
                    specJson = specJson,
                    specHash = specHash,
                    status = status.name,
                    phase = DownloadPhase.QUEUED.name,
                    scheduledAtMillis = scheduledAtMillis,
                    wifiOnly = wifiOnly ?: settings.wifiOnly,
                    chargingOnly = chargingOnly ?: settings.chargingOnly,
                    incognito = spec.incognito,
                    sortOrder = sortOrder,
                    createdAtMillis = now,
                    updatedAtMillis = now,
                    activeKey = identity,
                )
                try {
                    database.downloadTasks().insert(entity)
                    if (identity != null) batchIdentities[identity] = id
                    resultIds += id
                } catch (_: SQLiteConstraintException) {
                    // Lost a dedupe race against a concurrent enqueue:
                    // resolve to the winner instead of duplicating.
                    val winner = database.downloadTasks().findDuplicate(
                        persistedSpec.extractor,
                        persistedSpec.mediaId,
                        specHash,
                    )
                    if (winner != null) {
                        if (identity != null) batchIdentities[identity] = winner.id
                        resultIds += winner.id
                    }
                }
            }
            resultIds
        }
        if (ids.isNotEmpty()) {
            notifyQueueChanged()
            refreshQueueWakeup()
        }
        return ids
    }

    /**
     * Recomputes the single persistent wakeup from the earliest scheduled
     * task: rescheduling replaces the previous wakeup and cancelling the
     * last scheduled task removes it, so no stale worker remains.
     */
    suspend fun refreshQueueWakeup() {
        val scheduler = wakeupScheduler ?: return
        val next = database.downloadTasks().nextScheduledAtMillis()
        if (next == null) {
            wakeupCanceler?.invoke()
        } else {
            val needs = database.downloadTasks().queueConstraintNeeds()
            scheduler(next, needs.needsWifi, needs.needsCharging)
        }
    }

    fun startService() {
        notifyQueueChanged()
        serviceStarter()
    }

    /**
     * Runs the queue as its single owner. Concurrent callers wait for
     * ownership instead of returning early, so a scheduled worker never
     * reports success for work it did not drain, and a wakeup that lands
     * while the owner checks for emptiness is rechecked under the mutex
     * before the owner stops.
     */
    suspend fun processQueue(): QueueOutcome {
        synchronized(queueStateLock) { queueOwners += 1 }
        var acquired = false
        try {
            ensureRecovered()
            registerConstraintWakeups()
            queueMutex.lock()
            acquired = true
            // A new owner after a timeout halt may accept work again. The
            // halted owner held the mutex until it exited, so clearing here
            // cannot un-halt it.
            queueHalted.set(false)
            while (true) {
                val generationAtCheck = _queueGeneration.value
                database.downloadTasks().releaseDueScheduled(System.currentTimeMillis())
                val settings = currentSettings()
                val maxConcurrent = settings.maxConcurrentDownloads.coerceIn(1, 5)
                val activeJobs = jobs.values.count { it.isActive }
                val availableSlots = maxConcurrent - activeJobs

                if (queueHalted.get()) {
                    if (activeJobs == 0) return QueueOutcome.HALTED
                    waitForWakeup(generationAtCheck)
                    continue
                }
                if (availableSlots > 0) {
                    // Constraint filtering happens in SQL, so blocked tasks
                    // at the head of the queue cannot starve runnable work
                    // behind them.
                    val runnable = runnableQueued(availableSlots, settings)
                    var launched = 0
                    for (task in runnable) {
                        if (launchTask(task.id)) launched += 1
                    }
                    if (launched > 0 || runnable.isNotEmpty()) {
                        waitForWakeup(generationAtCheck)
                        continue
                    }
                }
                if (activeJobs > 0) {
                    waitForWakeup(generationAtCheck)
                    continue
                }
                if (_queueGeneration.value != generationAtCheck) {
                    // Enqueue/resume landed during the empty check; recheck
                    // instead of stranding the new task without an owner.
                    continue
                }
                if (database.downloadTasks().countQueued() == 0) {
                    return QueueOutcome.DRAINED
                }
                // Queued work remains but constraints block it. Register a
                // persistent constraint wakeup so the queue restarts when
                // network/charging allows, even after process death; the
                // in-process callbacks cover the live case.
                val needs = database.downloadTasks().queueConstraintNeeds()
                wakeupScheduler?.invoke(
                    System.currentTimeMillis(),
                    needs.needsWifi,
                    needs.needsCharging,
                )
                return QueueOutcome.BLOCKED
            }
        } finally {
            if (acquired) queueMutex.unlock()
            val orphaned = synchronized(queueStateLock) {
                queueOwners -= 1
                if (queueOwners == 0) {
                    jobs.filterValues { it.isActive }
                } else {
                    emptyMap()
                }
            }
            if (orphaned.isNotEmpty()) {
                cancelOrphanedJobs(orphaned)
            }
        }
    }

    /**
     * Event-driven queue wait: the owner sleeps until something actually
     * changes (enqueue/resume/pause/cancel, a task job finishing, a network
     * or charging constraint change, or a settings change) instead of
     * polling the database on a fixed interval. Every state-changing path
     * bumps [queueGeneration]; constraint callbacks are registered by
     * [registerConstraintWakeups] when ownership starts.
     */
    private suspend fun waitForWakeup(generation: Long) {
        _queueGeneration.first { it > generation }
    }

    private fun launchTask(taskId: String): Boolean = synchronized(queueStateLock) {
        if (queueHalted.get()) return false
        if (jobs[taskId]?.isActive == true) return false
        lateinit var job: Job
        job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                runTask(taskId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastBackgroundError = error.redactedMessage()
                if (desiredTerminalStatus[taskId] == null) {
                    runCatching {
                        stateStore.updateIfStatus(
                            taskId,
                            setOf(
                                TaskStatus.QUEUED,
                                TaskStatus.RUNNING,
                                TaskStatus.PROBING,
                            ),
                        ) {
                            it.copy(
                                status = TaskStatus.FAILED.name,
                                phase = DownloadPhase.FAILED.name,
                                processId = "",
                                speedBytesPerSecond = 0,
                                etaSeconds = 0,
                                errorMessage =
                                    "The download could not start. Retry it.",
                            )
                        }
                    }
                }
            } finally {
                jobs.remove(taskId, job)
                notifyQueueChanged()
            }
        }
        jobs[taskId] = job
        job.start()
        true
    }

    /**
     * Task jobs are refcounted by queue owners (foreground service and
     * scheduled worker). When the last owner goes away with jobs still
     * active, the jobs are canceled and their engine processes destroyed
     * instead of running on without foreground protection.
     */
    private fun cancelOrphanedJobs(orphaned: Map<String, Job>) {
        if (orphaned.isEmpty()) return
        orphaned.keys.forEach { taskId ->
            activeProcessIds[taskId]?.toList()?.forEach { engine.cancel(it) }
        }
        orphaned.values.forEach { it.cancel() }
        // Settle state after the jobs actually end, like the timeout path,
        // so a recreated service in this process never sees stale RUNNING
        // rows with no owner. Runs in the manager scope because the last
        // owner's coroutine may already be canceled.
        scope.launch {
            orphaned.values.joinAll()
            val orphanedProcessIds = orphaned.keys.associateWith { taskId ->
                database.downloadTasks().getById(taskId)?.processId
            }
            orphaned.forEach { (taskId, orphanedJob) ->
                // A new owner may have relaunched this task meanwhile;
                // never settle state owned by the replacement job.
                val current = jobs[taskId]
                if (current != null && current !== orphanedJob) {
                    return@forEach
                }
                stateStore.updateIfStatus(
                    taskId,
                    setOf(TaskStatus.RUNNING, TaskStatus.PROBING, TaskStatus.CANCELING),
                ) {
                    // A replacement claim writes a fresh process id; a
                    // mismatch means this row belongs to the new job.
                    if (it.processId != orphanedProcessIds[taskId]) {
                        it
                    } else it.copy(
                        status = TaskStatus.INTERRUPTED.name,
                        phase = DownloadPhase.QUEUED.name,
                        processId = "",
                        speedBytesPerSecond = 0,
                        etaSeconds = 0,
                    )
                }
            }
            notifyQueueChanged()
        }
    }

    private val constraintWakeupsRegistered = AtomicBoolean(false)

    /**
     * One-time constraint listeners: network availability/capability,
     * charging state, and settings changes wake the queue owner (and
     * restart the service when queued work is waiting without an owner).
     * Callbacks only bump the generation or launch one bounded check;
     * they never spawn work per event beyond that.
     */
    private fun registerConstraintWakeups() {
        if (!constraintWakeupsRegistered.compareAndSet(false, true)) return
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        if (connectivity != null) {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = wakeIfQueued()
                override fun onLost(network: Network) = notifyQueueChanged()
                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities,
                ) = wakeIfQueued()
            }
            runCatching { connectivity.registerDefaultNetworkCallback(callback) }
        }
        val chargingReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                wakeIfQueued()
            }
        }
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(
                    chargingReceiver,
                    filter,
                    Context.RECEIVER_NOT_EXPORTED,
                )
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appContext.registerReceiver(chargingReceiver, filter)
            }
        }
        scope.launch { collectSettingsWakeups(settingsStore.settings) }
    }

    internal suspend fun collectSettingsWakeups(
        settings: Flow<AppSettings>,
        retryDelayMillis: Long = 1_000,
    ) {
        while (true) {
            try {
                settings.distinctUntilChanged().collect { notifyQueueChanged() }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                lastBackgroundError = error.redactedMessage()
                delay(retryDelayMillis)
            }
        }
    }

    private val wakeCheckInFlight = AtomicBoolean(false)

    private fun wakeIfQueued() {
        notifyQueueChanged()
        if (queueOwners == 0 &&
            wakeCheckInFlight.compareAndSet(false, true)
        ) {
            scope.launch {
                try {
                    if (database.downloadTasks().countQueued() > 0) {
                        startService()
                    }
                } finally {
                    wakeCheckInFlight.set(false)
                }
            }
        }
    }

    fun pause(taskId: String) {
        scope.launch { pauseNow(taskId) }
    }

    internal suspend fun pauseNow(taskId: String) {
        ensureRecovered()
        controlLocks.withLock(taskId) { pauseLocked(taskId) }
    }

    private suspend fun pauseLocked(taskId: String) {
        try {
            pauseLockedInner(taskId)
        } finally {
            if (jobs[taskId]?.isActive != true) {
                desiredTerminalStatus.remove(taskId, TaskStatus.PAUSED)
            }
        }
    }

    private suspend fun pauseLockedInner(taskId: String) {
        val task = database.downloadTasks().getById(taskId) ?: return
        val status = TaskTransitions.parse(task.status) ?: return
        if (status !in TaskTransitions.pausable) return
        retryJobs.remove(taskId)?.cancel()
        desiredTerminalStatus[taskId] = TaskStatus.PAUSED
        // Queued/scheduled tasks pause immediately; the conditional update
        // loses cleanly if the queue claimed the task in the meantime, in
        // which case destroying the process and joining the job below is
        // what lands the pause.
        stateStore.updateIfStatus(
            taskId,
            setOf(TaskStatus.QUEUED, TaskStatus.SCHEDULED),
        ) {
            it.copy(
                status = TaskStatus.PAUSED.name,
                phase = DownloadPhase.QUEUED.name,
                processId = "",
                speedBytesPerSecond = 0,
                etaSeconds = 0,
            )
        }
        destroyActiveProcesses(taskId, task.processId)
        jobs[taskId]?.takeIf { it.isActive }?.join()
        stateStore.updateIfStatus(
            taskId,
            setOf(
                TaskStatus.RUNNING,
                TaskStatus.PROBING,
                TaskStatus.QUEUED,
                TaskStatus.SCHEDULED,
            ),
        ) {
            it.copy(
                status = TaskStatus.PAUSED.name,
                phase = DownloadPhase.QUEUED.name,
                processId = "",
                speedBytesPerSecond = 0,
                etaSeconds = 0,
            )
        }
        desiredTerminalStatus.remove(taskId, TaskStatus.PAUSED)
        notifyQueueChanged()
        refreshQueueWakeup()
    }

    fun resume(taskId: String) {
        scope.launch { resumeNow(taskId) }
    }

    internal suspend fun resumeNow(taskId: String) {
        ensureRecovered()
        controlLocks.withLock(taskId) { resumeLocked(taskId) }
    }

    private suspend fun resumeLocked(taskId: String) {
        val task = database.downloadTasks().getById(taskId) ?: return
        if (task.incognito && task.url.isBlank()) return
        val status = TaskTransitions.parse(task.status) ?: return
        if (status == TaskStatus.QUEUED) {
            startService()
            return
        }
        if (status !in TaskTransitions.resumable) return
        desiredTerminalStatus.remove(taskId)
        deletePartialRequests.remove(taskId)
        retryJobs.remove(taskId)?.cancel()
        val updated = stateStore.updateIfStatus(taskId, TaskTransitions.resumable) {
            it.copy(
                status = TaskStatus.QUEUED.name,
                phase = DownloadPhase.QUEUED.name,
                scheduledAtMillis = 0,
                errorKind = ErrorKind.NONE.name,
                errorMessage = "",
                attemptCount = if (it.status == TaskStatus.FAILED.name) 0 else it.attemptCount,
            )
        }
        if (updated != null) {
            refreshQueueWakeup()
            startService()
        }
    }

    fun cancel(taskId: String, deletePartialFiles: Boolean = false) {
        scope.launch { cancelNow(taskId, deletePartialFiles) }
    }

    internal suspend fun cancelNow(taskId: String, deletePartialFiles: Boolean = false) {
        ensureRecovered()
        controlLocks.withLock(taskId) { cancelLocked(taskId, deletePartialFiles) }
    }

    private suspend fun cancelLocked(taskId: String, deletePartialFiles: Boolean) {
        try {
            cancelLockedInner(taskId, deletePartialFiles)
        } finally {
            if (jobs[taskId]?.isActive != true) {
                desiredTerminalStatus.remove(taskId, TaskStatus.CANCELED)
                deletePartialRequests.remove(taskId)
            }
        }
    }

    private suspend fun cancelLockedInner(
        taskId: String,
        deletePartialFiles: Boolean,
    ) {
        val task = database.downloadTasks().getById(taskId) ?: return
        val status = TaskTransitions.parse(task.status) ?: return
        if (status !in TaskTransitions.cancelable) return
        retryJobs.remove(taskId)?.cancel()
        desiredTerminalStatus[taskId] = TaskStatus.CANCELED
        deletePartialRequests.merge(taskId, deletePartialFiles) { current, next ->
            current || next
        }
        stateStore.updateIfStatus(
            taskId,
            TaskTransitions.cancelable - TaskStatus.CANCELING,
        ) {
            it.copy(status = TaskStatus.CANCELING.name)
        }
        destroyActiveProcesses(taskId, task.processId)
        jobs[taskId]?.takeIf { it.isActive }?.join()
        finishCanceled(taskId, deletePartialFiles)
        desiredTerminalStatus.remove(taskId, TaskStatus.CANCELED)
        notifyQueueChanged()
        refreshQueueWakeup()
    }

    fun retry(taskId: String) = resume(taskId)

    fun pauseAll() {
        scope.launch {
            database.downloadTasks().getIdsByStatuses(
                listOf(TaskStatus.QUEUED.name, TaskStatus.RUNNING.name, TaskStatus.SCHEDULED.name),
            ).forEach { pause(it) }
        }
    }

    fun resumeAll() {
        scope.launch {
            database.downloadTasks().getIdsByStatuses(
                listOf(TaskStatus.PAUSED.name, TaskStatus.INTERRUPTED.name, TaskStatus.FAILED.name),
            ).forEach { resume(it) }
        }
    }

    fun cancelAll() {
        scope.launch {
            database.downloadTasks().getIdsByStatuses(
                listOf(
                    TaskStatus.QUEUED.name,
                    TaskStatus.RUNNING.name,
                    TaskStatus.SCHEDULED.name,
                    TaskStatus.PAUSED.name,
                ),
            ).forEach { cancel(it) }
        }
    }

    fun remove(taskId: String, deleteDownloadedFile: Boolean) {
        scope.launch { removeNow(taskId, deleteDownloadedFile) }
    }

    internal suspend fun removeNow(taskId: String, deleteDownloadedFile: Boolean) {
        ensureRecovered()
        controlLocks.withLock(taskId) { removeLocked(taskId, deleteDownloadedFile) }
    }

    private suspend fun removeLocked(taskId: String, deleteDownloadedFile: Boolean) {
        try {
            removeLockedInner(taskId, deleteDownloadedFile)
        } finally {
            keepPublishedOnRemove -= taskId
        }
    }

    private suspend fun removeLockedInner(
        taskId: String,
        deleteDownloadedFile: Boolean,
    ) {
        val task = database.downloadTasks().getById(taskId) ?: return
        if (!deleteDownloadedFile) {
            keepPublishedOnRemove += taskId
        }
        retryJobs.remove(taskId)?.cancel()
        val status = TaskTransitions.parse(task.status)
        if (status != null && status in TaskTransitions.cancelable) {
            // Cancels the engine process and joins the job and its
            // progress/log writers before any file or row is deleted.
            cancelLocked(taskId, deletePartialFiles = true)
        } else {
            jobs[taskId]?.takeIf { it.isActive }?.join()
        }
        val fresh = database.downloadTasks().getById(taskId)
        if (fresh == null) {
            keepPublishedOnRemove -= taskId
            return
        }
        if (deleteDownloadedFile) {
            // Published-but-uncommitted destinations are only in the
            // manifest; the committed primary is in outputUri. Keep the
            // row and manifest when rollback fails so removal can retry
            // instead of losing track of a destination.
            if (!rollbackManifestQuietly(taskId)) return
        }
        if (deleteDownloadedFile) {
            val publishedUris = (fresh.publishedUris.split('\n') + fresh.outputUri)
                .filter { it.isNotBlank() }
                .distinct()
            publishedUris.forEach { value ->
                runCatching {
                    val uri = android.net.Uri.parse(value)
                    if (uri.scheme == "file") {
                        uri.path?.let { File(it).delete() }
                    } else {
                        appContext.contentResolver.delete(uri, null, null)
                    }
                }
            }
        }
        storagePublisher.deleteTaskFiles(taskId)
        localThumbnails.delete(taskId)
        keepPublishedOnRemove -= taskId
        stateStore.deleteTask(taskId)
        desiredTerminalStatus.remove(taskId)
        deletePartialRequests.remove(taskId)
        activeProcessIds.remove(taskId)
        notifyQueueChanged()
        refreshQueueWakeup()
    }

    fun reorder(taskId: String, direction: Int) {
        scope.launch {
            val tasks = database.downloadTasks().getReorderCandidates()
            val index = tasks.indexOfFirst { it.id == taskId }
            val targetIndex = index + direction
            if (index < 0 || targetIndex !in tasks.indices) return@launch
            val current = tasks[index]
            val target = tasks[targetIndex]
            database.withTransaction {
                stateStore.update(current.id) { it.copy(sortOrder = target.sortOrder) }
                stateStore.update(target.id) { it.copy(sortOrder = current.sortOrder) }
            }
            notifyQueueChanged()
        }
    }

    /**
     * Recovery runs exactly once before the manager accepts work (enqueue,
     * queue ownership, and control operations all wait for it), and repeat
     * calls only interrupt tasks that no live job in this process owns, so
     * a live task's process id is never cleared by recovery.
     */
    suspend fun ensureRecovered() {
        if (recoveryDone.get()) return
        recoveryMutex.withLock {
            if (recoveryDone.get()) return
            recoverInterruptedLocked()
            recoveryDone.set(true)
        }
    }

    suspend fun recoverInterrupted() {
        recoveryMutex.withLock {
            recoverInterruptedLocked()
            recoveryDone.set(true)
        }
    }

    private suspend fun recoverInterruptedLocked() {
        val liveTaskIds = jobs.filterValues { it.isActive }.keys.toList()
        val now = System.currentTimeMillis()
        if (liveTaskIds.isEmpty()) {
            database.downloadTasks().markActiveInterrupted(now)
        } else {
            database.downloadTasks().markActiveInterruptedExcluding(now, liveTaskIds)
        }
        database.downloadTasks().clearFinishedIncognito()
        reconcileLegacyArchive()
    }

    /**
     * Bounded startup backfill for completed downloads that finished
     * before local thumbnails and filename titles existed, or whose
     * probe failed: title from the published file name, thumbnail
     * frame/cover from the published file itself. Incognito rows are
     * never touched. Fail-soft per task; returns rows updated.
     */
    suspend fun backfillCompletedMetadata(limit: Int = 25): Int {
        val candidates = database.downloadTasks()
            .getMetadataBackfillCandidates(limit.coerceIn(1, 100))
        var updated = 0
        for (task in candidates) {
            if (task.incognito) continue
            val title = MediaTitles.resolve(
                task.title,
                task.url,
                MediaTitles.fromOutputName(task.outputName),
            )
            val thumbnailPath = if (task.localThumbnailPath.isNotBlank() &&
                File(task.localThumbnailPath).isFile
            ) {
                task.localThumbnailPath
            } else {
                withContext(Dispatchers.IO) {
                    localThumbnails.capture(
                        task.id,
                        android.net.Uri.parse(task.outputUri),
                    )
                }
            }
            if (title == task.title &&
                thumbnailPath == task.localThumbnailPath
            ) {
                continue
            }
            val changed = stateStore.updateIfStatus(
                task.id,
                setOf(TaskStatus.COMPLETED),
            ) { current ->
                if (current.incognito) {
                    current
                } else {
                    current.copy(
                        title = MediaTitles.resolve(
                            current.title,
                            current.url,
                            title,
                        ),
                        localThumbnailPath = thumbnailPath.ifBlank {
                            current.localThumbnailPath
                        },
                    )
                }
            }
            if (changed != null) updated += 1
        }
        withContext(Dispatchers.IO) {
            localThumbnails.deleteOrphans(
                database.downloadTasks().getAllTaskIds().toSet(),
            )
        }
        return updated
    }

    /**
     * One-time reconciliation of the legacy yt-dlp archive file into the
     * Room archive (the single owner), then the file is deleted so the
     * two can never diverge again.
     */
    private suspend fun reconcileLegacyArchive() {
        val file = storagePublisher.legacyArchiveFile()
        val lines = runCatching {
            if (file.isFile) file.readLines() else emptyList()
        }.getOrDefault(emptyList())
        if (lines.isNotEmpty()) {
            val now = System.currentTimeMillis()
            lines.forEach { line ->
                val parts = line.trim().split(Regex("\\s+"), limit = 2)
                if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                    database.downloadArchive().insert(
                        DownloadArchiveEntity(
                            extractor = parts[0],
                            mediaId = parts[1],
                            downloadedAtMillis = now,
                        ),
                    )
                }
            }
        }
        runCatching { file.delete() }
    }

    /**
     * Foreground-service timeout: halt the queue, destroy engine processes,
     * cancel and join the task jobs, and only then mark the still-running
     * tasks interrupted. Idempotent; tasks that completed during the join
     * keep their terminal state.
     */
    suspend fun stopActiveTasksForTimeout() {
        val snapshot = synchronized(queueStateLock) {
            queueHalted.set(true)
            jobs.filterValues { it.isActive }
        }
        snapshot.keys.forEach { taskId ->
            val processId = database.downloadTasks().getById(taskId)?.processId.orEmpty()
            destroyActiveProcesses(taskId, processId)
        }
        snapshot.values.forEach { it.cancel() }
        withContext(NonCancellable) {
            snapshot.values.joinAll()
            snapshot.keys.forEach { taskId ->
                stateStore.updateIfStatus(
                    taskId,
                    setOf(TaskStatus.RUNNING, TaskStatus.PROBING, TaskStatus.CANCELING),
                ) {
                    it.copy(
                        status = TaskStatus.INTERRUPTED.name,
                        phase = DownloadPhase.QUEUED.name,
                        processId = "",
                        speedBytesPerSecond = 0,
                        etaSeconds = 0,
                    )
                }
            }
        }
        notifyQueueChanged()
    }

    suspend fun runningCount(): Int =
        database.downloadTasks().countByStatuses(
            listOf(TaskStatus.RUNNING.name, TaskStatus.PROBING.name),
        )

    suspend fun queuedCount(): Int = database.downloadTasks().countQueued()

    suspend fun activeCount(): Int =
        database.downloadTasks().countByStatuses(
            TaskStatuses.names(TaskStatuses.active),
        )

    private suspend fun runTask(taskId: String) {
        val initialTask = database.downloadTasks().getById(taskId) ?: return
        if (initialTask.status != TaskStatus.QUEUED.name) return
        val decodedSpec = runCatching { json.decodeFromString<DownloadSpec>(initialTask.specJson) }
            .getOrElse { error ->
                if (error is CancellationException) throw error
                failTask(initialTask, ErrorClassifier.classifyLocal(error))
                return
            }
        val spec = decodedSpec.copy(incognito = initialTask.incognito || decodedSpec.incognito)
        val settings = currentSettings()
        val attempt = initialTask.attemptCount + 1
        val processId = "$taskId-$attempt-${System.currentTimeMillis()}"
        val tempDirectory = storagePublisher.taskDirectory(taskId)
        var cookieFile: File? = null
        var cookieProfileId: String? = null

        // Claim the task atomically; a pause/cancel that landed first wins
        // and this job exits without touching the row.
        val claimed = stateStore.updateIfStatus(taskId, setOf(TaskStatus.QUEUED)) {
            it.copy(
                status = TaskStatus.RUNNING.name,
                phase = DownloadPhase.DOWNLOADING.name,
                attemptCount = attempt,
                processId = processId,
                tempDirectory = tempDirectory.absolutePath,
                startedAtMillis = System.currentTimeMillis(),
                errorKind = ErrorKind.NONE.name,
                errorMessage = "",
            )
        } ?: return
        try {
            try {
                ensureEngineFresh(taskId, settings, spec.incognito)
            } catch (error: CancellationException) {
                throw error
            } catch (error: EngineCanceledException) {
                throw error
            } catch (error: Exception) {
                if (error.isProgrammingError()) throw error
                log(
                    taskId,
                    "warning",
                    "Download engine update check failed: ${error.redactedMessage()}",
                    spec.incognito,
                )
            }
            if (desiredTerminalStatus[taskId] != null) {
                // Paused or canceled while the engine update was running.
                finishDesired(taskId)
                return
            }
            log(taskId, "info", "Download started.", spec.incognito)

            cookieProfileId = cookieVault.resolveProfileId(spec.options.cookieProfileId, spec.url)
            if (cookieProfileId != null) {
                cookieFile = cookieVault.materialize(cookieProfileId, taskId)
            }
            val effectiveSpec = refreshMissingMetadata(
                taskId = taskId,
                spec = spec,
                processId = processId,
                cookieFile = cookieFile,
                settings = settings,
            )
            val outputTemplate = storagePublisher.outputTemplate(
                taskId,
                effectiveSpec.options.filenameTemplate,
            )
            val music = postProcessor.prepareMusic(taskId, effectiveSpec, tempDirectory)
            val (result, currentSpec) = downloadWithRetries(
                taskId = taskId,
                spec = effectiveSpec,
                processId = processId,
                outputTemplate = outputTemplate,
                cookieFile = cookieFile,
                settings = settings,
                lyrics = music.lyrics,
            )
            postProcessor.applyMusicFiles(taskId, currentSpec, result, music)
            postProcessor.applyBurnSubtitles(taskId, currentSpec, result)
            if (desiredTerminalStatus[taskId] != null) {
                // Pause/cancel landed after the download finished but
                // before publishing; honor it and keep partial files for
                // pause, delete them for cancel when requested.
                finishDesired(taskId)
                return
            }
            val published = publishResult(taskId, currentSpec, result, settings)
            if (!published) {
                finishDesired(taskId)
            }
        } catch (error: EngineCanceledException) {
            handleEngineCanceled(taskId, spec.incognito)
        } catch (error: CancellationException) {
            // Owner/timeout cancellation: state is settled by the caller
            // that canceled and joins this job, never recorded as failure.
            throw error
        } catch (error: Exception) {
            // Programming errors are recorded as deterministic failures
            // with their type in the log, never masked as network errors
            // and never auto-retried (see handleFailure).
            handleFailure(taskId, claimed, spec, settings, attempt, cookieProfileId, error)
        } finally {
            withContext(NonCancellable) {
                try {
                    if (cookieProfileId != null && cookieFile != null) {
                        cookieVault.readBackAndDelete(cookieProfileId, cookieFile)
                    } else {
                        cookieFile?.delete()
                    }
                } catch (error: Exception) {
                    log(
                        taskId,
                        "warning",
                        "Cookie cleanup failed: ${error.redactedMessage()}",
                        spec.incognito,
                    )
                }
            }
            activeProcessIds.remove(taskId)
            desiredTerminalStatus.remove(taskId)
        }
    }

    /**
     * Tasks enqueued from a bare link carry only a host name. When the
     * title, thumbnail, or source is missing, analyze once before the
     * download so the queue and history show the real media. Failure
     * keeps the original specification and never blocks the download.
     */
    private suspend fun refreshMissingMetadata(
        taskId: String,
        spec: DownloadSpec,
        processId: String,
        cookieFile: File?,
        settings: AppSettings,
    ): DownloadSpec {
        if (spec.incognito) return spec
        val metadataMissing = MediaTitles.isPlaceholder(spec.title, spec.url) ||
            spec.thumbnailUrl.isBlank() ||
            spec.extractor.isBlank() ||
            spec.mediaId.isBlank()
        if (!metadataMissing) return spec
        val fresh = try {
            withActiveProcess(taskId, "$processId-metadata") {
                engine.probe(
                    url = spec.url,
                    flatPlaylist = false,
                    options = spec.options,
                    cookieFile = cookieFile,
                    processId = "$processId-metadata",
                    potProvider = engine.potProviderInjection(
                        settings = settings,
                        url = spec.url,
                        extractor = spec.extractor,
                        options = spec.options,
                        incognito = spec.incognito,
                    ),
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: EngineCanceledException) {
            throw error
        } catch (_: Exception) {
            return spec
        }
        val refreshed = spec.copy(
            title = MediaTitles.resolve(
                spec.title,
                spec.url,
                fresh.title,
                MediaTitles.fromDescription(fresh.description),
            ),
            thumbnailUrl = fresh.thumbnailUrl.ifBlank { spec.thumbnailUrl },
            extractor = fresh.extractor.ifBlank { spec.extractor },
            mediaId = fresh.id.ifBlank { spec.mediaId },
            uploader = fresh.uploader.ifBlank { fresh.channel }.ifBlank { spec.uploader },
            durationSeconds = fresh.durationSeconds.takeIf { it > 0 }
                ?: spec.durationSeconds,
        )
        if (refreshed == spec) return spec
        stateStore.updateIfStatus(
            taskId,
            setOf(TaskStatus.RUNNING, TaskStatus.PROBING),
        ) {
            it.copy(
                specJson = json.encodeToString(refreshed),
                title = refreshed.title,
                thumbnailUrl = refreshed.thumbnailUrl,
                extractor = refreshed.extractor,
                mediaId = refreshed.mediaId,
            )
        }
        return refreshed
    }

    private suspend fun downloadWithRetries(
        taskId: String,
        spec: DownloadSpec,
        processId: String,
        outputTemplate: String,
        cookieFile: File?,
        settings: AppSettings,
        lyrics: LyricsResult? = null,
    ): Pair<EngineResult, DownloadSpec> {
        val attempt = DownloadAttemptState(spec)
        var lastNotificationWrite = 0L
        val reporter = TaskProgressReporter(
            applyProgress = { progress ->
                val updated = stateStore.updateProgress(
                    taskId = taskId,
                    phase = progress.phase.name,
                    progressPercent = progress.percent,
                    downloadedBytes = progress.downloadedBytes,
                    totalBytes = progress.totalBytes,
                    speedBytesPerSecond = progress.speedBytesPerSecond,
                    etaSeconds = progress.etaSeconds,
                )
                val now = System.currentTimeMillis()
                if (updated && !notificationOwnerActive &&
                    now - lastNotificationWrite >= 1000 &&
                    settings.notificationsEnabled
                ) {
                    lastNotificationWrite = now
                    notifications.showActive(database.downloadTasks().getNotificationState())
                }
            },
            onError = { error ->
                lastBackgroundError = error.redactedMessage()
            },
            applyLogs = { lines ->
                logBatch(
                    taskId,
                    "engine",
                    lines.filter { !it.startsWith(CommandBuilder.PROGRESS_PREFIX) },
                    spec.incognito,
                )
            },
        )
        // Writers are supervised so a progress/log write failure cannot
        // cancel the download itself. A manually created SupervisorJob
        // scope must not be used here: it never completes on its own and
        // would hang the enclosing scope after a successful download.
        return supervisorScope {
            reporter.start(this)
            try {
                while (true) {
                    val attemptProcessId = when {
                        attempt.musicMetadataRetried -> "$processId-musicless"
                        attempt.freshRetries > 0 -> "$processId-fresh${attempt.freshRetries}"
                        attempt.engineUpdateRetried -> "$processId-engine"
                        attempt.potProviderRetried -> "$processId-potless"
                        else -> processId
                    }
                    // Resolved per attempt from the current settings,
                    // never from the stored specification, so toggling
                    // the provider affects queued tasks when they run.
                    val attemptSettings = try {
                        currentSettings()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        settings
                    }
                    val potProvider = if (attempt.potProviderDisabled) {
                        null
                    } else {
                        engine.potProviderInjection(
                            settings = attemptSettings,
                            url = attempt.currentSpec.url,
                            extractor = attempt.currentSpec.extractor,
                            options = attempt.currentSpec.options,
                            incognito = attempt.currentSpec.incognito ||
                                attemptSettings.incognito,
                        )
                    }
                    try {
                        val result = withActiveProcess(taskId, attemptProcessId) {
                            engine.download(
                                spec = attempt.currentSpec,
                                processId = attemptProcessId,
                                context = CommandContext(
                                    outputTemplate = outputTemplate,
                                    cookieFile = cookieFile,
                                    potProvider = potProvider,
                                    lyrics = if (attempt.musicMetadataRetried) null else lyrics,
                                    includeMusicMetadata = !attempt.musicMetadataRetried,
                                ),
                                onProgress = { progress ->
                                    if (progress.downloadedBytes > 0) {
                                        attempt.mediaBytesSeen = true
                                    }
                                    reporter.onProgress(progress)
                                },
                                onLog = reporter::onLog,
                            )
                        }
                        return@supervisorScope result to attempt.currentSpec
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: EngineCanceledException) {
                        throw error
                    } catch (error: Exception) {
                        if (error.isProgrammingError()) throw error
                        val classified = when (error) {
                            is EngineExecutionException ->
                                ErrorClassifier.classify(error.output, error.exitCode)
                            else -> ErrorClassifier.classifyLocal(error)
                        }
                        val musicEntries = CommandBuilder.musicMetadataEntries(
                            attempt.currentSpec.options,
                            lyrics,
                        )
                        val outputText = (error as? EngineExecutionException)
                            ?.output.orEmpty()
                        if (!attempt.musicMetadataRetried && musicEntries.isNotEmpty() &&
                            desiredTerminalStatus[taskId] == null &&
                            (classified.kind == ErrorKind.POST_PROCESSING ||
                                "[Metadata]" in outputText ||
                                "Adding metadata" in outputText)
                        ) {
                            attempt.musicMetadataRetried = true
                            log(
                                taskId,
                                "warning",
                                "Embedding music metadata failed. " +
                                    "Retrying once without it.",
                                spec.incognito,
                            )
                            continue
                        }
                        if (DownloadRetryPolicy.shouldRetryWithoutPotProvider(
                                usedPotProvider = potProvider != null,
                                alreadyRetried = attempt.potProviderRetried,
                                mediaBytesSeen = attempt.mediaBytesSeen,
                                stopRequested = desiredTerminalStatus[taskId] != null,
                                classified = classified,
                                output = (error as? EngineExecutionException)
                                    ?.output.orEmpty(),
                            )
                        ) {
                            attempt.potProviderRetried = true
                            attempt.potProviderDisabled = true
                            log(
                                taskId,
                                "warning",
                                "PO token provider failed. " +
                                    "Retrying once without it.",
                                spec.incognito,
                            )
                            continue
                        }
                        when (
                            val decision = DownloadRetryPolicy.decide(
                                classified = classified,
                                freshRetries = attempt.freshRetries,
                                engineUpdateRetried = attempt.engineUpdateRetried,
                                stopRequested = desiredTerminalStatus[taskId] != null,
                            )
                        ) {
                            DownloadRetryPolicy.Decision.EngineUpdate -> {
                                attempt.engineUpdateRetried = true
                                if (activeCount() > 1) throw error
                                log(
                                    taskId,
                                    "warning",
                                    "Updating the download engine and retrying once.",
                                    spec.incognito,
                                )
                                val freshness = engine.ensureFresh(
                                    settings.updateChannel,
                                    force = true,
                                )
                                persistEngineVersion(freshness)
                                if (!freshness.canRetryAfterEngineUpdate) {
                                    log(taskId, "error", freshness.message, spec.incognito)
                                    throw error
                                }
                                log(taskId, "info", freshness.message, spec.incognito)
                            }
                            is DownloadRetryPolicy.Decision.Fresh -> {
                                attempt.freshRetries = decision.retryNumber
                                log(
                                    taskId,
                                    "warning",
                                    if (decision.finalRetry) {
                                        "Media URL rejected. Re-analyzing and trying a compatible format " +
                                            "(attempt ${attempt.freshRetries} of ${ErrorClassifier.MAX_FRESH_RETRIES})."
                                    } else {
                                        "Media URL rejected. Re-analyzing for fresh formats " +
                                            "(attempt ${attempt.freshRetries} of ${ErrorClassifier.MAX_FRESH_RETRIES})."
                                    },
                                    spec.incognito,
                                )
                                val probeProcessId = "$processId-probe${attempt.freshRetries}"
                                val fresh = withActiveProcess(taskId, probeProcessId) {
                                    engine.probe(
                                        url = attempt.currentSpec.url,
                                        flatPlaylist = false,
                                        options = attempt.currentSpec.options,
                                        cookieFile = cookieFile,
                                        processId = probeProcessId,
                                        potProvider = potProvider,
                                    )
                                }
                                attempt.currentSpec = DownloadRetryPolicy.refreshedSpec(
                                    current = attempt.currentSpec,
                                    fresh = fresh,
                                    finalRetry = decision.finalRetry,
                                )
                                val refreshed = attempt.currentSpec.scrubbedForIncognito()
                                stateStore.updateIfStatus(
                                    taskId,
                                    setOf(TaskStatus.RUNNING, TaskStatus.PROBING),
                                ) {
                                    it.withIncognitoScrub(
                                        json.encodeToString(refreshed),
                                        terminal = false,
                                    ).copy(
                                        title = if (refreshed.incognito) {
                                            ""
                                        } else {
                                            refreshed.title.ifBlank { it.title }
                                        },
                                        thumbnailUrl = if (refreshed.incognito) {
                                            ""
                                        } else {
                                            refreshed.thumbnailUrl.ifBlank { it.thumbnailUrl }
                                        },
                                    )
                                }
                            }
                            DownloadRetryPolicy.Decision.Fail -> throw error
                        }
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                throw IllegalStateException("Download loop ended without a result.")
            } finally {
                withContext(NonCancellable) { reporter.closeAndJoin() }
            }
        }
    }

    private suspend fun publishResult(
        taskId: String,
        currentSpec: DownloadSpec,
        result: EngineResult,
        settings: AppSettings,
    ): Boolean {
        stateStore.updateIfStatus(taskId, setOf(TaskStatus.RUNNING, TaskStatus.PROBING)) {
            it.copy(
                phase = DownloadPhase.PUBLISHING.name,
                progressPercent = 100f,
                speedBytesPerSecond = 0,
                etaSeconds = 0,
            )
        }
        // Capture a local frame/cover from the finished file before
        // publishing deletes the task directory. Remote social
        // thumbnail addresses expire; the local copy keeps queue,
        // history, and detail recognizable. Incognito tasks store no
        // image, matching their scrubbed title and thumbnail.
        val capturedThumbnail = if (currentSpec.incognito) {
            ""
        } else {
            withContext(Dispatchers.IO) {
                primaryMediaFile(
                    storagePublisher.taskDirectory(taskId),
                    result.outputPaths,
                )?.let { localThumbnails.capture(taskId, it) }.orEmpty()
            }
        }
        val publishedFiles = try {
            publisher.publish(taskId, currentSpec, result)
        } catch (error: Exception) {
            localThumbnails.delete(taskId)
            throw error
        }
        val primary = publishedFiles.first()
        val localThumbnailPath = capturedThumbnail.ifBlank {
            if (currentSpec.incognito) {
                ""
            } else {
                withContext(Dispatchers.IO) {
                    localThumbnails.capture(taskId, primary.uri)
                }
            }
        }
        // A published file always names the task: probe failures and
        // title-less social metadata fall back to the output file
        // name instead of leaving an untitled history entry.
        val resolvedTitle = if (currentSpec.incognito) {
            ""
        } else {
            MediaTitles.resolve(
                currentSpec.title,
                currentSpec.url,
                MediaTitles.fromOutputName(primary.name),
            )
        }
        val completedSpec = currentSpec.copy(title = resolvedTitle)
        val now = System.currentTimeMillis()
        val completed = stateStore.updateIfStatus(
            taskId,
            setOf(TaskStatus.RUNNING, TaskStatus.PROBING),
        ) {
            terminalScrubbed(
                it.copy(
                    status = TaskStatus.COMPLETED.name,
                    phase = DownloadPhase.COMPLETED.name,
                    progressPercent = 100f,
                    downloadedBytes = primary.sizeBytes,
                    totalBytes = primary.sizeBytes,
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                    processId = "",
                    outputUri = primary.uri.toString(),
                    publishedUris = publishedFiles.joinToString("\n") {
                        it.uri.toString()
                    },
                    outputName = primary.name,
                    outputMimeType = primary.mimeType,
                    outputSizeBytes = primary.sizeBytes,
                    completedAtMillis = now,
                    title = if (it.incognito) "" else resolvedTitle,
                    localThumbnailPath = if (it.incognito) {
                        ""
                    } else {
                        localThumbnailPath
                    },
                    specJson = if (it.incognito) {
                        it.specJson
                    } else {
                        json.encodeToString(completedSpec)
                    },
                ),
            )
        } ?: run {
            // Cancel and remove-with-delete roll published files back
            // so no destination is left without a task row pointing at
            // it. Other lost commits keep them for adoption.
            val desired = desiredTerminalStatus[taskId]
            val currentStatus = database.downloadTasks().getById(taskId)?.status
            val rollBack = taskId !in keepPublishedOnRemove &&
                (desired == TaskStatus.CANCELED ||
                    currentStatus == TaskStatus.CANCELING.name ||
                    currentStatus == null)
            if (rollBack) {
                withContext(NonCancellable) {
                    rollbackPublishedQuietly(taskId, publishedFiles)
                }
                localThumbnails.delete(taskId)
            }
            return false
        }
        // COMPLETED above is the commit point. Everything below is
        // best-effort: a failure here must not flip the task back to
        // FAILED or trigger a re-publish on retry.
        runCatchingCancellablePostCommit {
            publisher.recordAndCleanUp(taskId, completedSpec, now)
        }
        runCatchingCancellablePostCommit {
            log(
                taskId,
                "info",
                "Saved ${primary.name} (${primary.sizeBytes} bytes).",
                currentSpec.incognito,
            )
        }
        if (settings.notificationsEnabled) {
            runCatchingCancellablePostCommit {
                notifications.showCompleted(completed)
            }
        }
        return true
    }

    /**
     * Runs a post-commit step, swallowing ordinary failures (already
     * committed state stands) while still propagating cancellation and
     * programming errors.
     */
    private suspend fun runCatchingCancellablePostCommit(block: suspend () -> Unit) {
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error.isProgrammingError()) throw error
        }
    }

    private suspend fun handleEngineCanceled(taskId: String, incognito: Boolean) {
        when (desiredTerminalStatus.remove(taskId)) {
            TaskStatus.PAUSED -> {
                stateStore.updateIfStatus(
                    taskId,
                    setOf(
                        TaskStatus.RUNNING,
                        TaskStatus.PROBING,
                        TaskStatus.QUEUED,
                        TaskStatus.SCHEDULED,
                    ),
                ) {
                    it.copy(
                        status = TaskStatus.PAUSED.name,
                        phase = DownloadPhase.QUEUED.name,
                        processId = "",
                        speedBytesPerSecond = 0,
                        etaSeconds = 0,
                    )
                }
                log(taskId, "info", "Download paused. Partial files were kept.", incognito)
            }
            TaskStatus.CANCELED -> finishCanceled(taskId)
            else -> {
                stateStore.updateIfStatus(
                    taskId,
                    setOf(TaskStatus.RUNNING, TaskStatus.PROBING, TaskStatus.CANCELING),
                ) {
                    it.copy(
                        status = TaskStatus.INTERRUPTED.name,
                        phase = DownloadPhase.QUEUED.name,
                        processId = "",
                        speedBytesPerSecond = 0,
                        etaSeconds = 0,
                    )
                }
            }
        }
    }

    /** Settles a pause/cancel request that arrived outside engine execution. */
    private suspend fun finishDesired(taskId: String) {
        when (desiredTerminalStatus.remove(taskId)) {
            TaskStatus.PAUSED -> {
                stateStore.updateIfStatus(
                    taskId,
                    setOf(
                        TaskStatus.RUNNING,
                        TaskStatus.PROBING,
                        TaskStatus.QUEUED,
                        TaskStatus.SCHEDULED,
                    ),
                ) {
                    it.copy(
                        status = TaskStatus.PAUSED.name,
                        phase = DownloadPhase.QUEUED.name,
                        processId = "",
                        speedBytesPerSecond = 0,
                        etaSeconds = 0,
                    )
                }
            }
            TaskStatus.CANCELED -> finishCanceled(taskId)
            else -> Unit
        }
    }

    private suspend fun handleFailure(
        taskId: String,
        claimed: DownloadTaskEntity,
        spec: DownloadSpec,
        settings: AppSettings,
        attempt: Int,
        cookieProfileId: String?,
        error: Throwable,
    ) {
        if (desiredTerminalStatus[taskId] != null) {
            finishDesired(taskId)
            return
        }
        val classified = when {
            error.isProgrammingError() -> ClassifiedError(
                kind = ErrorKind.UNKNOWN,
                message = "The download failed. Open the task log for details.",
                technicalDetail = error.redactedMessage(2000),
            )
            error is EngineExecutionException ->
                ErrorClassifier.classify(error.output, error.exitCode)
            else -> ErrorClassifier.classifyLocal(error)
        }
        if (classified.kind == ErrorKind.COOKIE_INVALID && cookieProfileId != null) {
            cookieVault.markStatus(cookieProfileId, "needs-login")
        }
        val shouldRetry = DownloadRetryPolicy.shouldAutoRetry(
            classified = classified,
            attempt = attempt,
            autoRetryEnabled = settings.autoRetry,
            maxAutoRetries = settings.maxAutoRetries,
            stopRequested = desiredTerminalStatus[taskId] != null,
        )
        if (shouldRetry) {
            val delayMillis = DownloadRetryPolicy.autoRetryDelayMillis(attempt)
            val scheduled = stateStore.updateIfStatus(
                taskId,
                setOf(TaskStatus.RUNNING, TaskStatus.PROBING),
            ) {
                it.copy(
                    status = TaskStatus.SCHEDULED.name,
                    phase = DownloadPhase.QUEUED.name,
                    processId = "",
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                    errorKind = classified.kind.name,
                    errorMessage = classified.message,
                    scheduledAtMillis = System.currentTimeMillis() + delayMillis,
                )
            }
            if (scheduled != null) {
                log(
                    taskId,
                    "warning",
                    "${classified.message} Automatic retry scheduled.",
                    spec.incognito,
                )
                // Persistent wakeup first: process death must not lose
                // the retry. The in-process delay below is a fast path.
                refreshQueueWakeup()
                lateinit var retryJob: Job
                retryJob = scope.launch {
                    delay(delayMillis)
                    retryJobs.remove(taskId, retryJob)
                    database.downloadTasks().releaseDueScheduled(System.currentTimeMillis())
                    startService()
                }
                retryJobs[taskId]?.cancel()
                retryJobs[taskId] = retryJob
            }
            return
        }
        val latest = database.downloadTasks().getById(taskId) ?: claimed
        val latestStatus = TaskTransitions.parse(latest.status)
        if (latestStatus != null && latestStatus in TaskTransitions.terminal) {
            // Failure after the completed commit point (archive, log, or
            // notification) must not overwrite the terminal state.
            log(
                taskId,
                "warning",
                "Post-download step failed: ${error.redactedMessage()}",
                spec.incognito,
            )
            return
        }
        if (failTask(latest, classified) && settings.notificationsEnabled) {
            database.downloadTasks().getById(taskId)?.let(notifications::showFailed)
        }
    }

    private suspend fun ensureEngineFresh(
        taskId: String,
        settings: AppSettings,
        incognito: Boolean,
    ) {
        val version = engine.version()
        if (!YtDlpEngine.isStale(version)) return
        if (!settings.autoCheckEngineUpdates && !settings.autoUpdateEngine) {
            log(
                taskId,
                "warning",
                "Download engine is outdated ($version) and automatic engine updates are off. " +
                    "Update it in Settings if downloads fail.",
                incognito,
            )
            return
        }
        stateStore.updateIfStatus(taskId, setOf(TaskStatus.RUNNING)) {
            it.copy(phase = DownloadPhase.PROBING.name)
        }
        log(taskId, "info", "Updating download engine ($version) before downloading.", incognito)
        val freshness = engine.ensureFresh(settings.updateChannel)
        persistEngineVersion(freshness)
        log(
            taskId,
            if (freshness.status == EngineFreshnessStatus.FAILED) "warning" else "info",
            freshness.message,
            incognito,
        )
        stateStore.updateIfStatus(taskId, setOf(TaskStatus.RUNNING)) {
            it.copy(phase = DownloadPhase.DOWNLOADING.name)
        }
    }

    private suspend fun persistEngineVersion(freshness: EngineFreshnessResult) {
        updateSettings {
            it.copy(
                engineVersion = freshness.versionAfter,
                engineLastCheckedMillis = System.currentTimeMillis(),
                engineLastUpdatedMillis = if (
                    freshness.status == EngineFreshnessStatus.UPDATED
                ) {
                    System.currentTimeMillis()
                } else {
                    it.engineLastUpdatedMillis
                },
            )
        }
    }

    private suspend fun rollbackManifestQuietly(taskId: String): Boolean =
        try {
            storagePublisher.rollbackManifest(taskId)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            lastBackgroundError = error.redactedMessage()
            false
        }

    private suspend fun rollbackPublishedQuietly(
        taskId: String,
        published: List<com.wyzro.cassandra.core.storage.PublishedFile>,
    ): Boolean = try {
        publisher.rollback(taskId, published)
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        lastBackgroundError = error.redactedMessage()
        false
    }

    private suspend fun finishCanceled(
        taskId: String,
        deletePartialFiles: Boolean? = null,
    ) {
        val deletePartial = (deletePartialRequests.remove(taskId) ?: false) ||
            (deletePartialFiles ?: false)
        val updated = stateStore.updateIfStatus(taskId, TaskTransitions.cancelable) {
            terminalScrubbed(
                it.copy(
                    status = TaskStatus.CANCELED.name,
                    phase = DownloadPhase.QUEUED.name,
                    processId = "",
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                    completedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
        val status = updated?.status
            ?: database.downloadTasks().getById(taskId)?.status
        var rolledBack = true
        if (status == TaskStatus.CANCELED.name &&
            taskId !in keepPublishedOnRemove
        ) {
            // Covers cancellation that interrupted publish itself, where
            // adopted destinations from an earlier attempt may remain.
            rolledBack = withContext(NonCancellable) {
                rollbackManifestQuietly(taskId)
            }
        }
        if (deletePartial && status == TaskStatus.CANCELED.name && rolledBack) {
            storagePublisher.deleteTaskFiles(taskId)
        }
    }

    private suspend fun failTask(
        task: DownloadTaskEntity,
        classified: ClassifiedError,
    ): Boolean {
        val updated = stateStore.updateIfStatus(
            task.id,
            setOf(TaskStatus.RUNNING, TaskStatus.PROBING, TaskStatus.QUEUED),
        ) {
            terminalScrubbed(
                it.copy(
                    status = TaskStatus.FAILED.name,
                    phase = DownloadPhase.FAILED.name,
                    processId = "",
                    speedBytesPerSecond = 0,
                    etaSeconds = 0,
                    errorKind = classified.kind.name,
                    errorMessage = classified.message,
                    completedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
        if (updated != null && classified.technicalDetail.isNotBlank()) {
            log(task.id, "error", classified.technicalDetail, task.incognito)
        }
        return updated != null
    }

    /**
     * Terminal incognito tasks keep no URL, title, thumbnail, extractor,
     * media ID, or output name in persisted state. The downloaded file stays
     * reachable through its output URI until cleanup removes the row.
     */
    private fun terminalScrubbed(task: DownloadTaskEntity): DownloadTaskEntity {
        if (!task.incognito) return task
        val spec = runCatching { json.decodeFromString<DownloadSpec>(task.specJson) }.getOrNull()
        val scrubbedSpec = (spec?.copy(incognito = true)
            ?: DownloadSpec(url = "", incognito = true))
            .scrubbedForIncognito(terminal = true)
        return task.withIncognitoScrub(json.encodeToString(scrubbedSpec), terminal = true)
    }

    private suspend fun log(taskId: String, level: String, message: String, incognito: Boolean) {
        logBatch(taskId, level, listOf(message), incognito)
    }

    private suspend fun logBatch(
        taskId: String,
        level: String,
        messages: List<String>,
        incognito: Boolean,
    ) {
        if (incognito) return
        val now = System.currentTimeMillis()
        val logs = messages.mapNotNull { message ->
            val clean = Redaction.redact(message.trim()).take(4000)
            if (clean.isBlank()) {
                null
            } else {
                TaskLogEntity(
                    taskId = taskId,
                    level = level,
                    message = clean,
                    createdAtMillis = now,
                )
            }
        }
        if (logs.isEmpty()) return
        stateStore.insertLogsIfTaskExists(logs, TaskProgressReporter.LOG_CAP_PER_TASK)
    }

    private suspend fun <T> withActiveProcess(
        taskId: String,
        processId: String,
        block: suspend () -> T,
    ): T {
        val processes = activeProcessIds.computeIfAbsent(taskId) {
            Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
        }
        processes.add(processId)
        try {
            return block()
        } finally {
            processes.remove(processId)
        }
    }

    private fun destroyActiveProcesses(taskId: String, databaseProcessId: String) {
        val processIds = activeProcessIds[taskId]?.toList().orEmpty().toMutableSet()
        if (databaseProcessId.isNotBlank()) processIds += databaseProcessId
        processIds.forEach { engine.cancel(it) }
    }

    internal data class NetworkSnapshot(
        val hasInternet: Boolean,
        val wifiAvailable: Boolean,
        val metered: Boolean,
        val charging: Boolean,
    )

    internal fun networkSnapshot(): NetworkSnapshot {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        val network = connectivity?.activeNetwork
        val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
        val battery = appContext.getSystemService(BatteryManager::class.java)
        return NetworkSnapshot(
            hasInternet = capabilities?.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET,
            ) == true,
            wifiAvailable = capabilities?.hasTransport(
                NetworkCapabilities.TRANSPORT_WIFI,
            ) == true,
            metered = capabilities?.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
            ) != true,
            charging = battery?.isCharging == true,
        )
    }

    /** Why [task] cannot run under [snapshot], or null when it can. */
    internal fun blockedReason(
        task: DownloadTaskEntity,
        meteredAllowed: Boolean,
        snapshot: NetworkSnapshot,
        nowMillis: Long = System.currentTimeMillis(),
    ): QueueBlockReason? = when {
        task.status == TaskStatus.SCHEDULED.name &&
            task.scheduledAtMillis > nowMillis -> QueueBlockReason.SCHEDULED
        !snapshot.hasInternet -> QueueBlockReason.NO_NETWORK
        task.wifiOnly && !snapshot.wifiAvailable -> QueueBlockReason.WAITING_FOR_WIFI
        !meteredAllowed && snapshot.metered -> QueueBlockReason.METERED_NETWORK
        task.chargingOnly && !snapshot.charging -> QueueBlockReason.WAITING_FOR_CHARGING
        else -> null
    }

    private suspend fun runnableQueued(
        limit: Int,
        settings: AppSettings,
    ): List<DownloadTaskEntity> {
        canRunCheck?.let { check ->
            // Test seam only; production filtering is the SQL query below.
            return database.downloadTasks().getQueued(limit = 500)
                .filter { check(it, settings.meteredAllowed) }
                .take(limit)
        }
        val snapshot = networkSnapshot()
        return database.downloadTasks().getRunnableQueued(
            limit = limit,
            hasInternet = snapshot.hasInternet,
            wifiAvailable = snapshot.wifiAvailable,
            charging = snapshot.charging,
            meteredBlocked = !settings.meteredAllowed && snapshot.metered,
        )
    }
}

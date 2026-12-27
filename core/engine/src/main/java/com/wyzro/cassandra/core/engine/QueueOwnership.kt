package com.wyzro.cassandra.core.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteConstraintException
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import androidx.room.withTransaction
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.activeIdentityKey
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.QueueBlockReason
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.model.withoutSecrets
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.core.util.StorageBudgetExceededException
import com.wyzro.cassandra.core.util.redactedMessage
import com.wyzro.cassandra.core.util.sha256Hex
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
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

/** Explicit result of one queue-owner pass. */
enum class QueueOutcome {
    /** No queued or running work remains. */
    DRAINED,

    /** Queued work remains but constraints (network, Wi-Fi, charging) block it. */
    BLOCKED,

    /** A foreground-service timeout halted the queue; work may remain. */
    HALTED,
}

internal data class NetworkSnapshot(
    val hasInternet: Boolean,
    val wifiAvailable: Boolean,
    val metered: Boolean,
    val charging: Boolean,
)

/**
 * Owns the download queue: admission, the single-owner drain loop and its
 * handoff between owners, constraint wakeups, and the timeout halt. Task
 * bodies run through [taskRunner]; shared mutable state lives in [registry].
 */
internal class QueueOwnership(
    private val appContext: Context,
    private val database: CassandraDatabase,
    private val registry: TaskRuntimeRegistry,
    private val stateStore: TaskStateStore,
    private val scope: CoroutineScope,
    private val json: Json,
    private val canRunCheck: ((DownloadTaskEntity, Boolean) -> Boolean)?,
    private val serviceStarter: () -> Unit,
    private val currentSettings: suspend () -> AppSettings,
    private val settingsFlow: Flow<AppSettings>,
    private val wakeupScheduler: ((
        scheduledAtMillis: Long,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
    ) -> Unit)?,
    private val wakeupCanceler: (() -> Unit)?,
    private val recoveryGate: RecoveryGate,
    private val taskRunner: () -> TaskRunner,
    private val recordBackgroundError: (String?) -> Unit,
) {
    private val queueMutex = Mutex()
    private val enqueueMutex = Mutex()
    private val queueStateLock = Any()

    private companion object {
        const val MAX_SETTINGS_RETRY_DELAY_MILLIS = 30_000L
    }
    private val queueHalted = AtomicBoolean(false)

    // Guarded by queueStateLock so the last-owner decrement and the
    // orphan snapshot are atomic against a new owner launching jobs.
    @Volatile
    private var queueOwners = 0
    private val _queueGeneration = MutableStateFlow(0L)

    /** Bumped on every enqueue/resume/wakeup so owners recheck before stopping. */
    val queueGeneration: StateFlow<Long> = _queueGeneration.asStateFlow()

    private val constraintWakeupsRegistered = AtomicBoolean(false)
    private val wakeCheckInFlight = AtomicBoolean(false)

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
            try {
                enqueueNow(specs, scheduledAtMillis, wifiOnly, chargingOnly)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                recordBackgroundError(error.message)
                return@launch
            }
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
    ): List<String> = enqueueMutex.withLock {
        enqueueNowLocked(specs, scheduledAtMillis, wifiOnly, chargingOnly)
    }

    private suspend fun enqueueNowLocked(
        specs: List<DownloadSpec>,
        scheduledAtMillis: Long,
        wifiOnly: Boolean?,
        chargingOnly: Boolean?,
    ): List<String> {
        recoveryGate.ensureRecovered()
        specs.forEach { spec ->
            Arguments.validateOptions(spec.options)?.let {
                throw IllegalArgumentException(it)
            }
        }
        val settings = currentSettings()
        if (settings.storageBudgetGb > 0) {
            val totals = database.downloadTasks().getStorageTotals()
            if (LibraryInsights.storageBudgetExceeded(
                    budgetGb = settings.storageBudgetGb,
                    downloadedBytes = totals.downloadedBytes + totals.partialBytes,
                    queuedEstimateBytes = totals.queuedEstimateBytes,
                )
            ) {
                throw StorageBudgetExceededException()
            }
        }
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
                            // An estimate is accounting, not identity:
                            // the same download must dedupe regardless.
                            estimatedBytes = 0,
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
                    estimatedBytes = persistedSpec.estimatedBytes,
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
        // An active owner rechecks the queue on every generation bump
        // and schedules the wakeup itself when it exits (DRAINED and
        // BLOCKED paths). Enqueuing here would replace the running
        // scheduled worker and strand its tasks as INTERRUPTED.
        val owned = synchronized(queueStateLock) { queueOwners > 0 }
        if (owned) return
        scheduleQueueWakeup()
    }

    private suspend fun scheduleQueueWakeup() {
        val scheduler = wakeupScheduler ?: return
        val next = database.downloadTasks().nextScheduledAtMillis()
        if (next == null) {
            wakeupCanceler?.invoke()
        } else {
            val needs = database.downloadTasks().queueConstraintNeeds()
            val meteredAllowed = try {
                currentSettings().meteredAllowed
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                true
            }
            scheduler(
                next,
                needs.needsWifi || !meteredAllowed,
                needs.needsCharging,
            )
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
            recoveryGate.ensureRecovered()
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
                val activeJobs = registry.jobs.values.count { it.isActive }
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
                    // Future SCHEDULED work may remain: leave exactly
                    // one persistent wakeup for it before exiting.
                    scheduleQueueWakeup()
                    return QueueOutcome.DRAINED
                }
                // Queued work remains but constraints block it. Register a
                // persistent constraint wakeup so the queue restarts when
                // network/charging allows, even after process death; the
                // in-process callbacks cover the live case.
                val needs = database.downloadTasks().queueConstraintNeeds()
                wakeupScheduler?.invoke(
                    System.currentTimeMillis(),
                    needs.needsWifi || !settings.meteredAllowed,
                    needs.needsCharging,
                )
                return QueueOutcome.BLOCKED
            }
        } finally {
            if (acquired) queueMutex.unlock()
            val orphaned = synchronized(queueStateLock) {
                queueOwners -= 1
                if (queueOwners == 0) {
                    registry.jobs.filterValues { it.isActive }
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
        if (registry.jobs[taskId]?.isActive == true) return false
        lateinit var job: Job
        job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                taskRunner().run(taskId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                recordBackgroundError(error.redactedMessage())
                if (registry.desiredTerminalStatus[taskId] == null) {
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
                registry.jobs.remove(taskId, job)
                notifyQueueChanged()
            }
        }
        registry.jobs[taskId] = job
        job.start()
        true
    }

    /**
     * Task registry.jobs are refcounted by queue owners (foreground service and
     * scheduled worker). When the last owner goes away with registry.jobs still
     * active, the registry.jobs are canceled and their engine processes destroyed
     * instead of running on without foreground protection.
     */
    private fun cancelOrphanedJobs(orphaned: Map<String, Job>) {
        if (orphaned.isEmpty()) return
        orphaned.keys.forEach { taskId ->
            registry.cancelActiveProcesses(taskId)
        }
        orphaned.values.forEach { it.cancel() }
        // Settle state after the registry.jobs actually end, like the timeout path,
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
                val current = registry.jobs[taskId]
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
        scope.launch { collectSettingsWakeups(settingsFlow) }
    }

    suspend fun collectSettingsWakeups(
        settings: Flow<AppSettings>,
        retryDelayMillis: Long = 1_000,
    ) {
        var retryDelay = retryDelayMillis
        while (true) {
            try {
                settings.distinctUntilChanged().collect {
                    retryDelay = retryDelayMillis
                    notifyQueueChanged()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                recordBackgroundError(error.redactedMessage())
                delay(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(MAX_SETTINGS_RETRY_DELAY_MILLIS)
            }
        }
    }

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

    /**
     * Foreground-service timeout: halt the queue, destroy engine processes,
     * cancel and join the task registry.jobs, and only then mark the still-running
     * tasks interrupted. Idempotent; tasks that completed during the join
     * keep their terminal state.
     */
    suspend fun stopActiveTasksForTimeout() {
        val snapshot = synchronized(queueStateLock) {
            queueHalted.set(true)
            registry.jobs.filterValues { it.isActive }
        }
        snapshot.keys.forEach { taskId ->
            val processId = database.downloadTasks().getById(taskId)?.processId.orEmpty()
            registry.destroyActiveProcesses(taskId, processId)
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

    fun networkSnapshot(): NetworkSnapshot {
        val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
        val network = connectivity?.activeNetwork
        val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
        val battery = appContext.getSystemService(BatteryManager::class.java)
        return NetworkSnapshot(
            hasInternet = capabilities?.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET,
            ) == true,
            // wifiOnly also accepts Ethernet: WorkManager's UNMETERED
            // constraint already allows it, and rejecting it here only
            // caused wakeup loops on unmetered wired networks.
            wifiAvailable = capabilities?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            } == true,
            metered = capabilities?.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_NOT_METERED,
            ) != true,
            charging = battery?.isCharging == true,
        )
    }

    /** Why [task] cannot run under [snapshot], or null when it can. */
    fun blockedReason(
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

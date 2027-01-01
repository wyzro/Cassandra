package com.wyzro.cassandra.core.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteConstraintException
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import androidx.room.withTransaction
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.data.activeIdentityKey
import com.wyzro.cassandra.core.model.DeviceState
import com.wyzro.cassandra.core.model.DownloadGuard
import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.PreflightException
import com.wyzro.cassandra.core.model.QueueBlockReason
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import com.wyzro.cassandra.core.model.scrubbedForIncognito
import com.wyzro.cassandra.core.model.withNumericRangesClamped
import com.wyzro.cassandra.core.model.withoutSecrets
import com.wyzro.cassandra.core.settings.AppSettings
import com.wyzro.cassandra.core.storage.StoragePublisher
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.LibraryInsights
import com.wyzro.cassandra.core.util.StorageBudgetExceededException
import com.wyzro.cassandra.core.util.redactedMessage
import com.wyzro.cassandra.core.util.sha256Hex
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withTimeoutOrNull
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
    val validated: Boolean = false,
    val wifiAvailable: Boolean,
    val metered: Boolean,
    val charging: Boolean,
    val batteryPercent: Int? = null,
    val thermalStatus: Int = 0,
    val availableBytes: Long? = null,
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
        unmeteredOnly: Boolean,
        chargingOnly: Boolean,
    ) -> Unit)?,
    private val wakeupCanceler: (() -> Unit)?,
    private val recoveryGate: RecoveryGate,
    private val storagePublisher: StoragePublisher,
    private val deviceStateProvider: () -> DeviceState = {
        readDeviceState(appContext)
    },
    private val taskRunner: () -> TaskRunner,
    private val recordBackgroundError: (String?) -> Unit,
    private val onOwnerAcquired: () -> Unit = {},
    private val onOwnerReleased: () -> Unit = {},
) {
    private val queueMutex = Mutex()
    private val enqueueMutex = Mutex()
    private val wakeupMutex = Mutex()
    private val queueStateLock = Any()

    private companion object {
        const val MAX_SETTINGS_RETRY_DELAY_MILLIS = 30_000L

        /** Recheck delay when battery, heat, storage, or folder blocks. */
        const val DEVICE_RECHECK_DELAY_MILLIS = 15 * 60_000L

        /**
         * Recheck delay when only Wi-Fi is missing. The persistent
         * wakeup cannot express Wi-Fi (its network constraint is
         * connected/unmetered), so an immediate wakeup on unmetered
         * cellular would run, find the queue still blocked, and
         * reschedule itself in a churn loop. The live network
         * callback wakes sooner when Wi-Fi actually arrives.
         */
        const val WIFI_RECHECK_DELAY_MILLIS = 5 * 60_000L

        /** Candidates scanned per page so one blocked head cannot starve. */
        const val START_CANDIDATE_LIMIT = 50

        /** Pages scanned per start pass before giving up for now. */
        const val START_CANDIDATE_MAX_SCAN = 500

        /** A manual resume bypasses low battery only while fresh. */
        const val URGENT_EXPIRY_MILLIS = 30L * 60 * 1000
    }

    /**
     * Tasks the user explicitly resumed or retried, with the time of
     * that action. A manual start bypasses the low-battery deferral
     * once and only within [URGENT_EXPIRY_MILLIS]; severe heat,
     * storage, and folder checks still apply. Expired marks are
     * pruned so a resume from days ago cannot bypass a later deferral
     * or leak for tasks that left the queue.
     */
    private val urgentTaskIds = ConcurrentHashMap<String, Long>()

    private fun isUrgent(taskId: String, nowMillis: Long): Boolean {
        val markedAt = urgentTaskIds[taskId] ?: return false
        if (nowMillis - markedAt > URGENT_EXPIRY_MILLIS) {
            urgentTaskIds.remove(taskId, markedAt)
            return false
        }
        return true
    }

    /** Why the last start pass deferred work, for wakeup timing. */
    @Volatile
    private var lastStartBlock: QueueBlockReason? = null

    fun markUrgent(taskId: String) {
        val now = System.currentTimeMillis()
        urgentTaskIds.entries.removeIf {
            now - it.value > URGENT_EXPIRY_MILLIS
        }
        urgentTaskIds[taskId] = now
    }
    private val queueHalted = AtomicBoolean(false)

    // Guarded by queueStateLock so the last-owner decrement and the
    // orphan snapshot are atomic against a new owner launching jobs.
    @Volatile
    private var queueOwners = 0
    private var wakeupRefreshPending = false
    private val _queueGeneration = MutableStateFlow(0L)

    /** Bumped on every enqueue/resume/wakeup so owners recheck before stopping. */
    val queueGeneration: StateFlow<Long> = _queueGeneration.asStateFlow()

    private val constraintWakeupsRegistered = AtomicBoolean(false)
    private val wakeCheckInFlight = AtomicBoolean(false)
    private val lastNetworkReleaseAtMillis =
        java.util.concurrent.atomic.AtomicLong(0)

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
        // Stored defaults or a template may carry numeric options
        // outside today's form ranges; clamp them for the queued
        // task (as execution does for stored tasks) instead of
        // refusing the whole enqueue. Unsafe arguments still fail.
        val clampedSpecs = specs.map { spec ->
            spec.copy(options = spec.options.withNumericRangesClamped())
        }
        clampedSpecs.forEach { spec ->
            Arguments.validateFormOptions(spec.options)?.let {
                throw IllegalArgumentException(it)
            }
        }
        val settings = currentSettings()
        preflightEnqueue(clampedSpecs, settings)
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
            for (originalSpec in clampedSpecs) {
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
                // A fresh enqueue starts with a fresh fallback
                // budget, whatever the source spec recorded.
                val persistedSpec = spec.copy(fallbackStages = emptyList())
                    .scrubbedForIncognito()
                val specJson = json.encodeToString(persistedSpec)
                val specHash = sha256Hex(
                    json.encodeToString(
                        persistedSpec.copy(
                            options = persistedSpec.options.withoutSecrets(),
                            // An estimate is accounting, not identity:
                            // the same download must dedupe regardless.
                            estimatedBytes = 0,
                            fallbackStages = emptyList(),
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
     * Refuses a batch before it enters the queue when a link cannot
     * be downloaded, the destination folder is gone or unwritable,
     * or free space cannot hold the estimated downloads plus the
     * storage reserve. Network, battery, and heat do not refuse
     * enqueue; they defer the start with a visible queue reason.
     */
    private suspend fun preflightEnqueue(
        specs: List<DownloadSpec>,
        settings: AppSettings,
    ) {
        if (specs.isEmpty()) return
        // Dedupe the batch (first occurrence wins, order kept)
        // before accounting: copies that will resolve to one task
        // must not double-count against the storage reserve.
        val deduped = specs.distinctBy { spec ->
            listOf(
                spec.url,
                spec.extractor,
                spec.mediaId,
                spec.destinationUri,
                spec.options.withoutSecrets().toString(),
            )
        }
        val destinations = deduped.map { spec ->
            when {
                spec.destinationUri.isBlank() ->
                    settings.destinationFor(spec.options.mode)
                spec.destinationUri == settings.destinationUri ->
                    settings.destinationFor(spec.options.mode)
                else -> spec.destinationUri
            }
        }.distinct()
        val (destinationWritable, availableBytes) =
            withContext(Dispatchers.IO) {
                val writable = destinations
                    .map { storagePublisher.destinationWritable(it) }
                    .let { results ->
                        when {
                            results.any { it == false } -> false
                            results.all { it == true } -> true
                            else -> null
                        }
                    }
                writable to storagePublisher.availableBytes()
            }
        DownloadGuard.enqueueRejection(
            urls = deduped.map { it.url },
            totalEstimatedBytes = DownloadGuard.totalEstimatedBytes(
                deduped.map { it.estimatedBytes },
            ),
            destinationWritable = destinationWritable,
            availableBytes = availableBytes,
        )?.let { throw PreflightException(it) }
    }

    /**
     * Recomputes the single persistent wakeup from the remaining work:
     * queued tasks keep an immediate constraint wakeup, scheduled tasks
     * wake at the earliest scheduled time, and the wakeup is cancelled
     * only when neither remains, so no stale worker remains and blocked
     * queued work is never stranded without a trigger.
     */
    suspend fun refreshQueueWakeup() {
        // An active owner rechecks the queue on every generation bump
        // and schedules the wakeup itself when it exits (DRAINED and
        // BLOCKED paths). Enqueuing here would replace the running
        // scheduled worker and strand its tasks as INTERRUPTED.
        val owned = synchronized(queueStateLock) { queueOwners > 0 }
        if (owned) return
        scheduleQueueWakeup(fromOwner = false)
    }

    private suspend fun scheduleQueueWakeup(fromOwner: Boolean) =
        // Serialized so concurrent refreshes cannot apply a stale
        // snapshot (for example a cancel) after a newer schedule.
        wakeupMutex.withLock { scheduleQueueWakeupLocked(fromOwner) }

    private suspend fun scheduleQueueWakeupLocked(fromOwner: Boolean) {
        val scheduler = wakeupScheduler ?: return
        val next = database.downloadTasks().nextScheduledAtMillis()
        val queued = database.downloadTasks().countQueued()
        val needs = if (next == null && queued == 0) {
            null
        } else {
            database.downloadTasks().queueConstraintNeeds()
        }
        // Queued Wi-Fi-only work with no Wi-Fi present gets the
        // delayed recheck here too, so a refresh cannot restart
        // the immediate wakeup churn the blocked path avoids.
        val wifiBlocked = needs?.needsWifi == true && queued > 0 &&
            !networkSnapshot().wifiAvailable
        val meteredAllowed = if (needs == null) {
            true
        } else {
            try {
                currentSettings().meteredAllowed
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                true
            }
        }
        // Recheck ownership in the same critical section that invokes
        // the scheduler: an owner that registered while the queries
        // above were running must not have its worker replaced or
        // cancelled underneath it. The owner schedules the wakeup
        // itself when it exits.
        synchronized(queueStateLock) {
            // The exiting owner counts itself; only another owner
            // (running or waiting for the mutex) takes over scheduling.
            if (queueOwners > if (fromOwner) 1 else 0) return
            if (needs == null) {
                wakeupCanceler?.invoke()
            } else {
                // Queued work is due now, so its wakeup waits only on
                // constraints; a future scheduled time must not delay
                // it, and removing one blocked task must not cancel
                // the wakeup the remaining queued tasks still need.
                val queuedWakeAtMillis = System.currentTimeMillis() +
                    if (wifiBlocked) WIFI_RECHECK_DELAY_MILLIS else 0L
                // A scheduled task due before the delayed recheck
                // must not wait for it: wake at whichever is sooner.
                val wakeAtMillis = if (queued > 0) {
                    minOf(queuedWakeAtMillis, next ?: queuedWakeAtMillis)
                } else {
                    next ?: System.currentTimeMillis()
                }
                // Wi-Fi-only work does not make the wakeup
                // unmetered-only: metered Wi-Fi must still wake it,
                // and the queue itself decides whether the current
                // network satisfies a task when the wakeup runs.
                scheduler(
                    wakeAtMillis,
                    !meteredAllowed,
                    needs.needsCharging,
                )
            }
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
        // Generation the exiting owner's wakeup snapshot was taken
        // against; compared again after the owner count drops so a
        // change that landed during the exit queries is not lost.
        var exitGeneration: Long? = null
        try {
            recoveryGate.ensureRecovered()
            registerConstraintWakeups()
            queueMutex.lock()
            acquired = true
            // Reopen the active-notification session at acquisition:
            // the previous owner may have closed it while this caller
            // was still waiting for the mutex.
            onOwnerAcquired()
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
                    exitGeneration = generationAtCheck
                    scheduleQueueWakeup(fromOwner = true)
                    return QueueOutcome.DRAINED
                }
                exitGeneration = generationAtCheck
                // Queued work remains but constraints block it. Register a
                // persistent constraint wakeup so the queue restarts when
                // network/charging allows, even after process death; the
                // in-process callbacks cover the live case.
                val needs = database.downloadTasks().queueConstraintNeeds()
                // Battery, heat, storage, and folder blocks have no
                // platform constraint to wake on, so recheck on a
                // delay instead of spinning the persistent worker;
                // live battery and thermal listeners wake sooner.
                // The runnable query already excludes Wi-Fi-only
                // tasks when Wi-Fi is absent, so the start pass
                // never reports that block; derive it from the
                // queued needs and the current network instead.
                val wifiBlocked = needs.needsWifi &&
                    !networkSnapshot().wifiAvailable
                val recheckDelayMillis = when {
                    lastStartBlock in setOf(
                        QueueBlockReason.LOW_BATTERY,
                        QueueBlockReason.THERMAL,
                        QueueBlockReason.INSUFFICIENT_STORAGE,
                        QueueBlockReason.DESTINATION_UNAVAILABLE,
                    ) -> DEVICE_RECHECK_DELAY_MILLIS
                    wifiBlocked -> WIFI_RECHECK_DELAY_MILLIS
                    else -> 0L
                }
                // A scheduled task due before the delayed recheck
                // must not wait for it: wake at whichever is sooner.
                val recheckAtMillis =
                    System.currentTimeMillis() + recheckDelayMillis
                val nextScheduledAtMillis =
                    database.downloadTasks().nextScheduledAtMillis()
                wakeupScheduler?.invoke(
                    minOf(
                        recheckAtMillis,
                        nextScheduledAtMillis ?: recheckAtMillis,
                    ),
                    !settings.meteredAllowed,
                    needs.needsCharging,
                )
                return QueueOutcome.BLOCKED
            }
        } finally {
            if (acquired) {
                // Close before unlocking so the next owner's session
                // cannot be closed by this owner's release. Unlock
                // even if the release callback throws, or every later
                // owner waits on the mutex forever.
                try {
                    onOwnerReleased()
                } finally {
                    queueMutex.unlock()
                }
            }
            val (orphaned, refreshWakeup) = synchronized(queueStateLock) {
                queueOwners -= 1
                val orphanedJobs = if (queueOwners == 0) {
                    registry.jobs.filterValues { it.isActive }
                } else {
                    emptyMap()
                }
                // A change that landed after the exit snapshot was
                // taken could not refresh the wakeup itself:
                // refreshQueueWakeup is a no-op while an owner is
                // registered, and this owner had already computed
                // (or cancelled) the wakeup from the older state.
                // Recompute it now that no owner remains, so the
                // wakeup cannot stand at a stale time. A change
                // after this point refreshes on its own, and a new
                // owner registering meanwhile takes over instead.
                if (exitGeneration != null &&
                    _queueGeneration.value != exitGeneration &&
                    queueOwners > 0
                ) {
                    // Another owner is registered; if it never takes
                    // over (cancelled while waiting), the last owner
                    // out still owes this recompute.
                    wakeupRefreshPending = true
                }
                if (queueOwners == 0 && exitGeneration != null &&
                    _queueGeneration.value == exitGeneration
                ) {
                    wakeupRefreshPending = false
                }
                val refresh = queueOwners == 0 &&
                    (wakeupRefreshPending ||
                        (exitGeneration != null &&
                            _queueGeneration.value != exitGeneration))
                if (refresh) wakeupRefreshPending = false
                orphanedJobs to refresh
            }
            if (orphaned.isNotEmpty()) {
                cancelOrphanedJobs(orphaned)
            }
            if (refreshWakeup) {
                try {
                    withContext(NonCancellable) { refreshQueueWakeup() }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    // The outcome is already decided; a failed
                    // recompute must not replace it. The stale
                    // wakeup still fires and rechecks then.
                    recordBackgroundError(error.redactedMessage())
                }
            }
        }
    }

    /**
     * Event-driven queue wait: the owner sleeps until something actually
     * changes (enqueue/resume/pause/cancel, a task job finishing, a network
     * or charging constraint change, or a settings change) instead of
     * polling the database on a fixed interval. Every state-changing path
     * bumps [queueGeneration]; constraint callbacks are registered by
     * [registerConstraintWakeups] when ownership starts. The wait is also
     * bounded by the next scheduled task: while this owner runs, no
     * persistent wakeup is scheduled for it, so without the bound a task
     * coming due would wait for an unrelated event or for the running
     * downloads to finish. On expiry the loop top releases due rows.
     */
    private suspend fun waitForWakeup(generation: Long) {
        val nextScheduledAtMillis =
            database.downloadTasks().nextScheduledAtMillis()
        if (nextScheduledAtMillis == null) {
            _queueGeneration.first { it > generation }
            return
        }
        val waitMillis = nextScheduledAtMillis - System.currentTimeMillis()
        if (waitMillis <= 0) return
        withTimeoutOrNull(waitMillis) {
            _queueGeneration.first { it > generation }
        }
    }

    private fun launchTask(taskId: String): Boolean = synchronized(queueStateLock) {
        if (queueHalted.get()) return false
        urgentTaskIds.remove(taskId)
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
                override fun onAvailable(network: Network) =
                    wakeIfQueued(releaseNetworkPaused = true)
                override fun onLost(network: Network) = notifyQueueChanged()
                override fun onCapabilitiesChanged(
                    network: Network,
                    capabilities: NetworkCapabilities,
                ) = wakeIfQueued(releaseNetworkPaused = true)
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
                addAction(Intent.ACTION_BATTERY_CHANGED)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                appContext.getSystemService(PowerManager::class.java)
                    ?.addThermalStatusListener { wakeIfQueued() }
            }
        }
        scope.launch { collectSettingsWakeups(settingsFlow) }
    }

    suspend fun collectSettingsWakeups(
        settings: Flow<AppSettings>,
        retryDelayMillis: Long = 1_000,
    ) {
        var retryDelay = retryDelayMillis
        var meteredAllowed: Boolean? = null
        while (true) {
            try {
                settings.distinctUntilChanged().collect { current ->
                    retryDelay = retryDelayMillis
                    // Allowing metered data can unblock queued work
                    // after the owner already exited; waking only a
                    // live owner would strand it until the next
                    // trigger. Other settings changes only wake a
                    // live owner, so unrelated writes do not start
                    // the service for still-blocked work.
                    if (meteredAllowed != current.meteredAllowed) {
                        meteredAllowed = current.meteredAllowed
                        wakeIfQueued()
                    } else {
                        notifyQueueChanged()
                    }
                }
                // A completed settings flow must not spin the
                // collector; wait before collecting again.
                delay(retryDelayMillis)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                recordBackgroundError(error.redactedMessage())
                delay(retryDelay)
                retryDelay = (retryDelay * 2).coerceAtMost(MAX_SETTINGS_RETRY_DELAY_MILLIS)
            }
        }
    }

    private fun wakeIfQueued(releaseNetworkPaused: Boolean = false) {
        notifyQueueChanged()
        if (!wakeCheckInFlight.compareAndSet(false, true)) return
        scope.launch {
            try {
                if (releaseNetworkPaused) {
                    releaseNetworkPausedTasks()
                }
                if (queueOwners == 0 &&
                    database.downloadTasks().countQueued() > 0 &&
                    DownloadGuard.deviceBlock(deviceStateProvider()) == null
                ) {
                    startService()
                } else {
                    // An owner may already be waiting on the generation
                    // bump above; bump again after the release so it
                    // cannot miss newly queued work.
                    notifyQueueChanged()
                }
            } finally {
                wakeCheckInFlight.set(false)
            }
        }
    }

    /**
     * Connectivity returned: release tasks parked by a network
     * failure ahead of their retry time, bounded per event and
     * debounced against a flapping network. User-paused tasks are a
     * different status and are never released here. Returns how many
     * tasks were released.
     */
    internal suspend fun releaseNetworkPausedTasks(
        nowMillis: Long = System.currentTimeMillis(),
    ): Int {
        val snapshot = networkSnapshot()
        if (!snapshot.hasInternet || !snapshot.validated) return 0
        val lastRelease = lastNetworkReleaseAtMillis.get()
        val debounce = NetworkResumePolicy.debounceDelayMillis(
            lastRelease,
            nowMillis,
        )
        if (debounce > 0) {
            // Wait out the debounce instead of dropping the event:
            // a flapping network's last callback must still release.
            delay(debounce)
            val after = networkSnapshot()
            if (!after.hasInternet || !after.validated) return 0
        }
        if (!NetworkResumePolicy.shouldRelease(
                hasInternet = true,
                validated = true,
                lastReleaseAtMillis = lastNetworkReleaseAtMillis.get(),
                nowMillis = System.currentTimeMillis(),
            )
        ) {
            return 0
        }
        val released = database.downloadTasks().releaseNetworkScheduled(
            now = System.currentTimeMillis(),
            limit = NetworkResumePolicy.MAX_RELEASE_PER_EVENT,
            horizonMillis = System.currentTimeMillis() +
                NetworkResumePolicy.MAX_EARLY_RELEASE_HORIZON_MILLIS,
        )
        // Stamp only a release that moved work, so an event with
        // nothing parked cannot debounce the next real release.
        if (released > 0) {
            lastNetworkReleaseAtMillis.set(System.currentTimeMillis())
        }
        return released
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
        val device = deviceStateProvider()
        return NetworkSnapshot(
            hasInternet = capabilities?.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET,
            ) == true,
            validated = capabilities?.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_VALIDATED,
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
            charging = device.charging,
            batteryPercent = device.batteryPercent,
            thermalStatus = device.thermalStatus,
            availableBytes = storagePublisher.availableBytes(),
        )
    }

    /** Why [task] cannot run under [snapshot], or null when it can. */
    fun blockedReason(
        task: DownloadTaskEntity,
        meteredAllowed: Boolean,
        snapshot: NetworkSnapshot,
        nowMillis: Long = System.currentTimeMillis(),
        destinationWritable: Boolean? = true,
        urgent: Boolean = false,
    ): QueueBlockReason? = when {
        task.status == TaskStatus.SCHEDULED.name &&
            task.scheduledAtMillis > nowMillis -> QueueBlockReason.SCHEDULED
        !snapshot.hasInternet -> QueueBlockReason.NO_NETWORK
        task.wifiOnly && !snapshot.wifiAvailable -> QueueBlockReason.WAITING_FOR_WIFI
        !meteredAllowed && snapshot.metered -> QueueBlockReason.METERED_NETWORK
        task.chargingOnly && !snapshot.charging -> QueueBlockReason.WAITING_FOR_CHARGING
        destinationWritable == false -> QueueBlockReason.DESTINATION_UNAVAILABLE
        !DownloadGuard.hasStorageReserve(
            snapshot.availableBytes,
            task.estimatedBytes,
            maxOf(task.downloadedBytes, task.partialBytes),
        ) -> QueueBlockReason.INSUFFICIENT_STORAGE
        else -> DownloadGuard.deviceBlock(
            DeviceState(
                batteryPercent = snapshot.batteryPercent,
                charging = snapshot.charging,
                thermalStatus = snapshot.thermalStatus,
            ),
            urgent = urgent,
        )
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
        // Start preflight: folder, storage reserve, battery, and
        // heat defer a task without failing it, and a deferred head
        // of queue does not starve runnable work behind it. Folder
        // probes are cached per destination for this pass. Candidates
        // page until the slots fill or the scan bound is reached, so
        // a page of storage-blocked tasks cannot hide runnable work.
        val destinationChecks = mutableMapOf<String, Boolean?>()
        val runnable = mutableListOf<DownloadTaskEntity>()
        var firstBlock: QueueBlockReason? = null
        // Storage is judged cumulatively for the tasks starting in
        // this pass: each fitting alone does not mean all of them
        // fit together above the reserve. An unknown estimate adds
        // nothing beyond the reserve, which is counted once.
        var committedBytes = 0L
        var scanned = 0
        while (runnable.size < limit && scanned < START_CANDIDATE_MAX_SCAN) {
            val candidates = database.downloadTasks().getRunnableQueued(
                limit = START_CANDIDATE_LIMIT,
                hasInternet = snapshot.hasInternet,
                wifiAvailable = snapshot.wifiAvailable,
                charging = snapshot.charging,
                meteredBlocked = !settings.meteredAllowed && snapshot.metered,
                offset = scanned,
            )
            if (candidates.isEmpty()) break
            scanned += candidates.size
            for (task in candidates) {
                if (runnable.size >= limit) break
                val destinationUri = runCatching {
                    json.decodeFromString<DownloadSpec>(task.specJson)
                        .destinationUri
                }.getOrNull()
                // An undecodable stored spec stays runnable so
                // execution fails it deterministically instead of
                // blocking forever.
                val destinationWritable = destinationUri?.let { uri ->
                    destinationChecks.getOrPut(uri) {
                        withContext(Dispatchers.IO) {
                            storagePublisher.destinationWritable(uri)
                        }
                    }
                }
                val remainingEstimate = (
                    task.estimatedBytes -
                        maxOf(task.downloadedBytes, task.partialBytes)
                    ).coerceAtLeast(0)
                val cumulativeSnapshot = if (
                    snapshot.availableBytes != null && committedBytes > 0
                ) {
                    snapshot.copy(
                        availableBytes = snapshot.availableBytes -
                            committedBytes,
                    )
                } else {
                    snapshot
                }
                val block = blockedReason(
                    task = task,
                    meteredAllowed = settings.meteredAllowed,
                    snapshot = cumulativeSnapshot,
                    destinationWritable = destinationWritable,
                    urgent = isUrgent(task.id, System.currentTimeMillis()),
                )
                if (block == null) {
                    runnable += task
                    committedBytes += remainingEstimate
                } else if (firstBlock == null) {
                    firstBlock = block
                }
            }
            if (candidates.size < START_CANDIDATE_LIMIT) break
        }
        lastStartBlock = if (runnable.isEmpty()) firstBlock else null
        return runnable
    }
}

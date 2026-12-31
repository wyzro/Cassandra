package com.wyzro.cassandra.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.wyzro.cassandra.AppContainer
import com.wyzro.cassandra.CassandraApplication
import com.wyzro.cassandra.core.data.DownloadArchiveEntity
import com.wyzro.cassandra.core.data.ObservedSourceEntity
import com.wyzro.cassandra.core.data.verifyStoredOutputs
import com.wyzro.cassandra.core.engine.LocalThumbnailStore
import com.wyzro.cassandra.core.engine.QueueOutcome
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.ActiveNotificationState
import com.wyzro.cassandra.core.model.DownloadOptions
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.model.LoadCaps
import com.wyzro.cassandra.core.model.PlaylistEntry
import com.wyzro.cassandra.core.model.nextObservedContinuationStage
import com.wyzro.cassandra.core.model.observedContinuationAllowed
import com.wyzro.cassandra.core.model.observedRunCanStartAnotherSource
import com.wyzro.cassandra.core.model.sanitizedForSafeMode
import com.wyzro.cassandra.core.model.shouldRetryWorker
import com.wyzro.cassandra.core.model.startupEngineCheckDue
import com.wyzro.cassandra.core.model.withStableSitePreset
import com.wyzro.cassandra.core.util.Arguments
import com.wyzro.cassandra.core.util.ErrorCategory
import com.wyzro.cassandra.core.util.errorCategory
import com.wyzro.cassandra.core.util.isProgrammingError
import com.wyzro.cassandra.core.util.redactedMessage
import com.wyzro.cassandra.notification.NotificationHelper
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Runs one worker body behind the WorkManager boundary: cancellation
 * propagates, transient failures retry within budget, and anything
 * else fails the request instead of crashing the worker process.
 */
@Suppress("TooGenericExceptionCaught")
private suspend fun guardedWorkerResult(
    attemptCount: Int,
    block: suspend () -> androidx.work.ListenableWorker.Result,
): androidx.work.ListenableWorker.Result = try {
    block()
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    when (error.errorCategory()) {
        ErrorCategory.TRANSIENT ->
            retryWithinBudget(attemptCount, MAX_WORKER_RETRIES)
        else -> androidx.work.ListenableWorker.Result.failure()
    }
}

/** Retry while the attempt budget lasts, then fail the request. */
private fun retryWithinBudget(
    attemptCount: Int,
    maxRetries: Int,
): androidx.work.ListenableWorker.Result =
    if (shouldRetryWorker(attemptCount, maxRetries)) {
        androidx.work.ListenableWorker.Result.retry()
    } else {
        androidx.work.ListenableWorker.Result.failure()
    }

class RecoveryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        return try {
            container.downloadManager.recoverInterrupted()
            container.cookieVault.sweepStaleMaterializedFiles()
            // Bounded disk reconciliation for storage accounting.
            verifyStoredOutputs(
                container.database.downloadTasks(),
                container.storagePublisher,
            )
            container.database.downloadTasks()
                .releaseDueScheduled(System.currentTimeMillis())
            container.downloadManager.refreshQueueWakeup()
            if (container.downloadManager.queuedCount() > 0) {
                container.downloadManager.startService()
            }
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            when (error.errorCategory()) {
                ErrorCategory.TRANSIENT ->
                    retryWithinBudget(runAttemptCount, MAX_WORKER_RETRIES)
                else -> Result.failure()
            }
        }
    }
}

class ScheduledDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    @Suppress("TooGenericExceptionCaught")
    override suspend fun doWork(): Result = try {
        runQueue()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        // This worker is the persistent queue wakeup: failing it on
        // a transient database or storage error would strand queued
        // work until the next manual trigger, so unknown errors
        // retry within the same budget as a halted queue. Bugs and
        // deterministic local errors still fail fast.
        when (error.errorCategory()) {
            ErrorCategory.TRANSIENT, ErrorCategory.UNKNOWN ->
                retryWithinBudget(runAttemptCount, MAX_SCHEDULED_RETRIES)
            else -> Result.failure()
        }
    }

    private suspend fun runQueue(): Result {
        val container = (applicationContext as CassandraApplication).container
        container.database.downloadTasks().releaseDueScheduled(System.currentTimeMillis())
        // Wake an owner that is already waiting with a free slot;
        // processQueue alone would only queue behind its mutex.
        container.downloadManager.notifyQueueChanged()
        try {
            val notification = container.notifications.activeNotification(ActiveNotificationState())
            val foregroundInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(
                    NotificationHelper.ACTIVE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                ForegroundInfo(
                    NotificationHelper.ACTIVE_NOTIFICATION_ID,
                    notification,
                )
            }
            setForeground(foregroundInfo)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Foreground promotion is best-effort; queue ownership below is
            // what protects the work, and its outcome decides the result.
        }
        // processQueue waits for queue ownership when the foreground
        // service owns it, so success here means the queue really drained.
        return when (container.downloadManager.processQueue()) {
            QueueOutcome.DRAINED -> Result.success()
            // The owner registered a persistent constraint wakeup
            // before returning BLOCKED; retrying here would run a
            // second wakeup chain in parallel with it.
            QueueOutcome.BLOCKED -> Result.success()
            QueueOutcome.HALTED ->
                retryWithinBudget(runAttemptCount, MAX_SCHEDULED_RETRIES)
        }
    }
}

/**
 * Checks due observed sources. Each source is claimed with a database
 * lease before probing, so a manual check overlapping the periodic run
 * cannot double-process a source; finishing writes only the check
 * columns, preserving user edits made during the probe. Every source
 * has its own timeout and cookie file, and errors are recorded redacted
 * with a category-based next-check interval.
 *
 * Ownership is rechecked before each enqueue chunk: if the lease
 * expired or another run took over, this run stops without finishing
 * the claim, and the worker retries so the source is reconciled by its
 * owner or a later run. Enqueue dedupe makes a partially enqueued
 * check safe to redo.
 */
class ObservedSourcesWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        val runId = UUID.randomUUID().toString()
        val startedAtMillis = SystemClock.elapsedRealtime()
        val safeMode = container.settingsStore.current().safeMode
        val dueSources = container.database.observedSources()
            .getDue(System.currentTimeMillis())
        var enqueued = 0
        var sawProgrammingError = false
        var lostOwnership = false
        var deferred = 0
        for ((index, source) in dueSources.withIndex()) {
            // Ten due sources at the full probe timeout would run
            // twice WorkManager's limit and be stopped mid-probe.
            // Defer the rest to a continuation run instead; they stay
            // due and unclaimed, so nothing is lost.
            // The first source always runs, so every run makes
            // progress even after a slow start.
            if (index > 0 && !observedRunCanStartAnotherSource(
                    elapsedMillis = SystemClock.elapsedRealtime() -
                        startedAtMillis,
                    budgetMillis = RUN_BUDGET_MILLIS,
                    reserveMillis = SOURCE_RESERVE_MILLIS,
                )
            ) {
                deferred = dueSources.size - index
                break
            }
            val outcome = checkSource(container, source, runId, safeMode)
            enqueued += outcome.enqueued
            sawProgrammingError = sawProgrammingError || outcome.programmingError
            lostOwnership = lostOwnership || outcome.lostOwnership
        }
        val depth = inputData.getInt(WorkScheduler.OBSERVED_DEPTH_KEY, 0)
        if (deferred > 0 && observedContinuationAllowed(depth)) {
            WorkScheduler.enqueueObservedContinuation(
                context = applicationContext,
                stage = nextObservedContinuationStage(
                    inputData.getInt(WorkScheduler.OBSERVED_STAGE_KEY, 0),
                ),
                depth = depth + 1,
            )
        }
        if (enqueued > 0) container.downloadManager.startService()
        return when {
            sawProgrammingError -> Result.failure()
            lostOwnership ->
                retryWithinBudget(runAttemptCount, MAX_WORKER_RETRIES)
            else -> Result.success()
        }
    }

    private data class CheckOutcome(
        val enqueued: Int = 0,
        val lostOwnership: Boolean = false,
        val programmingError: Boolean = false,
    )

    private suspend fun checkSource(
        container: AppContainer,
        source: ObservedSourceEntity,
        runId: String,
        safeMode: Boolean,
    ): CheckOutcome {
        val claimedAtMillis = System.currentTimeMillis()
        val claimed = container.database.observedSources().claimDue(
            id = source.id,
            owner = runId,
            now = claimedAtMillis,
            expiresAtMillis = claimedAtMillis + CLAIM_LEASE_MILLIS,
        )
        if (claimed == 0) return CheckOutcome()
        var cookieFile: File? = null
        var cookieProfileId: String? = null
        var enqueued = 0
        val probeProcessId = "observed-$runId-${source.id}"
        try {
            val decodedOptions = try {
                container.json.decodeFromString<DownloadOptions>(source.optionsJson)
            } catch (error: Exception) {
                if (error.isProgrammingError()) throw error
                throw IllegalArgumentException(
                    "Saved options for this source could not be read.",
                    error,
                )
            }
            // Safe mode strips custom arguments, aria2c, cookie and
            // PO token injection from the saved source options; the
            // stored source itself is left untouched.
            val options = if (safeMode) {
                decodedOptions.sanitizedForSafeMode()
                    .withStableSitePreset(source.url)
            } else {
                decodedOptions
            }
            Arguments.validateOptions(options)?.let {
                throw IllegalArgumentException(it)
            }
            // Clearing the profile id is not enough on its own: a
            // default profile for the site would still resolve.
            cookieProfileId = if (safeMode) {
                null
            } else {
                container.cookieVault.resolveProfileId(
                    options.cookieProfileId,
                    source.url,
                )
            }
            if (cookieProfileId != null) {
                cookieFile = container.cookieVault.materialize(
                    cookieProfileId,
                    "observed-${source.id}-$runId",
                )
            }
            val metadata = try {
                withTimeout(SOURCE_TIMEOUT_MILLIS) {
                    container.engine.probe(
                        url = source.url,
                        flatPlaylist = true,
                        options = options,
                        cookieFile = cookieFile,
                        processId = probeProcessId,
                    )
                }
            } catch (error: TimeoutCancellationException) {
                container.engine.cancel(probeProcessId)
                throw IllegalStateException(
                    "Checking this source timed out.",
                    error,
                )
            }
            val entries = metadata.playlistEntries.ifEmpty {
                listOf(
                    PlaylistEntry(
                        id = metadata.id,
                        url = metadata.webpageUrl.ifBlank { source.url },
                        title = metadata.title,
                        thumbnailUrl = metadata.thumbnailUrl,
                        durationSeconds = metadata.durationSeconds,
                        uploader = metadata.uploader,
                        index = 1,
                    ),
                )
            }.take(LoadCaps.MAX_OBSERVED_ENTRIES_PER_CHECK)
            if (source.lastCheckedAtMillis == 0L) {
                val incognito = container.settingsStore.current().incognito
                for (chunk in entries.chunked(ENQUEUE_CHUNK_SIZE)) {
                    if (!renewClaim(container, source.id, runId)) {
                        return CheckOutcome(enqueued, lostOwnership = true)
                    }
                    chunk.forEach { entry ->
                        if (!incognito && metadata.extractor.isNotBlank() &&
                            entry.id.isNotBlank()
                        ) {
                            container.database.downloadArchive().insert(
                                DownloadArchiveEntity(
                                    extractor = metadata.extractor,
                                    mediaId = entry.id,
                                    title = entry.title,
                                    downloadedAtMillis = System.currentTimeMillis(),
                                ),
                            )
                        }
                    }
                }
            } else {
                val specs = entries.map { entry ->
                    DownloadSpec(
                        url = entry.url,
                        title = entry.title,
                        thumbnailUrl = entry.thumbnailUrl,
                        extractor = metadata.extractor,
                        mediaId = entry.id,
                        uploader = entry.uploader,
                        durationSeconds = entry.durationSeconds,
                        playlistId = metadata.playlistId,
                        playlistTitle = metadata.playlistTitle,
                        playlistIndex = entry.index,
                        options = options.copy(downloadArchive = true)
                            .let {
                                if (safeMode) {
                                    it.withStableSitePreset(entry.url)
                                } else {
                                    it
                                }
                            },
                        destinationUri = source.destinationUri,
                    )
                }
                for (chunk in specs.chunked(ENQUEUE_CHUNK_SIZE)) {
                    if (!renewClaim(container, source.id, runId)) {
                        return CheckOutcome(enqueued, lostOwnership = true)
                    }
                    enqueued += container.downloadManager.enqueueNow(
                        specs = chunk,
                        wifiOnly = source.wifiOnly,
                        chargingOnly = source.chargingOnly,
                    ).size
                }
            }
            val finishedAtMillis = System.currentTimeMillis()
            val finished = finishClaim(
                container = container,
                source = source,
                runId = runId,
                finishedAtMillis = finishedAtMillis,
                nextCheckAtMillis = finishedAtMillis +
                    source.intervalMinutes.coerceAtLeast(15) * 60_000,
                lastError = "",
            )
            return if (finished == 0) {
                CheckOutcome(enqueued, lostOwnership = true)
            } else {
                CheckOutcome(enqueued)
            }
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                runCatching {
                    container.database.observedSources()
                        .releaseClaim(source.id, runId)
                }
            }
            throw error
        } catch (error: Exception) {
            val budgetReached = error is
                com.wyzro.cassandra.core.util.StorageBudgetExceededException
            val transient = !budgetReached &&
                (error.errorCategory() == ErrorCategory.TRANSIENT ||
                    error is IllegalStateException)
            val retryMinutes = if (transient) {
                minOf(source.intervalMinutes.coerceAtLeast(15), 30)
            } else {
                source.intervalMinutes.coerceAtLeast(15)
            }
            val finishedAtMillis = System.currentTimeMillis()
            val finished = finishClaim(
                container = container,
                source = source,
                runId = runId,
                finishedAtMillis = finishedAtMillis,
                nextCheckAtMillis = finishedAtMillis + retryMinutes * 60_000,
                lastError = if (budgetReached) {
                    applicationContext.getString(
                        com.wyzro.cassandra.R.string.msg_storage_budget_reached,
                    )
                } else {
                    error.redactedMessage(500)
                },
            )
            return CheckOutcome(
                enqueued = enqueued,
                lostOwnership = finished == 0,
                programmingError = error.isProgrammingError(),
            )
        } finally {
            withContext(NonCancellable) {
                runCatching {
                    if (cookieProfileId != null && cookieFile != null) {
                        container.cookieVault.readBackAndDelete(
                            cookieProfileId,
                            cookieFile,
                        )
                    } else {
                        cookieFile?.delete()
                    }
                }
            }
        }
    }

    /** Renews the claim lease before each chunk of work. */
    private suspend fun renewClaim(
        container: AppContainer,
        sourceId: String,
        runId: String,
    ): Boolean {
        val now = System.currentTimeMillis()
        return container.database.observedSources().extendClaim(
            id = sourceId,
            owner = runId,
            now = now,
            expiresAtMillis = now + CLAIM_LEASE_MILLIS,
        ) > 0
    }

    private suspend fun finishClaim(
        container: AppContainer,
        source: ObservedSourceEntity,
        runId: String,
        finishedAtMillis: Long,
        nextCheckAtMillis: Long,
        lastError: String,
    ): Int = withContext(NonCancellable) {
        container.database.observedSources().finishClaim(
            id = source.id,
            owner = runId,
            lastCheckedAtMillis = finishedAtMillis,
            nextCheckAtMillis = nextCheckAtMillis,
            lastError = lastError,
        )
    }

    private companion object {
        const val CLAIM_LEASE_MILLIS = 10 * 60_000L
        const val SOURCE_TIMEOUT_MILLIS = 120_000L
        const val ENQUEUE_CHUNK_SIZE = 100

        // Stay well inside WorkManager's roughly ten-minute limit:
        // a source only starts when its probe timeout plus enqueue
        // headroom still fits the budget.
        const val RUN_BUDGET_MILLIS = 8 * 60_000L
        const val SOURCE_RESERVE_MILLIS = SOURCE_TIMEOUT_MILLIS + 30_000L
    }
}

class EngineUpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        val settings = container.settingsStore.current()
        return try {
            val version = container.engine.version()
            val staleBeforeCheck = YtDlpEngine.isStale(version)
            if (!settings.autoCheckEngineUpdates && !staleBeforeCheck) {
                return Result.success()
            }
            // The startup one-time check must not turn the daily
            // cadence into a network update check on every cold
            // start. Periodic runs carry no startup flag and are
            // never throttled here.
            if (inputData.getBoolean(WorkScheduler.ENGINE_CHECK_STARTUP_KEY, false) &&
                !startupEngineCheckDue(
                    lastCheckedMillis = settings.engineLastCheckedMillis,
                    nowMillis = System.currentTimeMillis(),
                    urgent = staleBeforeCheck &&
                        (settings.autoCheckEngineUpdates || settings.autoUpdateEngine),
                    attemptCount = runAttemptCount,
                )
            ) {
                return Result.success()
            }
            container.settingsStore.update {
                it.copy(
                    engineVersion = version,
                    engineLastCheckedMillis = System.currentTimeMillis(),
                )
            }
            val stale = YtDlpEngine.isStale(version)
            if (!settings.autoUpdateEngine && !stale) return Result.success()
            if (!settings.autoCheckEngineUpdates && !settings.autoUpdateEngine) {
                return Result.success()
            }
            if (container.downloadManager.runningCount() > 0) {
                // Do not silently drop the update: WorkManager retries with
                // backoff, and the download gate updates before the next task.
                return retryWithinBudget(
                    runAttemptCount,
                    MAX_WORKER_RETRIES,
                )
            }
            val freshness = container.engine.ensureFresh(settings.updateChannel, force = settings.autoUpdateEngine)
            container.settingsStore.update {
                it.copy(
                    engineVersion = freshness.versionAfter,
                    engineLastCheckedMillis = System.currentTimeMillis(),
                    engineLastUpdatedMillis = if (
                        freshness.status ==
                        com.wyzro.cassandra.core.model.EngineFreshnessStatus.UPDATED
                    ) {
                        System.currentTimeMillis()
                    } else {
                        it.engineLastUpdatedMillis
                    },
                )
            }
            if (freshness.status ==
                com.wyzro.cassandra.core.model.EngineFreshnessStatus.FAILED
            ) {
                retryWithinBudget(runAttemptCount, MAX_WORKER_RETRIES)
            } else {
                Result.success()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            when (error.errorCategory()) {
                ErrorCategory.TRANSIENT ->
                    retryWithinBudget(runAttemptCount, MAX_WORKER_RETRIES)
                else -> Result.failure()
            }
        }
    }
}

class CleanupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        return try {
            val settings = container.settingsStore.current()
            val cutoff = System.currentTimeMillis() -
                LoadCaps.effectiveLogRetentionDays(settings.logRetentionDays) * 24L * 60L * 60L * 1000L
            container.database.taskLogs().deleteOlderThan(cutoff)
            val tasks = container.database.downloadTasks()
            val historyLimit = LoadCaps.effectiveHistoryLimit(settings.historyLimit)
            // Snapshot the rows this run removes before deleting them,
            // then confirm each row is really gone before removing its
            // temporary directory: a task that became resumable in the
            // meantime keeps both its row and its files.
            val removedIds = buildList {
                addAll(tasks.getTerminalIncognitoIds())
                addAll(
                    if (settings.keepHistory) {
                        tasks.getTrimHistoryIds(historyLimit)
                    } else {
                        tasks.getHistoryIds()
                    },
                )
            }.distinct()
            tasks.clearFinishedIncognito()
            if (settings.keepHistory) {
                tasks.trimHistory(historyLimit)
            } else {
                tasks.clearHistory()
            }
            val remainingIds = tasks.getAllTaskIds().toSet()
            withContext(Dispatchers.IO) {
                val thumbnails = LocalThumbnailStore(applicationContext)
                removedIds.filter { it !in remainingIds }.forEach { taskId ->
                    thumbnails.delete(taskId)
                    try {
                        container.storagePublisher.deleteTaskFiles(taskId)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // The orphan pass below retries directories whose
                        // row is gone.
                    }
                }
                thumbnails.deleteOrphans(remainingIds)
                deleteOrphanTaskDirectories(container)
            }
            container.cookieVault.sweepStaleMaterializedFiles()
            Result.success()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            when (error.errorCategory()) {
                ErrorCategory.TRANSIENT ->
                    retryWithinBudget(runAttemptCount, MAX_WORKER_RETRIES)
                else -> Result.failure()
            }
        }
    }

    /**
     * Deletes downloads/<taskId> directories whose task row no longer
     * exists. A directory is only removed when it is at least a day old
     * and its row is still absent on a recheck immediately before
     * deletion, so reconciliation cannot race a task being created or
     * resumed. Rows that exist, including protected active statuses,
     * always keep their directory.
     */
    private suspend fun deleteOrphanTaskDirectories(container: AppContainer) {
        val root = File(
            applicationContext.getExternalFilesDir(null)
                ?: applicationContext.filesDir,
            "downloads",
        )
        val cutoffMillis = System.currentTimeMillis() - ORPHAN_MIN_AGE_MILLIS
        val candidates = root.listFiles()?.filter {
            it.isDirectory && it.lastModified() < cutoffMillis
        } ?: return
        if (candidates.isEmpty()) return
        val existingIds = container.database.downloadTasks()
            .getAllTaskIds()
            .toSet()
        val rootPath = root.canonicalPath
        candidates
            .filter { it.name !in existingIds }
            .forEach { directory ->
                if (directory.canonicalFile.parentFile?.canonicalPath != rootPath) {
                    return@forEach
                }
                if (container.database.downloadTasks()
                        .getById(directory.name) != null
                ) {
                    return@forEach
                }
                try {
                    directory.deleteRecursively()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Retried by the next cleanup run.
                }
            }
    }

    private companion object {
        const val ORPHAN_MIN_AGE_MILLIS = 24L * 60L * 60L * 1000L
    }
}

/**
 * Settles downloads that cannot make progress: interrupted work is
 * requeued within its attempt budget, orphaned running work is settled
 * and requeued, and live work with no progress update is paused.
 * Each run acts on a bounded number of tasks.
 */
class WatchdogWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        return guardedWorkerResult(runAttemptCount) {
            container.stabilityRuntime.runWatchdog()
            Result.success()
        }
    }
}

/**
 * Light local self-test, scheduled only while charging on an
 * unmetered network. It records its result for Health and never
 * probes or downloads anything.
 */
class SelfTestWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CassandraApplication).container
        return guardedWorkerResult(runAttemptCount) {
            try {
                container.stabilityRuntime.runWatchdog()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // The self-test still records the resulting queue state.
            }
            container.stabilityRuntime.runSelfTest()
            Result.success()
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            WorkScheduler.enqueueRecovery(context)
            WorkScheduler.schedulePeriodic(context)
        }
    }
}

private const val MAX_WORKER_RETRIES = 5
private const val MAX_SCHEDULED_RETRIES = 20

object WorkScheduler {
    const val ENGINE_CHECK_STARTUP_KEY = "engine_check_startup"
    const val OBSERVED_STAGE_KEY = "observed_stage"
    const val OBSERVED_DEPTH_KEY = "observed_depth"
    private const val RECOVERY_WORK = "cassandra_recovery"
    private const val SCHEDULED_WORK = "cassandra_queue_wakeup"
    private const val IMMEDIATE_WORK = "cassandra_queue_wakeup_now"
    private const val OBSERVED_WORK = "cassandra_observed_sources"
    private const val ENGINE_UPDATE_WORK = "cassandra_engine_updates"
    private const val CLEANUP_WORK = "cassandra_cleanup"
    private const val WATCHDOG_WORK = "cassandra_watchdog"
    private const val SELF_TEST_WORK = "cassandra_self_test"

    fun schedulePeriodic(context: Context) {
        val workManager = WorkManager.getInstance(context)
        val networkConstraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        workManager.enqueueUniquePeriodicWork(
            OBSERVED_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<ObservedSourcesWorker>(1, TimeUnit.HOURS)
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build(),
        )
        workManager.enqueueUniquePeriodicWork(
            ENGINE_UPDATE_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<EngineUpdateWorker>(1, TimeUnit.DAYS)
                .setConstraints(networkConstraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
                .build(),
        )
        workManager.enqueueUniquePeriodicWork(
            CLEANUP_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<CleanupWorker>(1, TimeUnit.DAYS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
                .build(),
        )
        workManager.enqueueUniquePeriodicWork(
            WATCHDOG_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<WatchdogWorker>(1, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build(),
        )
        // The self-test only runs while charging on an unmetered
        // network, so it never spends battery or mobile data.
        workManager.enqueueUniquePeriodicWork(
            SELF_TEST_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<SelfTestWorker>(1, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.UNMETERED)
                        .setRequiresCharging(true)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.HOURS)
                .build(),
        )
    }

    fun enqueueEngineCheck(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            ENGINE_UPDATE_WORK + "_once",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<EngineUpdateWorker>()
                .setInputData(workDataOf(ENGINE_CHECK_STARTUP_KEY to true))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build(),
        )
    }

    fun enqueueRecovery(context: Context) {
        // KEEP: a second trigger must not cancel a recovery that is
        // already running; the queued or running pass does the same
        // idempotent work.
        WorkManager.getInstance(context).enqueueUniqueWork(
            RECOVERY_WORK,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<RecoveryWorker>()
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build(),
        )
    }

    fun scheduleDownload(
        context: Context,
        scheduledAtMillis: Long,
        unmeteredOnly: Boolean,
        chargingOnly: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val delayMillis = (scheduledAtMillis - nowMillis).coerceAtLeast(0)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (unmeteredOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
            )
            .setRequiresCharging(chargingOnly)
            .build()
        val request = OneTimeWorkRequestBuilder<ScheduledDownloadWorker>()
            .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .setInputData(workDataOf("scheduled_at" to scheduledAtMillis))
            .build()
        // One unique wakeup for the whole queue: rescheduling replaces
        // the previous worker instead of leaving a stale one behind.
        WorkManager.getInstance(context).enqueueUniqueWork(
            SCHEDULED_WORK,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /**
     * Persistent immediate wakeup for when the foreground service
     * cannot start (background restrictions). KEEP under its own name
     * so it never replaces a scheduled worker that is already running.
     */
    fun enqueueQueueWakeupNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<ScheduledDownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    /** Cancels the persistent queue wakeup (no scheduled work remains). */
    fun cancelScheduledDownload(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(SCHEDULED_WORK)
    }

    fun checkObservedSourcesNow(context: Context) {
        // Unique with KEEP: repeated manual checks cannot overlap each
        // other; the database claim lease also guards against overlap
        // with the periodic run.
        WorkManager.getInstance(context).enqueueUniqueWork(
            OBSERVED_WORK + "_once",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<ObservedSourcesWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build(),
        )
    }

    /**
     * Continuation for due sources a run deferred to stay inside
     * WorkManager's time limit. Stages alternate between two unique
     * names so a run never enqueues under its own name, and
     * APPEND_OR_REPLACE queues the successor after any same-stage
     * run already pending or running instead of dropping the
     * wakeup; claim leases prevent double-processing.
     */
    fun enqueueObservedContinuation(context: Context, stage: Int, depth: Int) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            OBSERVED_WORK + "_continue_" + stage,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<ObservedSourcesWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .setInputData(
                    workDataOf(
                        OBSERVED_STAGE_KEY to stage,
                        OBSERVED_DEPTH_KEY to depth,
                    ),
                )
                .build(),
        )
    }
}

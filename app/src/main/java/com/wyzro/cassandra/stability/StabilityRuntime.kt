package com.wyzro.cassandra.stability

import android.content.Context
import com.wyzro.cassandra.core.data.CassandraDatabase
import com.wyzro.cassandra.core.domain.CrashReportLogic
import com.wyzro.cassandra.core.domain.SelfTestInputs
import com.wyzro.cassandra.core.domain.SelfTestLogic
import com.wyzro.cassandra.core.domain.SelfTestRecord
import com.wyzro.cassandra.core.domain.WatchdogActionKind
import com.wyzro.cassandra.core.domain.WatchdogLogic
import com.wyzro.cassandra.core.domain.WatchdogTask
import com.wyzro.cassandra.core.engine.DownloadManager
import com.wyzro.cassandra.core.engine.YtDlpEngine
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json

/**
 * Records a bounded, redacted crash report locally, then always hands
 * the crash to the previous handler so the process still dies the way
 * the platform expects. Nothing is uploaded.
 */
object CrashHandler {
    private val installed = AtomicBoolean(false)
    private val recording = AtomicBoolean(false)

    fun install(files: StabilityFiles, appVersion: String) {
        if (!installed.compareAndSet(false, true)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            if (recording.compareAndSet(false, true)) {
                try {
                    files.writeCrash(
                        CrashReportLogic.fromThrowable(
                            error = error,
                            atMillis = System.currentTimeMillis(),
                            appVersion = appVersion,
                            threadName = thread.name.orEmpty(),
                        ),
                    )
                } catch (_: Throwable) {
                    // Recording must never mask the original crash.
                } finally {
                    recording.set(false)
                }
            }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                // No previous handler: keep the platform behavior of
                // terminating the process after an uncaught exception.
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }

    fun appVersion(context: Context): String = runCatching {
        context.packageManager
            .getPackageInfo(context.packageName, 0)
            .versionName
            .orEmpty()
    }.getOrDefault("")
}

data class WatchdogSummary(
    val scanned: Int = 0,
    val requeued: Int = 0,
    val paused: Int = 0,
)

/**
 * Applies bounded watchdog decisions and runs the light self-test.
 * The watchdog only settles work that cannot make progress on its
 * own; queued, scheduled, and paused downloads are never touched.
 */
class StabilityRuntime(
    context: Context,
    private val files: StabilityFiles,
    private val database: CassandraDatabase,
    private val downloadManager: DownloadManager,
    private val engine: YtDlpEngine,
) {
    private val appContext = context.applicationContext

    suspend fun runWatchdog(nowMillis: Long = System.currentTimeMillis()): WatchdogSummary {
        val tasks = watchdogTasks()
        val actions = WatchdogLogic.decide(
            tasks = tasks,
            liveTaskIds = downloadManager.liveTaskIds(),
            nowMillis = nowMillis,
        )
        if (actions.isEmpty()) return WatchdogSummary(scanned = tasks.size)

        // Rows that still claim to run but no live job owns are settled
        // to interrupted first; live rows are excluded by recovery.
        if (actions.any { it.settleFirst }) {
            downloadManager.recoverInterrupted()
        }
        var requeued = 0
        var paused = 0
        for (action in actions) {
            val applied = try {
                when (action.kind) {
                    WatchdogActionKind.REQUEUE ->
                        downloadManager.requeueInterrupted(action.taskId)
                    WatchdogActionKind.PAUSE -> pauseTask(action.taskId, action.settleFirst)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
            if (applied) {
                when (action.kind) {
                    WatchdogActionKind.REQUEUE -> requeued += 1
                    WatchdogActionKind.PAUSE -> paused += 1
                }
            }
        }
        if (requeued > 0 && downloadManager.queuedCount() > 0) {
            downloadManager.startService()
        }
        return WatchdogSummary(
            scanned = tasks.size,
            requeued = requeued,
            paused = paused,
        )
    }

    private suspend fun pauseTask(taskId: String, settleFirst: Boolean): Boolean {
        if (settleFirst) return downloadManager.pauseInterrupted(taskId)
        // Pausing a live job destroys its process and joins it; the
        // timeout keeps one hung job from holding the watchdog. The
        // task row is rechecked afterwards instead of assuming.
        withTimeoutOrNull(PAUSE_TIMEOUT_MILLIS) {
            downloadManager.pauseNow(taskId)
        }
        val status = database.downloadTasks().getById(taskId)?.status
        return status == TaskStatus.PAUSED.name
    }

    /**
     * Light local checks only: engine and tool presence, database and
     * app-private storage readability, stuck queue count, and whether
     * a crash report is waiting. The result is recorded for Health.
     */
    suspend fun runSelfTest(nowMillis: Long = System.currentTimeMillis()): SelfTestRecord {
        val tools = runCatching { engine.toolAvailability() }.getOrDefault(emptyMap())
        val databaseReadable = runCatching {
            database.downloadTasks().countQueued()
            true
        }.getOrDefault(false)
        val stuck = if (databaseReadable) {
            runCatching {
                WatchdogLogic.stuckCount(
                    tasks = watchdogTasks(),
                    liveTaskIds = downloadManager.liveTaskIds(),
                    nowMillis = nowMillis,
                )
            }.getOrDefault(0)
        } else {
            0
        }
        val record = SelfTestLogic.evaluate(
            inputs = SelfTestInputs(
                engineVersion = runCatching { engine.version() }.getOrDefault(""),
                ffmpegAvailable = tools["ffmpeg"],
                aria2cAvailable = tools["aria2c"],
                databaseReadable = databaseReadable,
                storageWritable = storageWritable(),
                stuckCount = stuck,
                crashPresent = files.hasCrashReport(),
            ),
            atMillis = nowMillis,
        )
        withContext(Dispatchers.IO) {
            files.writeSelfTest(record)
        }
        return record
    }

    private suspend fun watchdogTasks(): List<WatchdogTask> =
        database.downloadTasks()
            .getByStatuses(
                listOf(
                    TaskStatus.RUNNING.name,
                    TaskStatus.PROBING.name,
                    TaskStatus.CANCELING.name,
                    TaskStatus.INTERRUPTED.name,
                ),
            )
            // Incognito rows are never watchdogged; filtering them
            // out before the scan cap keeps them from starving
            // actionable rows behind them.
            .filter { !it.incognito }
            .sortedBy { it.updatedAtMillis }
            .take(MAX_SCAN)
            .map { entity ->
                WatchdogTask(
                    id = entity.id,
                    status = TaskStatuses.parse(entity.status)
                        ?: TaskStatus.INTERRUPTED,
                    phase = TaskStatuses.parsePhase(entity.phase),
                    updatedAtMillis = entity.updatedAtMillis,
                    attemptCount = entity.attemptCount,
                    incognito = entity.incognito,
                    silentAllowanceMillis = silentAllowanceMillis(
                        entity.specJson,
                    ),
                )
            }

    /**
     * Longest silence the task's own sleep/wait options can cause.
     * yt-dlp sleeping between requests or waiting for a live stream
     * reports no progress, so the watchdog must not call it stale.
     */
    private fun silentAllowanceMillis(specJson: String): Long {
        // Read only the numeric sleep fields from the stored JSON.
        // A full spec decode would need the secret-protection
        // serializers module, and the watchdog never needs secrets.
        val options = runCatching {
            val root = Json.parseToJsonElement(specJson)
                as? kotlinx.serialization.json.JsonObject
            root?.get("options")
                as? kotlinx.serialization.json.JsonObject
        }.getOrNull() ?: return 0
        fun intField(name: String): Int =
            (options[name] as? kotlinx.serialization.json.JsonPrimitive)
                ?.content?.toIntOrNull() ?: 0
        val retrySleep = (options["retrySleep"]
            as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        // --retry-sleep values like "exp=1:20" cap the sleep at the
        // largest number present.
        val retrySleepSeconds = Regex("""\d+""")
            .findAll(retrySleep)
            .mapNotNull { it.value.toIntOrNull() }
            .maxOrNull()
            ?.coerceAtMost(3_600)
            ?: 0
        val seconds = maxOf(
            intField("sleepRequestsSeconds"),
            intField("sleepIntervalSeconds"),
            intField("maxSleepIntervalSeconds"),
            intField("waitForVideoSeconds"),
            retrySleepSeconds,
        ).coerceIn(0, 86_400)
        return seconds * 1_000L
    }

    private suspend fun storageWritable(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val probe = File(appContext.filesDir, STORAGE_PROBE_FILE)
            probe.writeText("ok")
            val readable = probe.readText() == "ok"
            probe.delete()
            readable
        }.getOrDefault(false)
    }

    private companion object {
        const val MAX_SCAN = 200
        const val PAUSE_TIMEOUT_MILLIS = 30_000L
        const val STORAGE_PROBE_FILE = ".stability-probe"
    }
}

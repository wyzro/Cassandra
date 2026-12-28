package com.wyzro.cassandra.core.domain

import com.wyzro.cassandra.core.model.DownloadPhase
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.util.Redaction

/**
 * Local stability records: the last crash report and the last scheduled
 * self-test result. Both stay on the device, are length-bounded, and
 * carry no titles, source links, folder names, or secrets.
 */
interface StabilityGateway {
    suspend fun latestCrash(): CrashReport? = null
    suspend fun latestSelfTest(): SelfTestRecord? = null

    /** Clears the stored crash report after the user repairs the app. */
    suspend fun clearCrash() = Unit
}

object EmptyStabilityGateway : StabilityGateway

data class CrashReport(
    val atMillis: Long,
    val appVersion: String = "",
    val threadName: String = "",
    val exceptionClass: String,
    val message: String = "",
    val frames: List<String> = emptyList(),
    val causes: List<String> = emptyList(),
)

/** Strips secrets, signed links, and local paths from free text. */
object StabilitySanitizer {
    // Whole URL including host: a signed or private subdomain is
    // itself identifying, so no part of the address is kept.
    private val urlPattern = Regex("""(?i)\b[a-z][a-z0-9+.-]*://\S+""")
    private val bareHostPathPattern =
        Regex("""(?i)\b(?:[a-z0-9-]+\.)+[a-z]{2,}(?::\d+)?/\S*""")
    private val contentUriPattern = Regex("""(?i)\bcontent://\S+""")
    private val filePathPattern = Regex("""(?:/storage|/sdcard|/data|/mnt)/\S+""")
    private val emailPattern = Regex("""[\w.+-]+@[\w-]+\.[\w.]+""")

    fun sanitize(value: String, maxLength: Int): String {
        // Protect existing markers so sanitizing a stored report a
        // second time (on parse and again on export) is idempotent
        // instead of nesting brackets around each marker.
        var result = value.replace("\u0001", "").replace("[redacted]", "\u0001")
        result = Redaction.redact(result)
        result = contentUriPattern.replace(result, "\u0001")
        result = urlPattern.replace(result, "\u0001")
        result = bareHostPathPattern.replace(result, "\u0001")
        result = filePathPattern.replace(result, "\u0001")
        result = emailPattern.replace(result, "\u0001")
        return result.replace("\u0001", "[redacted]")
            // Overlapping redaction patterns can nest markers, as in
            // "password=[redacted]]"; collapse them back to one.
            .replace(Regex("""(\[redacted\])\]+"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(maxLength)
    }
}

object CrashReportLogic {
    const val MAX_FRAMES = 30
    const val MAX_CAUSES = 3
    const val MAX_MESSAGE_LENGTH = 500
    const val MAX_REPORT_LENGTH = 8_192
    private const val MAX_PARSE_LENGTH = 16_384

    fun fromThrowable(
        error: Throwable,
        atMillis: Long,
        appVersion: String,
        threadName: String,
    ): CrashReport {
        val causes = generateSequence(error.cause) { it.cause }
            .take(MAX_CAUSES)
            .map { cause ->
                val detail = StabilitySanitizer.sanitize(cause.message.orEmpty(), 200)
                if (detail.isBlank()) {
                    cause.javaClass.name
                } else {
                    "${cause.javaClass.name}: $detail"
                }
            }
            .toList()
        return CrashReport(
            atMillis = atMillis,
            appVersion = StabilitySanitizer.sanitize(appVersion, 64),
            threadName = StabilitySanitizer.sanitize(threadName, 64),
            exceptionClass = error.javaClass.name.take(200),
            message = StabilitySanitizer.sanitize(error.message.orEmpty(), MAX_MESSAGE_LENGTH),
            frames = error.stackTrace.take(MAX_FRAMES).map { frame ->
                StabilitySanitizer.sanitize(frame.toString(), 200)
            },
            causes = causes,
        )
    }

    /** One `key=value` per line; every value is already single-line. */
    fun format(report: CrashReport): String = buildString {
        appendLine("atMillis=${report.atMillis}")
        appendLine("appVersion=${report.appVersion}")
        appendLine("threadName=${report.threadName}")
        appendLine("exceptionClass=${report.exceptionClass}")
        appendLine("message=${report.message}")
        report.causes.take(MAX_CAUSES).forEach { appendLine("cause=$it") }
        report.frames.take(MAX_FRAMES).forEach { appendLine("frame=$it") }
    }.take(MAX_REPORT_LENGTH)

    /**
     * Parses a stored report, re-sanitizing and re-bounding every field
     * so a damaged or edited file cannot surface unbounded text.
     */
    fun parse(text: String): CrashReport? {
        var atMillis = 0L
        var appVersion = ""
        var threadName = ""
        var exceptionClass = ""
        var message = ""
        val causes = mutableListOf<String>()
        val frames = mutableListOf<String>()
        text.take(MAX_PARSE_LENGTH).lineSequence().forEach { line ->
            val separator = line.indexOf('=')
            if (separator <= 0) return@forEach
            val key = line.substring(0, separator)
            val value = line.substring(separator + 1)
            when (key) {
                "atMillis" -> atMillis = value.toLongOrNull() ?: 0L
                "appVersion" -> appVersion = StabilitySanitizer.sanitize(value, 64)
                "threadName" -> threadName = StabilitySanitizer.sanitize(value, 64)
                "exceptionClass" -> exceptionClass =
                    StabilitySanitizer.sanitize(value, 200)
                "message" -> message =
                    StabilitySanitizer.sanitize(value, MAX_MESSAGE_LENGTH)
                "cause" -> if (causes.size < MAX_CAUSES) {
                    causes += StabilitySanitizer.sanitize(value, 300)
                }
                "frame" -> if (frames.size < MAX_FRAMES) {
                    frames += StabilitySanitizer.sanitize(value, 200)
                }
            }
        }
        if (atMillis <= 0 || exceptionClass.isBlank()) return null
        return CrashReport(
            atMillis = atMillis,
            appVersion = appVersion,
            threadName = threadName,
            exceptionClass = exceptionClass,
            message = message,
            frames = frames,
            causes = causes,
        )
    }
}

enum class SelfTestStatus {
    PASS,
    WARNING,
    FAILED,
}

data class SelfTestCheck(
    val code: String,
    val status: SelfTestStatus,
    val detail: String = "",
)

data class SelfTestRecord(
    val atMillis: Long,
    val status: SelfTestStatus,
    val checks: List<SelfTestCheck> = emptyList(),
) {
    val problemCodes: List<String>
        get() = checks.filter { it.status != SelfTestStatus.PASS }.map { it.code }
}

data class SelfTestInputs(
    val engineVersion: String,
    val ffmpegAvailable: Boolean?,
    val aria2cAvailable: Boolean?,
    val databaseReadable: Boolean,
    val storageWritable: Boolean,
    val stuckCount: Int,
    val crashPresent: Boolean,
)

/**
 * Light scheduled self-test: local state only, no probing or downloads.
 * It runs under charging and unmetered-network constraints so it never
 * competes with the user's battery or data allowance.
 */
object SelfTestLogic {
    const val MAX_CHECKS = 16
    const val STALE_AFTER_MILLIS: Long = 7L * 24 * 60 * 60 * 1000

    fun evaluate(inputs: SelfTestInputs, atMillis: Long): SelfTestRecord {
        val checks = listOf(
            SelfTestCheck(
                code = "engine",
                status = if (inputs.engineVersion.isBlank()) {
                    SelfTestStatus.FAILED
                } else {
                    SelfTestStatus.PASS
                },
                detail = StabilitySanitizer.sanitize(inputs.engineVersion, 64),
            ),
            toolCheck("ffmpeg", inputs.ffmpegAvailable, missingIsFailure = true),
            toolCheck("aria2c", inputs.aria2cAvailable, missingIsFailure = false),
            SelfTestCheck(
                code = "database",
                status = if (inputs.databaseReadable) {
                    SelfTestStatus.PASS
                } else {
                    SelfTestStatus.FAILED
                },
            ),
            SelfTestCheck(
                code = "storage",
                status = if (inputs.storageWritable) {
                    SelfTestStatus.PASS
                } else {
                    SelfTestStatus.FAILED
                },
            ),
            SelfTestCheck(
                code = "queue",
                status = if (inputs.stuckCount > 0) {
                    SelfTestStatus.WARNING
                } else {
                    SelfTestStatus.PASS
                },
                detail = inputs.stuckCount.coerceAtLeast(0).toString(),
            ),
            SelfTestCheck(
                code = "crash",
                status = if (inputs.crashPresent) {
                    SelfTestStatus.WARNING
                } else {
                    SelfTestStatus.PASS
                },
            ),
        )
        val status = when {
            checks.any { it.status == SelfTestStatus.FAILED } -> SelfTestStatus.FAILED
            checks.any { it.status == SelfTestStatus.WARNING } -> SelfTestStatus.WARNING
            else -> SelfTestStatus.PASS
        }
        return SelfTestRecord(atMillis = atMillis, status = status, checks = checks)
    }

    private fun toolCheck(
        code: String,
        available: Boolean?,
        missingIsFailure: Boolean,
    ): SelfTestCheck = SelfTestCheck(
        code = code,
        status = when (available) {
            true -> SelfTestStatus.PASS
            false -> if (missingIsFailure) SelfTestStatus.FAILED else SelfTestStatus.WARNING
            null -> SelfTestStatus.WARNING
        },
    )

    fun isStale(record: SelfTestRecord, nowMillis: Long): Boolean =
        nowMillis - record.atMillis > STALE_AFTER_MILLIS

    fun format(record: SelfTestRecord): String = buildString {
        appendLine("atMillis=${record.atMillis}")
        appendLine("status=${record.status.name}")
        record.checks.take(MAX_CHECKS).forEach { check ->
            appendLine(
                "check=${check.code}:${check.status.name}:" +
                    StabilitySanitizer.sanitize(check.detail, 64),
            )
        }
    }.take(CrashReportLogic.MAX_REPORT_LENGTH)

    fun parse(text: String): SelfTestRecord? {
        var atMillis = 0L
        var status: SelfTestStatus? = null
        val checks = mutableListOf<SelfTestCheck>()
        text.take(CrashReportLogic.MAX_REPORT_LENGTH).lineSequence().forEach { line ->
            val separator = line.indexOf('=')
            if (separator <= 0) return@forEach
            val key = line.substring(0, separator)
            val value = line.substring(separator + 1)
            when (key) {
                "atMillis" -> atMillis = value.toLongOrNull() ?: 0L
                "status" -> status =
                    SelfTestStatus.entries.firstOrNull { it.name == value.trim() }
                "check" -> if (checks.size < MAX_CHECKS) {
                    val parts = value.split(":", limit = 3)
                    val checkStatus = parts.getOrNull(1)?.let { name ->
                        SelfTestStatus.entries.firstOrNull { it.name == name }
                    }
                    val code = StabilitySanitizer.sanitize(parts.firstOrNull().orEmpty(), 32)
                    if (code.isNotBlank() && checkStatus != null) {
                        checks += SelfTestCheck(
                            code = code,
                            status = checkStatus,
                            detail = StabilitySanitizer.sanitize(
                                parts.getOrNull(2).orEmpty(),
                                64,
                            ),
                        )
                    }
                }
            }
        }
        val parsedStatus = status ?: return null
        if (atMillis <= 0) return null
        return SelfTestRecord(atMillis = atMillis, status = parsedStatus, checks = checks)
    }
}

/** Queue state the watchdog decides from; no titles or links. */
data class WatchdogTask(
    val id: String,
    val status: TaskStatus,
    val phase: DownloadPhase = DownloadPhase.QUEUED,
    val updatedAtMillis: Long,
    val attemptCount: Int = 0,
    val incognito: Boolean = false,
    /**
     * Longest legitimate silence the task's own options can cause
     * (sleep intervals, wait-for-video). A task sleeping on purpose
     * is not stale until this window plus the base window passes.
     */
    val silentAllowanceMillis: Long = 0,
)

enum class WatchdogActionKind {
    REQUEUE,
    PAUSE,
}

enum class WatchdogReason {
    INTERRUPTED,
    ORPHANED,
    STALE_LIVE,
    ATTEMPT_BUDGET,
}

data class WatchdogAction(
    val taskId: String,
    val kind: WatchdogActionKind,
    val reason: WatchdogReason,
    /** True when the row still claims to run and must be settled first. */
    val settleFirst: Boolean = false,
)

/**
 * Bounded watchdog decisions for downloads that cannot make progress:
 * interrupted work is requeued, running work no live job owns is
 * settled and requeued, and running work with no progress update for
 * [STALE_AFTER_MILLIS] is paused so its partial files stay resumable.
 * Post-processing phases report no progress while they work, so they
 * get a much longer window. Incognito rows are left to the user, and
 * work that exhausted its attempt budget is paused instead of looping.
 */
object WatchdogLogic {
    const val STALE_AFTER_MILLIS: Long = 30 * 60 * 1000L
    const val POST_PROCESSING_STALE_AFTER_MILLIS: Long = 2 * 60 * 60 * 1000L
    const val MAX_ACTIONS = 5
    const val MAX_ATTEMPTS = 5

    private val silentPhases = setOf(
        DownloadPhase.POST_PROCESSING,
        DownloadPhase.MERGING,
        DownloadPhase.EMBEDDING,
        DownloadPhase.PUBLISHING,
    )

    fun decide(
        tasks: List<WatchdogTask>,
        liveTaskIds: Set<String>,
        nowMillis: Long,
        maxActions: Int = MAX_ACTIONS,
    ): List<WatchdogAction> = tasks
        .mapNotNull { task -> actionFor(task, liveTaskIds, nowMillis) }
        .sortedBy { action ->
            tasks.firstOrNull { it.id == action.taskId }?.updatedAtMillis ?: Long.MAX_VALUE
        }
        .take(maxActions.coerceAtLeast(0))

    fun stuckCount(
        tasks: List<WatchdogTask>,
        liveTaskIds: Set<String>,
        nowMillis: Long,
    ): Int = decide(tasks, liveTaskIds, nowMillis, maxActions = Int.MAX_VALUE).size

    private fun actionFor(
        task: WatchdogTask,
        liveTaskIds: Set<String>,
        nowMillis: Long,
    ): WatchdogAction? {
        if (task.incognito) return null
        val budgetExhausted = task.attemptCount >= MAX_ATTEMPTS
        return when (task.status) {
            TaskStatus.INTERRUPTED -> if (budgetExhausted) {
                WatchdogAction(
                    task.id,
                    WatchdogActionKind.PAUSE,
                    WatchdogReason.ATTEMPT_BUDGET,
                )
            } else {
                WatchdogAction(
                    task.id,
                    WatchdogActionKind.REQUEUE,
                    WatchdogReason.INTERRUPTED,
                )
            }
            TaskStatus.RUNNING,
            TaskStatus.PROBING,
            -> {
                val phaseWindow = if (task.phase in silentPhases) {
                    POST_PROCESSING_STALE_AFTER_MILLIS
                } else {
                    STALE_AFTER_MILLIS
                }
                val staleAfter = maxOf(
                    phaseWindow,
                    task.silentAllowanceMillis.coerceAtLeast(0) +
                        STALE_AFTER_MILLIS,
                )
                if (nowMillis - task.updatedAtMillis <= staleAfter) {
                    null
                } else if (task.id in liveTaskIds) {
                    // A live job that stopped reporting progress is
                    // paused, never requeued under its own process.
                    WatchdogAction(
                        task.id,
                        WatchdogActionKind.PAUSE,
                        WatchdogReason.STALE_LIVE,
                    )
                } else if (budgetExhausted) {
                    WatchdogAction(
                        task.id,
                        WatchdogActionKind.PAUSE,
                        WatchdogReason.ATTEMPT_BUDGET,
                        settleFirst = true,
                    )
                } else {
                    WatchdogAction(
                        task.id,
                        WatchdogActionKind.REQUEUE,
                        WatchdogReason.ORPHANED,
                        settleFirst = true,
                    )
                }
            }
            TaskStatus.CANCELING -> {
                // A cancel the user asked for is never resurrected:
                // orphaned canceling work settles to paused. A live
                // cancel is left alone to finish.
                if (task.id in liveTaskIds ||
                    nowMillis - task.updatedAtMillis <= STALE_AFTER_MILLIS
                ) {
                    null
                } else {
                    WatchdogAction(
                        task.id,
                        WatchdogActionKind.PAUSE,
                        WatchdogReason.ORPHANED,
                        settleFirst = true,
                    )
                }
            }
            else -> null
        }
    }
}

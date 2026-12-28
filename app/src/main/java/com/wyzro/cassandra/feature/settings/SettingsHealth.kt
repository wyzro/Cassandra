package com.wyzro.cassandra.feature.settings

import com.wyzro.cassandra.core.domain.CrashReport
import com.wyzro.cassandra.core.domain.SelfTestLogic
import com.wyzro.cassandra.core.domain.SelfTestRecord
import com.wyzro.cassandra.core.domain.SelfTestStatus
import com.wyzro.cassandra.core.model.CookieProfileUi
import com.wyzro.cassandra.core.model.EngineState
import com.wyzro.cassandra.core.model.StorageProjection
import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskSummary
import com.wyzro.cassandra.core.util.Redaction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

enum class HealthStatus {
    OK,
    WARNING,
    ERROR,
    UNKNOWN,
}

enum class HealthCheckId {
    ENGINE,
    FFMPEG,
    ARIA2C,
    STORAGE,
    NETWORK,
    COOKIES,
    BATTERY,
    QUEUE,
    CRASH,
    SELF_TEST,
}

/**
 * One health result. [detail] carries a raw value the UI formats
 * (engine version, folder label); counts stay numeric so the UI can
 * localize them. No titles, URLs, or paths are stored here.
 */
data class HealthCheckResult(
    val id: HealthCheckId,
    val status: HealthStatus,
    val detail: String = "",
    val count: Int = -1,
    val secondaryCount: Int = -1,
    val atMillis: Long = 0,
)

/** Platform state the UI reads from Android before a health check. */
data class HealthPlatformSnapshot(
    val storageWritable: Boolean? = null,
    val destinationLabel: String = "",
    val networkAvailable: Boolean = false,
    val meteredNetwork: Boolean = false,
    val batteryRestricted: Boolean = false,
)

/** Cookie profile counts only; profile contents never leave storage. */
data class HealthCookieSummary(
    val total: Int = 0,
    val needsAttention: Int = 0,
) {
    companion object {
        fun from(profiles: List<CookieProfileUi>, nowMillis: Long): HealthCookieSummary =
            HealthCookieSummary(
                total = profiles.size,
                needsAttention = profiles.count { profile ->
                    val status = profile.status.lowercase()
                    status.contains("needs-login") ||
                        status.contains("invalid") ||
                        status.contains("expired") ||
                        status.contains("failed") ||
                        status.contains("error")
                },
            )
    }
}

/** Device details the UI supplies for a diagnostic export. */
data class HealthDiagnosticsRequest(
    val appVersion: String,
    val androidRelease: String,
    val androidSdk: Int,
    val abis: List<String>,
    val platform: HealthPlatformSnapshot,
    val cookies: HealthCookieSummary,
)

data class VerificationSummary(
    val checkedCompleted: Int = 0,
    val missing: Int = 0,
    val corruptSuspect: Int = 0,
)

data class HealthState(
    val checking: Boolean = false,
    val repairing: Boolean = false,
    val verifying: Boolean = false,
    val results: List<HealthCheckResult> = emptyList(),
    val checkedAtMillis: Long = 0,
    val repairReport: String = "",
    val verification: VerificationSummary? = null,
    /** Stored crash report from an earlier process, if any. */
    val crashReport: CrashReport? = null,
    /** Last scheduled self-test result, if it has run. */
    val selfTest: SelfTestRecord? = null,
) {
    val busy: Boolean get() = checking || repairing || verifying
}

data class HealthInputs(
    val engineVersion: String,
    val engineState: EngineState,
    val tools: Map<String, Boolean>,
    val platform: HealthPlatformSnapshot,
    val cookies: HealthCookieSummary,
    val queueTasks: List<TaskSummary>,
    val runningCount: Int,
    val nowMillis: Long,
    val crashReport: CrashReport? = null,
    val selfTest: SelfTestRecord? = null,
)

/** Pure health evaluation and diagnostic formatting, kept testable. */
object SettingsHealthLogic {
    /** A running task with no progress update for this long is stuck. */
    const val STUCK_AFTER_MILLIS: Long = 15 * 60 * 1000L

    fun evaluate(inputs: HealthInputs): List<HealthCheckResult> = listOf(
        engineResult(inputs),
        toolResult(inputs.tools, HealthCheckId.FFMPEG, listOf("ffmpeg"), missingIsError = true),
        toolResult(inputs.tools, HealthCheckId.ARIA2C, listOf("aria2c", "aria2"), missingIsError = false),
        storageResult(inputs.platform),
        networkResult(inputs.platform),
        cookieResult(inputs.cookies),
        batteryResult(inputs.platform),
        queueResult(inputs),
        crashResult(inputs.crashReport),
        selfTestResult(inputs.selfTest, inputs.nowMillis),
    )

    fun crashResult(crash: CrashReport?): HealthCheckResult =
        if (crash == null) {
            HealthCheckResult(id = HealthCheckId.CRASH, status = HealthStatus.OK)
        } else {
            HealthCheckResult(
                id = HealthCheckId.CRASH,
                status = HealthStatus.WARNING,
                detail = crash.exceptionClass.substringAfterLast('.'),
                atMillis = crash.atMillis,
            )
        }

    fun selfTestResult(
        selfTest: SelfTestRecord?,
        nowMillis: Long,
    ): HealthCheckResult = when {
        selfTest == null -> HealthCheckResult(
            id = HealthCheckId.SELF_TEST,
            status = HealthStatus.UNKNOWN,
        )
        SelfTestLogic.isStale(selfTest, nowMillis) -> HealthCheckResult(
            id = HealthCheckId.SELF_TEST,
            status = HealthStatus.WARNING,
            detail = "stale",
            atMillis = selfTest.atMillis,
        )
        else -> HealthCheckResult(
            id = HealthCheckId.SELF_TEST,
            status = when (selfTest.status) {
                SelfTestStatus.PASS -> HealthStatus.OK
                SelfTestStatus.WARNING -> HealthStatus.WARNING
                SelfTestStatus.FAILED -> HealthStatus.ERROR
            },
            detail = selfTest.problemCodes.joinToString(", "),
            atMillis = selfTest.atMillis,
        )
    }

    private fun engineResult(inputs: HealthInputs): HealthCheckResult {
        val status = when (inputs.engineState) {
            EngineState.READY ->
                if (inputs.engineVersion.isBlank()) HealthStatus.WARNING else HealthStatus.OK
            EngineState.NOT_INITIALIZED,
            EngineState.INITIALIZING,
            EngineState.UPDATING,
            -> HealthStatus.WARNING
            EngineState.UPDATE_STUCK,
            EngineState.FAILED,
            -> HealthStatus.ERROR
        }
        return HealthCheckResult(
            id = HealthCheckId.ENGINE,
            status = status,
            detail = inputs.engineVersion,
        )
    }

    private fun toolResult(
        tools: Map<String, Boolean>,
        id: HealthCheckId,
        names: List<String>,
        missingIsError: Boolean,
    ): HealthCheckResult {
        val available = names.firstNotNullOfOrNull { name ->
            tools.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
        }
        val status = when (available) {
            true -> HealthStatus.OK
            false -> if (missingIsError) HealthStatus.ERROR else HealthStatus.WARNING
            null -> HealthStatus.UNKNOWN
        }
        return HealthCheckResult(id = id, status = status)
    }

    private fun storageResult(platform: HealthPlatformSnapshot): HealthCheckResult =
        HealthCheckResult(
            id = HealthCheckId.STORAGE,
            status = when (platform.storageWritable) {
                true -> HealthStatus.OK
                false -> HealthStatus.ERROR
                null -> HealthStatus.UNKNOWN
            },
            detail = platform.destinationLabel,
        )

    private fun networkResult(platform: HealthPlatformSnapshot): HealthCheckResult =
        HealthCheckResult(
            id = HealthCheckId.NETWORK,
            status = when {
                !platform.networkAvailable -> HealthStatus.WARNING
                platform.meteredNetwork -> HealthStatus.WARNING
                else -> HealthStatus.OK
            },
            detail = if (platform.meteredNetwork) "metered" else "",
        )

    private fun cookieResult(cookies: HealthCookieSummary): HealthCheckResult =
        HealthCheckResult(
            id = HealthCheckId.COOKIES,
            status = if (cookies.needsAttention > 0) HealthStatus.WARNING else HealthStatus.OK,
            count = cookies.total,
            secondaryCount = cookies.needsAttention,
        )

    private fun batteryResult(platform: HealthPlatformSnapshot): HealthCheckResult =
        HealthCheckResult(
            id = HealthCheckId.BATTERY,
            status = if (platform.batteryRestricted) HealthStatus.WARNING else HealthStatus.OK,
        )

    private fun queueResult(inputs: HealthInputs): HealthCheckResult {
        val stuck = stuckCount(inputs.queueTasks, inputs.runningCount, inputs.nowMillis)
        return HealthCheckResult(
            id = HealthCheckId.QUEUE,
            status = if (stuck > 0) HealthStatus.WARNING else HealthStatus.OK,
            count = stuck,
            secondaryCount = inputs.queueTasks.size,
        )
    }

    /**
     * Queue items that cannot make progress on their own: interrupted
     * work, plus running work no live job owns or that has not
     * reported progress for [STUCK_AFTER_MILLIS]. Queued and paused
     * items are waiting on purpose and never count as stuck.
     */
    fun stuckCount(tasks: List<TaskSummary>, runningCount: Int, nowMillis: Long): Int =
        tasks.count { task ->
            when (task.status) {
                TaskStatus.INTERRUPTED -> true
                TaskStatus.RUNNING,
                TaskStatus.PROBING,
                TaskStatus.CANCELING,
                -> runningCount <= 0 ||
                    nowMillis - task.updatedAtMillis > STUCK_AFTER_MILLIS
                else -> false
            }
        }

    /**
     * Missing files come from the storage projection. A completed
     * file recorded as zero bytes is reported separately as possibly
     * corrupt; its contents are not read.
     */
    fun verificationSummary(projection: StorageProjection): VerificationSummary {
        val missing = maxOf(projection.totals.missingCount, projection.missingIds.size)
        val corruptSuspect = projection.completedRows.count { row ->
            !row.outputMissing && row.outputSizeBytes <= 0
        }
        return VerificationSummary(
            checkedCompleted = minOf(projection.completedRows.size, 100),
            missing = missing,
            corruptSuspect = corruptSuspect,
        )
    }

    private val urlPattern = Regex("""(?i)\b(https?://[^/\s]+)/\S*""")
    private val contentUriPattern = Regex("""(?i)\bcontent://\S+""")
    private val filePathPattern = Regex("""(?:/storage|/sdcard|/data|/mnt)/\S+""")
    private val emailPattern = Regex("""[\w.+-]+@[\w-]+\.[\w.]+""")

    /** Strip secrets, signed links, and local paths from one log line. */
    fun sanitizeLogLine(line: String): String {
        val lower = line.lowercase()
        if ("destination:" in lower || lower.contains("] destination") ||
            Regex("""^\[[^]]+]\s+\S+:""").containsMatchIn(line.trim())
        ) {
            return "[redacted]"
        }
        var result = Redaction.redact(line)
        result = contentUriPattern.replace(result, "[redacted]")
        result = urlPattern.replace(result) { match -> "${match.groupValues[1]}/[redacted]" }
        result = filePathPattern.replace(result, "[redacted]")
        result = emailPattern.replace(result, "[redacted]")
        return result.trim().take(300)
    }

    /**
     * Redacted diagnostic bundle: versions, counts, and sanitized log
     * lines only. No titles, source links, folder names, or settings
     * values are included.
     */
    fun diagnosticJson(
        request: HealthDiagnosticsRequest,
        generatedAtMillis: Long,
        engineVersion: String,
        engineState: EngineState,
        tools: Map<String, Boolean>,
        queueTasks: List<TaskSummary>,
        runningCount: Int,
        historyCount: Int,
        projection: StorageProjection,
        recentLogs: List<String>,
        crashReport: CrashReport? = null,
        selfTest: SelfTestRecord? = null,
    ): String {
        val verification = verificationSummary(projection)
        val root = buildJsonObject {
            put("generatedAtMillis", generatedAtMillis)
            put("appVersion", request.appVersion)
            put("androidRelease", request.androidRelease)
            put("androidSdk", request.androidSdk)
            putJsonArray("abis") { request.abis.forEach { add(JsonPrimitive(it)) } }
            put("engineVersion", engineVersion)
            put("engineState", engineState.name)
            putJsonObject("tools") {
                tools.toSortedMap().forEach { (name, available) -> put(name, available) }
            }
            putJsonObject("storage") {
                request.platform.storageWritable?.let { put("destinationWritable", it) }
                put("downloadedBytes", projection.totals.downloadedBytes)
                put("partialBytes", projection.totals.partialBytes)
                put("missingCount", verification.missing)
            }
            putJsonObject("network") {
                put("available", request.platform.networkAvailable)
                put("metered", request.platform.meteredNetwork)
            }
            put("batteryRestricted", request.platform.batteryRestricted)
            putJsonObject("cookies") {
                put("profiles", request.cookies.total)
                put("needsAttention", request.cookies.needsAttention)
            }
            putJsonObject("queue") {
                put("total", queueTasks.size)
                put("running", runningCount)
                put(
                    "stuck",
                    stuckCount(queueTasks, runningCount, generatedAtMillis),
                )
                put("history", historyCount)
                putJsonObject("byStatus") {
                    queueTasks.groupingBy { it.status.name }.eachCount()
                        .toSortedMap()
                        .forEach { (status, count) -> put(status, count) }
                }
            }
            putJsonObject("verification") {
                put("checkedCompleted", verification.checkedCompleted)
                put("missing", verification.missing)
                put("corruptSuspect", verification.corruptSuspect)
            }
            // Crash and self-test records are already redacted and
            // bounded when stored; sanitize again before export.
            crashReport?.let { crash ->
                putJsonObject("lastCrash") {
                    put("atMillis", crash.atMillis)
                    put("appVersion", sanitizeLogLine(crash.appVersion))
                    put("exceptionClass", sanitizeLogLine(crash.exceptionClass))
                    put("message", sanitizeLogLine(crash.message))
                    putJsonArray("causes") {
                        crash.causes.forEach { add(JsonPrimitive(sanitizeLogLine(it))) }
                    }
                    putJsonArray("frames") {
                        crash.frames.forEach { add(JsonPrimitive(sanitizeLogLine(it))) }
                    }
                }
            }
            selfTest?.let { record ->
                putJsonObject("lastSelfTest") {
                    put("atMillis", record.atMillis)
                    put("status", record.status.name)
                    putJsonObject("checks") {
                        record.checks.forEach { check ->
                            put(check.code, check.status.name)
                        }
                    }
                }
            }
            putJsonArray("recentLogs") {
                recentLogs.map { sanitizeLogLine(it) }
                    .filter { it.isNotBlank() }
                    .takeLast(60)
                    .forEach { add(JsonPrimitive(it)) }
            }
        }
        return prettyJson.encodeToString(JsonObject.serializer(), root)
    }

    private val prettyJson = Json { prettyPrint = true }
}

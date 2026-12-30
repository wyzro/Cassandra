package com.wyzro.cassandra.core.engine

import android.content.Context

/**
 * When each completed download last had its missing title or local
 * thumbnail backfilled. Some published files can never yield a
 * thumbnail (audio without cover art, a deleted file, a revoked
 * folder grant); without this record those rows are retried on every
 * cold start and newer candidates behind them are never reached.
 */
internal interface MetadataBackfillAttemptStore {
    fun load(): Map<String, Long>
    fun save(attempts: Map<String, Long>)
}

internal class SharedPreferencesMetadataBackfillAttemptStore(
    context: Context,
) : MetadataBackfillAttemptStore {
    private val preferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun load(): Map<String, Long> =
        preferences.all.mapNotNull { (taskId, attemptedAt) ->
            (attemptedAt as? Long)?.let { taskId to it }
        }.toMap()

    override fun save(attempts: Map<String, Long>) {
        // Losing the last write to process death only retries a row
        // once more, so the asynchronous write is enough.
        val editor = preferences.edit().clear()
        attempts.forEach { (taskId, attemptedAt) ->
            editor.putLong(taskId, attemptedAt)
        }
        editor.apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "metadata_backfill_attempts"
    }
}

/** Minimum spacing between backfill attempts for the same download. */
internal const val METADATA_BACKFILL_RETRY_MILLIS: Long =
    7L * 24L * 60L * 60L * 1_000L

/** Most attempt records kept; older ones are dropped first. */
internal const val METADATA_BACKFILL_MAX_ATTEMPTS: Int = 500

/**
 * Whether a download may be attempted again. A timestamp in the
 * future means the clock moved, so the row is due rather than
 * skipped until the recorded time passes.
 */
internal fun metadataBackfillDue(attemptedAtMillis: Long?, nowMillis: Long): Boolean =
    attemptedAtMillis == null ||
        attemptedAtMillis > nowMillis ||
        nowMillis - attemptedAtMillis >= METADATA_BACKFILL_RETRY_MILLIS

/**
 * Drops records that no longer suppress a retry and keeps only the
 * newest [METADATA_BACKFILL_MAX_ATTEMPTS], so the store stays
 * bounded even as downloads are removed.
 */
internal fun pruneMetadataBackfillAttempts(
    attempts: Map<String, Long>,
    nowMillis: Long,
): Map<String, Long> = attempts
    .filterValues { attemptedAt -> !metadataBackfillDue(attemptedAt, nowMillis) }
    .entries
    .sortedByDescending { it.value }
    .take(METADATA_BACKFILL_MAX_ATTEMPTS)
    .associate { it.key to it.value }

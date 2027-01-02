package com.wyzro.cassandra.feature.home

import com.wyzro.cassandra.core.model.MediaMetadata
import com.wyzro.cassandra.feature.ProbeActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Semaphore

/**
 * Owns in-flight probe runs and the completed-probe cache so dismissing
 * or switching away from a preview never restarts analysis that is
 * already running or recently finished.
 */
internal class ProbeCoordinator(
    private val clock: () -> Long,
) {
    data class Key(val url: String, val fingerprint: String)

    class Run(
        val key: Key,
        val processIds: List<String>,
        val retainResult: Boolean,
    ) {
        var job: Job? = null

        // Ticker stages for this run, appended from the engine's
        // output thread; guarded by synchronizing on the run so a
        // re-shown analyzing state never loses or reorders lines.
        var activity: List<ProbeActivity> = emptyList()
    }

    private data class Cached(
        val metadata: MediaMetadata,
        val storedAtMillis: Long,
    )

    val runs = linkedMapOf<Key, Run>()
    private val cache = linkedMapOf<Key, Cached>()

    /**
     * Bumped every time the visible probe changes (shown, dismissed,
     * replaced), so work started against one preview can tell whether
     * that preview is still the one on screen when it finishes.
     */
    var visibleGeneration = 0L
        private set

    var visibleKey: Key? = null
        set(value) {
            if (field != value) {
                field = value
                visibleGeneration += 1
            }
        }

    /** A new preview instance is shown without the key changing. */
    fun markVisibleChanged() {
        visibleGeneration += 1
    }
    private var sequence = 0L
    val slots = Semaphore(2)

    fun nextSequence(): Long {
        sequence += 1
        return sequence
    }

    fun cached(key: Key): MediaMetadata? {
        val entry = cache[key] ?: return null
        if (clock() - entry.storedAtMillis > CACHE_TTL_MILLIS) {
            cache.remove(key)
            return null
        }
        cache.remove(key)
        cache[key] = entry
        return entry.metadata
    }

    fun store(key: Key, metadata: MediaMetadata) {
        cache.remove(key)
        cache[key] = Cached(metadata, clock())
        while (cache.size > CACHE_MAX_ENTRIES) {
            cache.remove(cache.keys.first())
        }
    }

    private companion object {
        const val CACHE_TTL_MILLIS = 15 * 60 * 1000L
        const val CACHE_MAX_ENTRIES = 16
    }
}

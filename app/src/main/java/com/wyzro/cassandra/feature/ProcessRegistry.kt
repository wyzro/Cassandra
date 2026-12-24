package com.wyzro.cassandra.feature

import java.util.UUID

/**
 * Registry for multi-stage engine processes (probe and search).
 *
 * Every stage process id is created and registered before the work is
 * launched, so cancellation always reaches the stage that is actually
 * running. A generation counter makes results from a superseded or
 * canceled run recognizable as stale, and [finish] only clears the
 * registry when the finishing run is still the current one.
 */
class ProcessRegistry(private val prefix: String) {
    private var generation: Long = 0
    private val processIds = linkedSetOf<String>()

    /** Starts a new run, returning its generation and pre-created stage ids. */
    @Synchronized
    fun begin(stageCount: Int = 3): Run {
        generation += 1
        processIds.clear()
        val ids = (0 until stageCount).map { stage ->
            "$prefix-$generation-$stage-${UUID.randomUUID()}"
        }
        processIds.addAll(ids)
        return Run(generation, ids)
    }

    @Synchronized
    fun isCurrent(run: Run): Boolean = run.generation == generation

    /** Cancels every registered stage and invalidates the current run. */
    fun cancelAll(cancel: (String) -> Unit) {
        val ids: List<String>
        synchronized(this) {
            generation += 1
            ids = processIds.toList()
            processIds.clear()
        }
        ids.forEach(cancel)
    }

    /** Clears the registry in a finally block, unless a newer run owns it. */
    @Synchronized
    fun finish(run: Run) {
        if (run.generation == generation) {
            processIds.clear()
        }
    }

    @Synchronized
    fun registeredIds(): List<String> = processIds.toList()

    data class Run(val generation: Long, val processIds: List<String>) {
        fun stage(index: Int): String =
            processIds.getOrElse(index) { processIds.last() }
    }
}

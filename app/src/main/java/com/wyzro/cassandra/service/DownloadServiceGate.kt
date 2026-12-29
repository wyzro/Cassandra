package com.wyzro.cassandra.service

/**
 * Serializes foreground promotion against stopping the service.
 *
 * A start command that arrives while the queue owner is finishing must
 * either be seen by the finisher (which then relaunches the owner) or
 * promote the service again after the finisher stopped it. Running the
 * promote and stop actions inside the same lock closes the window where
 * a finisher removed the foreground state of a newer start, or stopped
 * the service with a newer start id it had not processed yet.
 */
internal class DownloadServiceGate {
    private val lock = Any()
    private var queueRunning = false
    private var restartRequested = false
    private var latestStartId = 0

    /**
     * Records a start command and promotes the service to foreground.
     * Returns true when the caller must launch a new queue owner.
     */
    fun onStartCommand(startId: Int, promote: () -> Unit): Boolean =
        synchronized(lock) {
            // Promote before recording the start, so the recorded state
            // always matches a promotion that actually happened.
            promote()
            latestStartId = maxOf(latestStartId, startId)
            if (queueRunning) {
                restartRequested = true
                false
            } else {
                queueRunning = true
                true
            }
        }

    /**
     * Settles a finished queue owner. Returns true when a start arrived
     * during the run and the caller must launch another owner pass;
     * otherwise [stop] runs with the latest start id seen so far.
     */
    fun onOwnerFinished(stop: (Int) -> Unit): Boolean =
        synchronized(lock) {
            // onTimeout clears restartRequested, so a set flag here means a
            // start arrived after any timeout and deserves a new owner pass
            // even when the finished pass halted.
            val relaunch = restartRequested
            restartRequested = false
            if (relaunch) {
                true
            } else {
                queueRunning = false
                // stopSelf(startId) is a no-op when a newer start was
                // delivered after this id; that start promotes again and
                // launches its own owner once this lock is released.
                stop(latestStartId)
                false
            }
        }

    fun onTimeout(startId: Int) {
        synchronized(lock) {
            latestStartId = maxOf(latestStartId, startId)
            // The system is ending this foreground period; a restart
            // requested before the timeout must not relaunch the owner.
            // Starts after the timeout set the flag again.
            restartRequested = false
        }
    }

    /**
     * Stops the service through [stop] when no queue owner is running.
     * Returns whether [stop] ran.
     */
    fun stopIfOwnerIdle(stop: (Int) -> Unit): Boolean =
        synchronized(lock) {
            if (queueRunning) {
                false
            } else {
                stop(latestStartId)
                true
            }
        }
}

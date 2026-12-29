package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.model.ActiveNotificationState

/**
 * Notification surface the download engine needs. Implemented by the
 * notification layer so core/engine does not depend on it.
 */
interface DownloadNotifier {
    /** A queue owner acquired the queue; active updates may post. */
    fun beginActive() {}

    /** The queue owner released the queue; close the active session. */
    fun endActive() {}

    /** Session token to capture before reading notification state. */
    fun activeGeneration(): Long = 0L

    fun showActive(state: ActiveNotificationState, generation: Long? = null)
    fun showCompleted(task: DownloadTaskEntity)
    fun showFailed(task: DownloadTaskEntity)
}

package com.wyzro.cassandra.core.engine

import com.wyzro.cassandra.core.data.DownloadTaskEntity
import com.wyzro.cassandra.core.model.ActiveNotificationState

/**
 * Notification surface the download engine needs. Implemented by the
 * notification layer so core/engine does not depend on it.
 */
interface DownloadNotifier {
    fun showActive(state: ActiveNotificationState)
    fun showCompleted(task: DownloadTaskEntity)
    fun showFailed(task: DownloadTaskEntity)
}

package com.wyzro.cassandra.core.util

import com.wyzro.cassandra.core.model.TaskStatus
import com.wyzro.cassandra.core.model.TaskStatuses

/** Which bulk actions make sense for the current selection. */
data class SelectionActionAvailability(
    val canPause: Boolean,
    val canResume: Boolean,
    val canCancel: Boolean,
    val canRetry: Boolean,
)

object SelectionActions {
    fun canPause(status: TaskStatus): Boolean = status in TaskStatuses.pausable

    fun canResume(status: TaskStatus): Boolean =
        status in setOf(
            TaskStatus.PAUSED,
            TaskStatus.INTERRUPTED,
            TaskStatus.SCHEDULED,
        )

    fun canCancel(status: TaskStatus): Boolean =
        status in TaskStatuses.cancelable && status != TaskStatus.CANCELING

    fun canRetry(status: TaskStatus): Boolean =
        status in setOf(TaskStatus.FAILED, TaskStatus.CANCELED)

    fun availability(statuses: Collection<TaskStatus>): SelectionActionAvailability =
        SelectionActionAvailability(
            canPause = statuses.any(::canPause),
            canResume = statuses.any(::canResume),
            canCancel = statuses.any(::canCancel),
            canRetry = statuses.any(::canRetry),
        )
}

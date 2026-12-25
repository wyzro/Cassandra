package com.wyzro.cassandra

import com.wyzro.cassandra.automation.AutomationActions
import com.wyzro.cassandra.automation.AutomationContract
import com.wyzro.cassandra.automation.handleAutomationIntent
import com.wyzro.cassandra.core.model.DownloadSpec
import com.wyzro.cassandra.core.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationHandleTest {
    private val token = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFG"

    private class RecordingActions : AutomationActions {
        val enqueued = mutableListOf<Pair<List<DownloadSpec>, Boolean?>>()
        var pauseCount = 0
        var resumeCount = 0
        var cancelCount = 0

        override fun enqueue(specs: List<DownloadSpec>, wifiOnly: Boolean?) {
            enqueued += specs to wifiOnly
        }

        override fun pauseAll() {
            pauseCount += 1
        }

        override fun resumeAll() {
            resumeCount += 1
        }

        override fun cancelAll() {
            cancelCount += 1
        }

        fun totalCalls(): Int =
            enqueued.size + pauseCount + resumeCount + cancelCount
    }

    private fun handle(
        actions: RecordingActions,
        settings: AppSettings = AppSettings(
            automationEnabled = true,
            automationToken = token,
        ),
        action: String? = AutomationContract.ACTION,
        providedToken: String? = token,
        command: String? = "enqueue_url",
        url: String? = "https://a.example/watch?v=1",
        extraKeys: Set<String> = setOf("token", "command", "url"),
        hasData: Boolean = false,
    ): Boolean = handleAutomationIntent(
        settings = settings,
        action = action,
        providedToken = providedToken,
        command = command,
        url = url,
        extraKeys = extraKeys,
        hasData = hasData,
        actions = actions,
    )

    @Test
    fun acceptedEnqueueDispatchesPlannedSpec() {
        val actions = RecordingActions()
        assertTrue(handle(actions))
        assertEquals(1, actions.enqueued.size)
        val (specs, wifiOnly) = actions.enqueued.single()
        assertEquals(1, specs.size)
        assertEquals("https://a.example/watch?v=1", specs.single().url)
        assertEquals(null, wifiOnly)
    }

    @Test
    fun queueCommandsDispatchToMatchingAction() {
        val actions = RecordingActions()
        listOf("pause_all", "resume_all", "cancel_all").forEach { command ->
            assertTrue(
                handle(
                    actions,
                    command = command,
                    url = null,
                    extraKeys = setOf("token", "command"),
                ),
            )
        }
        assertEquals(1, actions.pauseCount)
        assertEquals(1, actions.resumeCount)
        assertEquals(1, actions.cancelCount)
        assertTrue(actions.enqueued.isEmpty())
    }

    @Test
    fun rejectedIntentsDispatchNothing() {
        val actions = RecordingActions()
        assertFalse(
            handle(
                actions,
                settings = AppSettings(
                    automationEnabled = false,
                    automationToken = token,
                ),
            ),
        )
        assertFalse(handle(actions, providedToken = "x".repeat(43)))
        assertFalse(handle(actions, action = "com.example.OTHER"))
        assertFalse(handle(actions, command = "delete_all"))
        assertFalse(handle(actions, url = "ftp://a.example/file"))
        assertFalse(
            handle(
                actions,
                extraKeys = setOf("token", "command", "url", "arguments"),
            ),
        )
        assertFalse(handle(actions, hasData = true))
        assertEquals(0, actions.totalCalls())
    }
}

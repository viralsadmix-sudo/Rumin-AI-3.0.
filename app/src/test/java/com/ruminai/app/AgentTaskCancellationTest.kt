package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskCancellationTest {
    @Test fun cancellationBlocksQueuedTaskUntilFinished() {
        val id = "cancel-test-one"
        AgentTaskCancellation.register(id)
        assertFalse(AgentTaskCancellation.isCancelled(id))
        AgentTaskCancellation.cancel(id)
        assertTrue(AgentTaskCancellation.isCancelled(id))
        AgentTaskCancellation.finish(id)
        assertFalse(AgentTaskCancellation.isCancelled(id))
    }

    @Test fun cancelAllMarksEveryActiveTask() {
        val first = "cancel-test-all-a"
        val second = "cancel-test-all-b"
        AgentTaskCancellation.register(first)
        AgentTaskCancellation.register(second)
        AgentTaskCancellation.cancel()
        assertTrue(AgentTaskCancellation.isCancelled(first))
        assertTrue(AgentTaskCancellation.isCancelled(second))
        AgentTaskCancellation.finish(first)
        AgentTaskCancellation.finish(second)
        assertEquals(0, AgentTaskCancellation.activeCount())
    }

    @Test fun approvalReentryCannotClearAnAlreadyCancelledTask() {
        val id = "cancel-test-approval-reentry"
        AgentTaskCancellation.register(id)
        AgentTaskCancellation.cancel(id)
        AgentTaskCancellation.register(id)
        assertTrue(AgentTaskCancellation.isCancelled(id))
        AgentTaskCancellation.finish(id)
        assertFalse(AgentTaskCancellation.isCancelled(id))
    }

    @Test fun cancellationBeforeNativeBridgeRegistrationIsNotLost() {
        val id = "cancel-test-bridge-race"
        // JavaScript can cancel its waiter before the queued @JavascriptInterface
        // callback is processed on Android's bridge/UI thread.
        AgentTaskCancellation.cancel(id)
        AgentTaskCancellation.register(id)
        assertTrue(AgentTaskCancellation.isCancelled(id))
        AgentTaskCancellation.finish(id)
        assertFalse(AgentTaskCancellation.isCancelled(id))
        assertEquals(0, AgentTaskCancellation.activeCount())
    }
}

package com.ruminai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentTaskStateTest {
    @Test fun runningTaskCanBeInterruptedAndRecovered() {
        assertTrue(AgentTaskState.RUNNING.canTransitionTo(AgentTaskState.INTERRUPTED))
        assertTrue(AgentTaskState.INTERRUPTED.canTransitionTo(AgentTaskState.PLANNING))
        assertTrue(AgentTaskState.INTERRUPTED.canTransitionTo(AgentTaskState.RUNNING))
    }

    @Test fun approvalWaitCanResumeOnlyAfterDecision() {
        assertTrue(AgentTaskState.WAITING_PERMISSION.canTransitionTo(AgentTaskState.RUNNING))
        assertTrue(AgentTaskState.WAITING_PERMISSION.canTransitionTo(AgentTaskState.CANCELLED))
        assertFalse(AgentTaskState.WAITING_PERMISSION.canTransitionTo(AgentTaskState.COMPLETED))
    }

    @Test fun terminalStatesCannotRestartSilently() {
        assertFalse(AgentTaskState.COMPLETED.canTransitionTo(AgentTaskState.RUNNING))
        assertFalse(AgentTaskState.CANCELLED.canTransitionTo(AgentTaskState.RUNNING))
        assertFalse(AgentTaskState.FAILED.canTransitionTo(AgentTaskState.RUNNING))
    }

    @Test fun unknownPersistedStateIsRejected() {
        assertNull(AgentTaskState.from("background_magic"))
        assertTrue(AgentTaskState.from("running") === AgentTaskState.RUNNING)
    }

    @Test fun verificationIncompleteMayRetryButCannotPretendCompleted() {
        assertTrue(AgentTaskState.VERIFICATION_INCOMPLETE.canTransitionTo(AgentTaskState.RUNNING))
        assertFalse(AgentTaskState.VERIFICATION_INCOMPLETE.canTransitionTo(AgentTaskState.COMPLETED))
    }
}

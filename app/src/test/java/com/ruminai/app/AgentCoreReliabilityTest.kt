package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCoreReliabilityTest {
    @Test fun plannerNormalizesToolNamesAndBoundsArguments() {
        val planner = AgentPlanner(AgentToolRegistry())
        val plan = planner.createPlan(
            "task-normalize",
            " COMMAND ",
            " HOME ",
            "x".repeat(2500),
            "y".repeat(2501)
        )

        assertNotNull(plan)
        assertEquals("command", plan!!.category)
        assertEquals("home", plan.action)
        assertEquals(2000, plan.firstArgument.length)
        assertEquals(2000, plan.secondArgument.length)
    }

    @Test fun plannerRejectsBlankIdsAndUnregisteredTools() {
        val planner = AgentPlanner(AgentToolRegistry())
        assertNull(planner.createPlan("", "command", "home", "", ""))
        assertNull(planner.createPlan("task-invalid-category", "unknown", "home", "", ""))
        assertNull(planner.createPlan("task-invalid-action", "command", "delete_everything", "", ""))
    }

    @Test fun verifierRequiresSuccessfulCallbackAndNonBlankEvidence() {
        assertTrue(AgentVerifier.verifyCallback(true, "স্ক্রিনে ফলাফল দেখা গেছে"))
        assertFalse(AgentVerifier.verifyCallback(false, "ব্যর্থ"))
        assertFalse(AgentVerifier.verifyCallback(true, "  "))
        assertTrue(AgentVerifier.verifyNativeJson("""{"ok":true,"message":"verified"}"""))
        assertFalse(AgentVerifier.verifyNativeJson("""{"ok":false,"message":"failed"}"""))
        assertFalse(AgentVerifier.verifyNativeJson("""{"ok":true,"message":" "}"""))
        assertFalse(AgentVerifier.verifyNativeJson("not-json"))
    }

    @Test fun executorRejectsDuplicateStartAndCompletesOnlyOnce() {
        val logger = AgentLogger()
        val executor = AgentExecutor(logger)
        val plan = AgentPlan("task-once", "command", "home", "", "", 1L)

        assertTrue(executor.begin(plan))
        assertFalse(executor.begin(plan))
        assertTrue(executor.complete(plan.taskId, true, "Home screen verified"))
        assertFalse(executor.complete(plan.taskId, true, "duplicate callback"))
        assertEquals(listOf("running", "succeeded"), executor.recentEvents().map { it.state })
    }

    @Test fun executorRecordsFailedVerificationInsteadOfSuccess() {
        val logger = AgentLogger()
        val executor = AgentExecutor(logger)
        val plan = AgentPlan("task-failed", "accessibility", "inspect_screen", "", "", 1L)

        assertTrue(executor.begin(plan))
        assertFalse(executor.complete(plan.taskId, true, " "))
        assertEquals("failed", executor.recentEvents().last().state)
    }

    @Test fun loggerKeepsOnlyConfiguredNumberOfRecentEvents() {
        val logger = AgentLogger(capacity = 2)
        repeat(3) { index ->
            logger.record(AgentLogEvent(index.toLong(), "task-$index", "home", "running", "event-$index"))
        }

        assertEquals(listOf("task-1", "task-2"), logger.snapshot().map { it.taskId })
    }
}

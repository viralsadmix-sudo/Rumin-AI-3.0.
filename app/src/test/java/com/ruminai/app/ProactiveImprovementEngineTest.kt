package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class ProactiveImprovementEngineTest {
    @Test fun unknownEvidenceNeverInventsSpecificBlocker() {
        assertEquals(ImprovementBlocker.UNKNOWN, ProactiveImprovementEngine.diagnose("some vague error"))
    }

    @Test fun structuredEvidenceMapsToSpecificBlocker() {
        assertEquals(ImprovementBlocker.OS_RESTRICTION, ProactiveImprovementEngine.diagnose("os_restriction"))
        assertEquals(ImprovementBlocker.MISSING_PERMISSION, ProactiveImprovementEngine.diagnose("missing_permission"))
    }

    @Test fun taskRequiresAUserGoal() {
        assertNull(ProactiveImprovementEngineTestFactory.parse(JSONObject().put("goal", "")))
    }

    @Test fun taskRoundTripsWithoutLosingStatusOrEvidence() {
        val now = System.currentTimeMillis()
        val task = ImprovementTask(
            "task-1", "Bluetooth off", ImprovementBlocker.OS_RESTRICTION,
            "Android restricts direct toggle", "Open Quick Settings", ImprovementPriority.HIGH,
            ImprovementStatus.PENDING, "api_restricted", now, now, 0L
        )
        val decoded = ImprovementTask.fromJson(task.toJson())
        assertNotNull(decoded)
        assertEquals(task, decoded)
    }

    @Test fun invalidStatusCannotBeAccepted() {
        assertEquals(null, ImprovementStatus.from("done-ish"))
        assertTrue(ImprovementStatus.from("verified_complete") == ImprovementStatus.VERIFIED_COMPLETE)
    }

    @Test fun verifiedCompletionRequiresEvidence() {
        val task = ImprovementTask(
            "task-2", "Wi-Fi off", ImprovementBlocker.OS_RESTRICTION,
            "Android restriction", "Quick Settings alternative", ImprovementPriority.NORMAL,
            ImprovementStatus.PENDING, "", 1L, 1L, 0L
        )
        assertTrue(task.copy(status = ImprovementStatus.PENDING).evidence.isBlank())
        assertEquals(false, ProactiveImprovementEngine.hasVerificationEvidence(""))
        assertEquals(true, ProactiveImprovementEngine.hasVerificationEvidence("fresh screen shows completed task"))
        assertEquals(ImprovementStatus.VERIFIED_COMPLETE, ImprovementStatus.from("verified_complete"))
    }

}

private object ProactiveImprovementEngineTestFactory {
    fun parse(json: JSONObject): ImprovementTask? = ImprovementTask.fromJson(json)
}

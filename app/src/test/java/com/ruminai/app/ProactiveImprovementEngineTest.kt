package com.ruminai.app

import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ProactiveImprovementEngineTest {
    private lateinit var context: Context

    @Before fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("rumin_proactive_improvements", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("rumin_improvement_reminders", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun unknownEvidenceNeverInventsSpecificBlocker() {
        assertEquals(ImprovementBlocker.UNKNOWN, ProactiveImprovementEngine.diagnose("some vague error"))
        assertEquals(ImprovementBlocker.UNKNOWN, ProactiveImprovementEngine.diagnose("provider_unavailable maybe"))
    }

    @Test fun allStructuredBlockerCodesAreRecognized() {
        ImprovementBlocker.entries.forEach { blocker ->
            assertEquals(blocker, ProactiveImprovementEngine.diagnose(blocker.wireValue))
        }
    }

    @Test fun taskRequiresAUserGoal() {
        assertNull(ProactiveImprovementEngine.create(context, "  ", "unknown", "reason", "next", "normal"))
        assertTrue(ProactiveImprovementEngine.list(context).isEmpty())
    }

    @Test fun taskPersistsAcrossReadsAndDeduplicatesOpenGoals() {
        val first = ProactiveImprovementEngine.create(context, "Bluetooth off", "os_restriction",
            "Android restriction", "Open Quick Settings", "high", "api=restricted")
        val second = ProactiveImprovementEngine.create(context, "bluetooth OFF", "os_restriction",
            "repeat", "repeat", "normal")
        assertNotNull(first)
        assertEquals(first!!.id, second!!.id)
        assertEquals(1, ProactiveImprovementEngine.list(context).size)
        assertEquals(first, ProactiveImprovementEngine.list(context).single())
    }

    @Test fun verifiedCompletionRequiresEvidenceAndPersists() {
        val task = ProactiveImprovementEngine.create(context, "Wi-Fi off", "unknown",
            "not confirmed", "inspect device", "normal")!!
        assertFalse(ProactiveImprovementEngine.updateStatus(context, task.id, "verified_complete", " "))
        assertTrue(ProactiveImprovementEngine.updateStatus(context, task.id, "verified_complete", "fresh state confirms"))
        val saved = ProactiveImprovementEngine.list(context).single()
        assertEquals(ImprovementStatus.VERIFIED_COMPLETE, saved.status)
        assertEquals("fresh state confirms", saved.evidence)
        assertEquals(0, ProactiveImprovementEngine.pendingCount(context))
    }

    @Test fun invalidStatusAndUnknownTaskAreRejected() {
        assertFalse(ProactiveImprovementEngine.updateStatus(context, "missing", "done", "proof"))
        assertNull(ImprovementStatus.from("done-ish"))
    }

    @Test fun clearingAgentCheckpointRemovesDurableResumeState() {
        val checkpoint = org.json.JSONObject()
            .put("goal", "Open YouTube")
            .put("step", 2)
            .put("status", "paused")
            .toString()
        assertTrue(AgentTaskStore.save(context, checkpoint))
        assertTrue(AgentTaskStore.hasPending(context))
        assertTrue(AgentTaskStore.load(context).contains("Open YouTube"))

        AgentTaskStore.clear(context)

        assertEquals("", AgentTaskStore.load(context))
        assertFalse(AgentTaskStore.hasPending(context))
    }

    @Test fun cancelledAgentCheckpointIsNotOfferedForResume() {
        val checkpoint = org.json.JSONObject()
            .put("goal", "Send a message")
            .put("step", 1)
            .put("status", "cancelled")
            .toString()
        assertTrue(AgentTaskStore.save(context, checkpoint))
        assertFalse(AgentTaskStore.hasPending(context))
        assertTrue(AgentTaskStore.load(context).contains("cancelled"))
    }

    @Test fun reminderCandidatesRespectStatusAndThrottle() {
        val task = ProactiveImprovementEngine.create(context, "Send report", "unknown",
            "pending", "review", "normal")!!
        val now = System.currentTimeMillis()
        assertEquals(1, ProactiveImprovementEngine.reminderCandidates(context, now).size)
        assertTrue(ProactiveImprovementEngine.markReminded(context, task.id, now))
        assertTrue(ProactiveImprovementEngine.reminderCandidates(context, now + 1000).isEmpty())
        assertEquals(1, ProactiveImprovementEngine.reminderCandidates(context, now + 86_400_001L).size)
    }

    @Test fun failureTextIsNotTreatedAsStructuredDiagnosis() {
        val task = ProactiveImprovementEngine.recordExecutionFailure(
            context, "Open app", "open_app", "Provider is probably unavailable"
        )!!
        assertEquals(ImprovementBlocker.UNKNOWN, task.blocker)
        assertTrue(task.evidence.contains("raw_error="))
    }

    @Test fun reminderSchedulerRequiresNotificationPermission() {
        val result = ImprovementReminderScheduler.schedule(
            context, "no-permission", "Reminder", "Body", System.currentTimeMillis() + 60_000
        )
        assertEquals("notification_permission_missing", result)
    }

    @Test @Config(sdk = [32]) fun reminderSchedulerSchedulesAndCancelsInexactAlarm() {
        val id = "reminder-test"
        val result = ImprovementReminderScheduler.schedule(
            context, id, "Reminder", "Body", System.currentTimeMillis() + 60_000
        )
        assertEquals("scheduled_inexact", result)
        assertTrue(ImprovementReminderScheduler.cancel(context, id))
        assertFalse(ImprovementReminderScheduler.cancel(context, id))
    }

    @Test fun deliveryWithoutNotificationPermissionDoesNotScheduleReminder() {
        val id = "permission-retry"
        assertEquals("notification_permission_missing", ImprovementReminderScheduler.schedule(
            context, id, "Reminder", "Body", System.currentTimeMillis() + 60_000
        ))
        assertFalse(ImprovementReminderScheduler.cancel(context, id))
    }

    @Test @Config(sdk = [32]) fun overdueReminderSurvivesRevokedPermissionAndRetriesAfterGrant() {
        val id = "permission-revoked-after-schedule"
        assertEquals("scheduled_inexact", ImprovementReminderScheduler.schedule(
            context, id, "Reminder", "Body", System.currentTimeMillis() + 60_000
        ))

        val prefs = context.getSharedPreferences("rumin_improvement_reminders", Context.MODE_PRIVATE)
        val stored = org.json.JSONArray(prefs.getString("items", "[]"))
        stored.getJSONObject(0).put("at", System.currentTimeMillis() - 1_000)
        assertTrue(prefs.edit().putString("items", stored.toString()).commit())

        ImprovementReminderScheduler.restore(context, notificationPermissionOverride = false)
        assertEquals(1, org.json.JSONArray(prefs.getString("items", "[]")).length())
        assertEquals(0, ImprovementReminderScheduler.deliverPending(context, notificationPermissionOverride = false))
        assertEquals(1, org.json.JSONArray(prefs.getString("items", "[]")).length())

        assertEquals(1, ImprovementReminderScheduler.deliverPending(context, notificationPermissionOverride = true))
        assertEquals(0, org.json.JSONArray(prefs.getString("items", "[]")).length())
        assertEquals(0, ImprovementReminderScheduler.deliverPending(context, notificationPermissionOverride = true))
    }

    @Test @Config(sdk = [32]) fun deliveryConsumesOneShotReminder() {
        val id = "deliver-once"
        assertEquals("scheduled_inexact", ImprovementReminderScheduler.schedule(
            context, id, "Reminder", "Body", System.currentTimeMillis() + 60_000
        ))
        ImprovementReminderScheduler.deliver(context, id)
        // Delivery consumes the stored one-shot item; it cannot be delivered a second time.
        assertFalse(ImprovementReminderScheduler.cancel(context, id))
        ImprovementReminderScheduler.deliver(context, id)
    }

    @Test @Config(sdk = [32]) fun invalidReminderIsRejected() {
        assertEquals("invalid_reminder", ImprovementReminderScheduler.schedule(
            context, "", "Reminder", "Body", System.currentTimeMillis() + 60_000
        ))
        assertEquals("invalid_reminder", ImprovementReminderScheduler.schedule(
            context, "past", "Reminder", "Body", System.currentTimeMillis() - 1
        ))
    }
}

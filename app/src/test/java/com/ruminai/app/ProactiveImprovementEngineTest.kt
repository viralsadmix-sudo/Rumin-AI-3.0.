package com.ruminai.app

import android.Manifest
import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf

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

    @Test fun reminderSchedulerSchedulesAndCancelsInexactAlarm() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val id = "reminder-test"
        val result = ImprovementReminderScheduler.schedule(
            context, id, "Reminder", "Body", System.currentTimeMillis() + 60_000
        )
        assertEquals("scheduled_inexact", result)
        assertTrue(ImprovementReminderScheduler.cancel(context, id))
        assertFalse(ImprovementReminderScheduler.cancel(context, id))
    }

    @Test fun deliveryWithoutNotificationPermissionKeepsReminderForRetry() {
        val id = "permission-retry"
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals("scheduled_inexact", ImprovementReminderScheduler.schedule(
            context, id, "Reminder", "Body", System.currentTimeMillis() + 60_000
        ))
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ImprovementReminderScheduler.deliver(context, id)
        assertTrue("Reminder must remain stored if notification permission is revoked", ImprovementReminderScheduler.cancel(context, id))
    }

    @Test fun deliveryAfterPermissionGrantConsumesOneShotReminder() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val id = "deliver-once"
        assertEquals("scheduled_inexact", ImprovementReminderScheduler.schedule(
            context, id, "Reminder", "Body", System.currentTimeMillis() + 60_000
        ))
        ImprovementReminderScheduler.deliver(context, id)
        // Delivery consumes the stored one-shot item; it cannot be delivered a second time.
        assertFalse(ImprovementReminderScheduler.cancel(context, id))
        ImprovementReminderScheduler.deliver(context, id)
    }

    @Test fun invalidReminderIsRejected() {
        shadowOf(context as android.app.Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertEquals("invalid_reminder", ImprovementReminderScheduler.schedule(
            context, "", "Reminder", "Body", System.currentTimeMillis() + 60_000
        ))
        assertEquals("invalid_reminder", ImprovementReminderScheduler.schedule(
            context, "past", "Reminder", "Body", System.currentTimeMillis() - 1
        ))
    }
}

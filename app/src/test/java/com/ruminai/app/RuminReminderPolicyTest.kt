package com.ruminai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminReminderPolicyTest {
    @Test fun acceptsOnlyBoundedFutureReminders() {
        val now = 1_000_000L
        assertTrue(RuminReminderPolicy.isValid("id-1", "Call", now + 60_000, now))
        assertFalse(RuminReminderPolicy.isValid("", "Call", now + 60_000, now))
        assertFalse(RuminReminderPolicy.isValid("id-1", "", now + 60_000, now))
        assertFalse(RuminReminderPolicy.isValid("id-1", "Call", now, now))
        assertFalse(RuminReminderPolicy.isValid("id-1", "Call", now + RuminReminderPolicy.MAX_FUTURE_MS + 1, now))
    }

    @Test fun rejectsOverlongReminderIdentifiersAndTitles() {
        val now = 1_000_000L
        assertFalse(RuminReminderPolicy.isValid("x".repeat(121), "Call", now + 60_000, now))
        assertFalse(RuminReminderPolicy.isValid("id", "x".repeat(121), now + 60_000, now))
    }
}

package com.ruminai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminTaskMemoryTest {
    @Test fun completionRequiresVerificationEvidence() {
        assertFalse(RuminTaskMemoryPolicy.canApplyStatus(RuminTaskMemoryStore.STATUS_COMPLETED, ""))
        assertFalse(RuminTaskMemoryPolicy.canApplyStatus(RuminTaskMemoryStore.STATUS_COMPLETED, "   "))
        assertTrue(RuminTaskMemoryPolicy.canApplyStatus(RuminTaskMemoryStore.STATUS_COMPLETED, "Regression test passed"))
    }

    @Test fun unfinishedStatesDoNotRequireCompletionEvidence() {
        assertTrue(RuminTaskMemoryPolicy.canApplyStatus(RuminTaskMemoryStore.STATUS_NOT_STARTED, ""))
        assertTrue(RuminTaskMemoryPolicy.canApplyStatus(RuminTaskMemoryStore.STATUS_IN_PROGRESS, ""))
        assertTrue(RuminTaskMemoryPolicy.canApplyStatus(RuminTaskMemoryStore.STATUS_BLOCKED, ""))
    }
}

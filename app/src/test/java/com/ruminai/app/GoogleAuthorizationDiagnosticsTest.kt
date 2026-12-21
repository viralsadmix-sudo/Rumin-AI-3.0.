package com.ruminai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleAuthorizationDiagnosticsTest {
    @Test
    fun unregisteredApiConsoleDetailOverridesGenericStatusEight() {
        val message = GoogleAuthorizationDiagnostics.message(
            8,
            "Unknown error [status=UNREGISTERED_ON_API_CONSOLE]",
            0
        )
        assertTrue(message.contains("Android OAuth Client"))
        assertTrue(message.contains("com.ruminai.app"))
        assertTrue(message.contains("SHA-1"))
        assertFalse(message.contains("Play services আপডেট করে"))
    }

    @Test
    fun plainStatusEightKeepsPlayServicesGuidance() {
        val message = GoogleAuthorizationDiagnostics.message(8, "Internal error", 0)
        assertTrue(message.contains("Google Play services"))
        assertFalse(message.contains("UNREGISTERED_ON_API_CONSOLE"))
    }
}

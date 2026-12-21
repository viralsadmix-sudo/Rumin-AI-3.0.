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
    fun unregisteredApiConsoleDetailShowsInstalledSignerFingerprint() {
        val fingerprint = "23:8D:40:E1:1B:C7:7D:CD:A3:68:B3:BC:21:D4:6D:6C:97:65:96:8D"
        val message = GoogleAuthorizationDiagnostics.message(
            8,
            "Unknown error [status=UNREGISTERED_ON_API_CONSOLE]",
            0,
            fingerprint
        )
        assertTrue(message.contains(fingerprint))
        assertTrue(message.contains("প্রকৃত SHA-1"))
    }

    @Test
    fun plainStatusEightKeepsPlayServicesGuidance() {
        val message = GoogleAuthorizationDiagnostics.message(8, "Internal error", 0)
        assertTrue(message.contains("Google Play services"))
        assertFalse(message.contains("UNREGISTERED_ON_API_CONSOLE"))
    }
}

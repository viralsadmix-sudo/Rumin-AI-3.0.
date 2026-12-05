package com.ruminai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCoordinateToolsTest {
    @Test fun coordinateTapAndSwipeAreRegisteredAndCompletable() {
        val core = AgentCore()
        assertTrue(core.begin("tap", "120,340", "", "accessibility", "tap-registry-test"))
        assertTrue(core.complete("tap-registry-test", true, "Tap gesture dispatched"))
        assertTrue(core.begin("swipe", "120,700,120,250", "", "accessibility", "swipe-registry-test"))
        assertTrue(core.complete("swipe-registry-test", true, "Swipe gesture dispatched"))
        assertTrue(core.begin("long_press", "120,340", "", "accessibility", "long-press-registry-test"))
        assertTrue(core.complete("long-press-registry-test", true, "Long press gesture dispatched"))
        assertTrue(core.begin("reply_sms", "latest", "আমি আসছি", "command", "reply-sms-registry-test"))
        assertTrue(core.complete("reply-sms-registry-test", true, "SMS reply action dispatched"))
        assertTrue(core.begin("open_app", "Spotify", "", "command", "dynamic-app-registry-test"))
        assertTrue(core.complete("dynamic-app-registry-test", true, "App launch requested"))
        assertTrue(core.begin("volumemute", "", "", "command", "volume-mute-registry-test"))
        assertTrue(core.complete("volume-mute-registry-test", true, "Volume muted"))
        assertTrue(core.begin("volumeunmute", "", "", "command", "volume-unmute-registry-test"))
        assertTrue(core.complete("volume-unmute-registry-test", true, "Volume unmuted"))
    }
}

class SecureApiKeyStoreTest {
    @Test fun onlyKnownProviderAndPrivateQueueKeysAreAccepted() {
        listOf(
            "rumin_gemini_key", "rumin_grok_key", "rumin_openai_key",
            "rumin_muse_key", "rumin_groqcloud_key", "rumin_phone_pending_events"
        ).forEach { assertTrue(SecureApiKeyStore.isAllowed(it)) }
        assertFalse(SecureApiKeyStore.isAllowed("arbitrary_secret"))
        assertFalse(SecureApiKeyStore.isAllowed("password"))
    }
}

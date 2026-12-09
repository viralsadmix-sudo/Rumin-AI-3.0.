package com.ruminai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminVoiceIntentGuardTest {
    @Test fun recognizesBengaliRequestsToReadCurrentScreen() {
        assertTrue(RuminVoiceIntentGuard.isScreenReadRequest("আমার স্ক্রিনের লেখাগুলো পড়ে শোনাও"))
        assertTrue(RuminVoiceIntentGuard.isScreenReadRequest("আমি এখন যে স্ক্রিনে আছি সেখানে কী আছে বলো"))
        assertTrue(RuminVoiceIntentGuard.isScreenReadRequest("আমার স্ক্রিনটা কি তুমি দেখতে পারছ"))
        assertTrue(RuminVoiceIntentGuard.isScreenReadRequest("আমি যে স্কিনে আছি সেখানকার লেখা পড়ে শোনাও"))
    }

    @Test fun recognizesEnglishScreenReadRequests() {
        assertTrue(RuminVoiceIntentGuard.isScreenReadRequest("Read the text on my screen"))
        assertTrue(RuminVoiceIntentGuard.isScreenReadRequest("What can you see on the screen?"))
    }

    @Test fun doesNotRouteOrdinaryConversationToScreenReader() {
        assertFalse(RuminVoiceIntentGuard.isScreenReadRequest("হ্যালো, কেমন আছো?"))
        assertFalse(RuminVoiceIntentGuard.isScreenReadRequest("WhatsApp Business খোলো"))
        assertFalse(RuminVoiceIntentGuard.isScreenReadRequest("আমার স্ক্রিনের brightness বাড়াও"))
    }
}

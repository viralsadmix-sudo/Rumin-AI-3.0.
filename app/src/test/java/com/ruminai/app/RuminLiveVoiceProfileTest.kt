package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminLiveVoiceProfileTest {
    @Test fun selectsWarmFemaleGeminiLiveVoice() {
        assertEquals("Sulafat", RuminLiveVoiceProfile.VOICE_NAME)
    }

    @Test fun defaultAddressIsRespectfulAndNotAffectionate() {
        val guidance = RuminLiveVoiceProfile.SYSTEM_GUIDANCE
        assertTrue(guidance.contains("ডিফল্ট মোডে ব্যবহারকারীকে সম্মানসূচক"))
        assertTrue(guidance.contains("girlfriend mode"))
        assertFalse(guidance.contains("ঠিক আছে সোনা, করছি"))
    }

    @Test fun guidanceDefinesNaturalBangladeshiBengaliDelivery() {
        val guidance = RuminLiveVoiceProfile.SYSTEM_GUIDANCE
        assertTrue(guidance.contains("স্বাভাবিক বাংলাদেশি বাংলা নারী কণ্ঠ"))
        assertTrue(guidance.contains("যান্ত্রিক রোবটের মতো"))
        assertTrue(guidance.contains("স্বাভাবিক বিরতি"))
        assertTrue(guidance.contains("যাচাইকৃত ফল"))
        assertTrue(guidance.contains("অপ্রয়োজনীয় ভূমিকা, পুনরাবৃত্তি"))
        assertTrue(guidance.contains("আবেগকে নিশ্চিত সত্য"))
        assertTrue(guidance.contains("বানানো শতাংশ বা সময়সীমা"))
    }
    @Test fun suppressesDeviceSpeechWhileGeminiLiveOwnsAudio() {
        assertTrue(LiveVoiceOutputPolicy.shouldSuppressDeviceSpeech(liveSessionActive = true))
    }

    @Test fun allowsDeviceSpeechWhenGeminiLiveIsInactive() {
        assertFalse(LiveVoiceOutputPolicy.shouldSuppressDeviceSpeech(liveSessionActive = false))
    }

}

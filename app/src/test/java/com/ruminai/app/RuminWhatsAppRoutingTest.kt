package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminWhatsAppRoutingTest {
    @Test fun businessRequestsAlwaysTargetWhatsAppBusinessPackage() {
        assertEquals("com.whatsapp.w4b", RuminWhatsAppRouting.targetPackage(true))
    }

    @Test fun personalRequestsKeepPersonalWhatsAppPackage() {
        assertEquals("com.whatsapp", RuminWhatsAppRouting.targetPackage(false))
    }

    @Test fun onlyFemaleLabelledBengaliTtsVoicesAreAccepted() {
        assertTrue(RuminVoicePolicy.isLikelyFemaleBengaliVoice("bn-in-x-bnf-network"))
        assertTrue(RuminVoicePolicy.isLikelyFemaleBengaliVoice("Bengali Female"))
        assertFalse(RuminVoicePolicy.isLikelyFemaleBengaliVoice("bn-in-x-bnm-network"))
        assertFalse(RuminVoicePolicy.isLikelyFemaleBengaliVoice("Bengali Male"))
    }

    @Test fun businessVoiceRequiresNativeApproval() {
        assertTrue(NativeSafetyPolicy.requiresApproval("whatsapp_business_voice"))
    }

    @Test fun whatsappIntroductionIsAddedExactlyOnce() {
        val intro = "আসসালামু আলাইকুম। আমি সাব্বির আহমেদ রুবেলের পক্ষ থেকে বলছি।"
        assertEquals("$intro কালকে মিটিং আছে।", NativeSafetyPolicy.whatsappSpokenText("কালকে মিটিং আছে।"))
        assertEquals(intro, NativeSafetyPolicy.whatsappSpokenText(intro))
    }
}

package com.ruminai.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FastIntentCommandParserTest {
    @Test fun parsesBengaliAndRomanBanglaAppLaunches() {
        assertEquals("youtube", FastIntentCommandParser.parseTarget("আমার YouTube এ ঢোকো"))
        assertEquals("facebook", FastIntentCommandParser.parseTarget("Facebook open karo"))
        assertEquals("whatsapp", FastIntentCommandParser.parseTarget("হোয়াটসঅ্যাপ খুলে দাও"))
        assertEquals("chrome", FastIntentCommandParser.parseTarget("ক্রোম খোলো"))
        assertEquals("youtube", FastIntentCommandParser.parseTarget("YouTube khule dao"))
        assertEquals("youtube", FastIntentCommandParser.parseTarget("আমার ইউটিউবটা খোলো"))
    }

    @Test fun multiStepRequestsAreNotInterceptedByFastLane() {
        assertNull(FastIntentCommandParser.parseTarget("YouTube খোলো তারপর সার্চ করো"))
        assertNull(FastIntentCommandParser.parseTarget("Facebook খুলে পোস্ট করে দাও"))
        assertNull(FastIntentCommandParser.parseTarget("YouTube এ নতুন ভিডিও খুঁজে দাও"))
    }

    @Test fun ordinaryConversationIsNotTreatedAsAnAppLaunch() {
        assertNull(FastIntentCommandParser.parseTarget("YouTube ভালো লাগে"))
        assertNull(FastIntentCommandParser.parseTarget("আজকের খবর কী"))
    }
}

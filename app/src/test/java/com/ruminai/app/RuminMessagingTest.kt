package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuminMessagingTest {
    @Test fun whatsappLinkKeepsInternationalNumbers() {
        assertEquals("14155552671", RuminMessaging.whatsappNumberForLink("+1 415 555 2671"))
        assertEquals("8801712345678", RuminMessaging.whatsappNumberForLink("+880 1712-345678"))
        assertEquals("8801712345678", RuminMessaging.whatsappNumberForLink("008801712345678"))
    }

    @Test fun whatsappLinkNormalizesBangladeshLocalNumbers() {
        assertEquals("8801712345678", RuminMessaging.whatsappNumberForLink("01712345678"))
        assertEquals("8801712345678", RuminMessaging.whatsappNumberForLink("1712345678"))
    }

    @Test fun whatsappLinkRejectsMissingOrImplausibleNumbers() {
        assertNull(RuminMessaging.whatsappNumberForLink(""))
        assertNull(RuminMessaging.whatsappNumberForLink("12345"))
    }
}

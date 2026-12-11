package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentCoreTest {
    @Test fun recentCallLogIsRegisteredAsAReadOnlyCommand() {
        val core = AgentCore()
        assertTrue(core.begin("recent_calls", "", "", "command", "recent-calls-test"))
        assertTrue(core.complete("recent-calls-test", true, "সাম্প্রতিক কল লগ পড়া হয়েছে।"))
        assertFalse(core.complete("recent-calls-test", true, "একই কাজ দ্বিতীয়বার সম্পন্ন করা যাবে না।"))
    }

    @Test fun whatsappVoiceIsRegisteredInTheUniversalAgent() {
        val core = AgentCore()
        assertTrue(core.begin("whatsapp_voice", "Any contact", "আসসালামু আলাইকুম। পরীক্ষা।", "command", "whatsapp-voice-test"))
        assertTrue(core.complete("whatsapp-voice-test", true, "অডিও share screen খোলা হয়েছে; এখনো পাঠানো হয়নি।"))
    }

    @Test fun whatsappBusinessVoiceIsRegisteredInTheUniversalAgent() {
        val core = AgentCore()
        assertTrue(core.begin("whatsapp_business_voice", "Sabbir Ahmed 304", "কালকে মিটিং আছে।", "command", "whatsapp-business-voice-test"))
        assertTrue(core.complete("whatsapp-business-voice-test", true, "WhatsApp Business audio share screen opened; not sent."))
    }

    @Test fun whatsappTextIsRegisteredInTheUniversalAgent() {
        val core = AgentCore()
        assertTrue(core.begin("whatsapp_text", "Rahim", "কাল দেখা হবে।", "command", "whatsapp-text-test"))
        assertTrue(core.complete("whatsapp-text-test", true, "WhatsApp composer খোলা হয়েছে; এখনো পাঠানো হয়নি।"))
    }

    @Test fun dispatchedScreenActionRemainsPendingUntilFreshScreenVerification() {
        val core = AgentCore()
        val taskId = "screen-dispatch-pending-test"
        assertTrue(core.begin("click_text", "Send", "", "accessibility", taskId))
        assertTrue(core.complete(taskId, true, "Android accepted the click", verificationPending = true))
        assertEquals("awaiting_verification", core.recentEvents().last().state)
        assertFalse(core.complete(taskId, true, "duplicate callback"))
    }

    @Test fun screenActionRequiresFreshChangedFingerprintToVerify() {
        assertTrue(AgentActionVerification.hasMeaningfulChange("before-123", "after-456"))
        assertFalse(AgentActionVerification.hasMeaningfulChange("same", "same"))
        assertFalse(AgentActionVerification.hasMeaningfulChange(null, "after-456"))
        assertFalse(AgentActionVerification.hasMeaningfulChange("before-123", null))
        assertFalse(AgentActionVerification.hasMeaningfulChange("", "after-456"))
    }

    @Test fun reminderToolsAreRegistered() {
        val core = AgentCore()
        assertTrue(core.begin("schedule_reminder", "পরীক্ষা", "{\\"atMillis\\":9999999999999}", "command", "reminder-schedule-test"))
        assertTrue(core.complete("reminder-schedule-test", true, "reminder scheduled"))
        assertTrue(core.begin("cancel_reminder", "reminder-id", "", "command", "reminder-cancel-test"))
        assertTrue(core.complete("reminder-cancel-test", true, "reminder cancelled"))
        assertTrue(core.begin("list_reminders", "", "", "command", "reminder-list-test"))
        assertTrue(core.complete("reminder-list-test", true, "[]"))
    }

    @Test fun unknownNativeCommandIsRejected() {
        val core = AgentCore()
        assertFalse(core.begin("read_private_database", "", "", "command", "unknown-tool-test"))
    }
}

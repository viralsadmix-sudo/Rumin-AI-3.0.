package com.ruminai.app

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

    @Test fun whatsappTextIsRegisteredInTheUniversalAgent() {
        val core = AgentCore()
        assertTrue(core.begin("whatsapp_text", "Rahim", "কাল দেখা হবে।", "command", "whatsapp-text-test"))
        assertTrue(core.complete("whatsapp-text-test", true, "WhatsApp composer খোলা হয়েছে; এখনো পাঠানো হয়নি।"))
    }

    @Test fun unknownNativeCommandIsRejected() {
        val core = AgentCore()
        assertFalse(core.begin("read_private_database", "", "", "command", "unknown-tool-test"))
    }
}

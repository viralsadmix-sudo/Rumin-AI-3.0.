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

    @Test fun unknownNativeCommandIsRejected() {
        val core = AgentCore()
        assertFalse(core.begin("read_private_database", "", "", "command", "unknown-tool-test"))
    }
}

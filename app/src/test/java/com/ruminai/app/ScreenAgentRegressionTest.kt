package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenAgentRegressionTest {
    @Test fun naturalBengaliScreenQuestionsRouteToNativeInspection() {
        listOf(
            "আমার স্ক্রিনটা কি দেখতে পারতেছো?",
            "আমি যে এখন যে স্ক্রিনটা আছি এইটার যে লেখাগুলো আছে এগুলো আমাকে পড়ে শোনাও",
            "এখন আমি কোন অ্যাপে আছি?",
            "আমি এখন কোন স্ক্রিনে আছি?",
            "এই পেজে কী লেখা আছে?"
        ).forEach { assertTrue("Must inspect current screen: $it", RuminVoiceIntentGuard.isScreenReadRequest(it)) }
    }

    @Test fun ordinaryConversationDoesNotTriggerScreenInspection() {
        listOf(
            "হ্যালো, কেমন আছো?",
            "ইউটিউব খোলো",
            "স্ক্রিনশট কীভাবে নিতে হয়?"
        ).forEach { assertFalse("Must not inspect screen: $it", RuminVoiceIntentGuard.isScreenReadRequest(it)) }
    }

    @Test fun screenOcrMergesBengaliAndLatinAndDeduplicatesLines() {
        assertEquals(
            "Settings\nবাংলা লেখা\nOpen",
            ScreenOcrText.merge("Settings\nবাংলা লেখা", "বাংলা লেখা\nOpen")
        )
    }

    @Test fun screenOcrOutputIsBounded() {
        val longLine = "ক".repeat(9000)
        assertTrue(ScreenOcrText.merge(longLine).length <= 8000)
    }
}

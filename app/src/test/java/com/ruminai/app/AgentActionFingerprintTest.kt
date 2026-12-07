package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentActionFingerprintTest {
    @Test fun fingerprintIsStableAndDoesNotExposeMessageText() {
        val message = "ব্যক্তিগত বার্তা: কাল দেখা হবে"
        val first = AgentActionFingerprint.create("task-1", "whatsapp_voice", "Rahim", message)
        val second = AgentActionFingerprint.create("task-1", "whatsapp_voice", "Rahim", message)
        assertEquals(first, second)
        assertEquals(64, first.length)
        assertTrue(first.matches(Regex("[0-9a-f]{64}")))
        assertTrue(!first.contains("Rahim"))
        assertTrue(!first.contains(message))
    }

    @Test fun changingTaskOrPayloadCreatesDifferentClaim() {
        val base = AgentActionFingerprint.create("task-1", "whatsapp_text", "Rahim", "কাল দেখা হবে")
        assertNotEquals(base, AgentActionFingerprint.create("task-2", "whatsapp_text", "Rahim", "কাল দেখা হবে"))
        assertNotEquals(base, AgentActionFingerprint.create("task-1", "whatsapp_text", "Karim", "কাল দেখা হবে"))
        assertNotEquals(base, AgentActionFingerprint.create("task-1", "whatsapp_text", "Rahim", "আজ দেখা হবে"))
        assertNotEquals(base, AgentActionFingerprint.create("task-1", "whatsapp_voice", "Rahim", "কাল দেখা হবে"))
    }
}

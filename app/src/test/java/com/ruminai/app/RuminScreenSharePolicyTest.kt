package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminScreenSharePolicyTest {
    @Test
    fun scalesLandscapeFramesWithoutExceedingMaximumDimension() {
        assertEquals(Pair(720, 405), RuminScreenSharePolicy.scaledDimensions(1920, 1080, 720))
    }

    @Test
    fun scalesPortraitFramesWithoutChangingOrientation() {
        assertEquals(Pair(324, 720), RuminScreenSharePolicy.scaledDimensions(1080, 2400, 720))
    }

    @Test
    fun keepsSmallFramesAtTheirOriginalSize() {
        assertEquals(Pair(320, 240), RuminScreenSharePolicy.scaledDimensions(320, 240, 720))
    }

    @Test
    fun rejectsInvalidDimensions() {
        assertFalse(runCatching { RuminScreenSharePolicy.scaledDimensions(0, 1080, 720) }.isSuccess)
    }

    @Test
    fun throttlesFramesToConfiguredInterval() {
        assertTrue(RuminScreenSharePolicy.shouldSendFrame(1_000, 0, 1_800))
        assertFalse(RuminScreenSharePolicy.shouldSendFrame(2_799, 1_000, 1_800))
        assertTrue(RuminScreenSharePolicy.shouldSendFrame(2_800, 1_000, 1_800))
    }
}

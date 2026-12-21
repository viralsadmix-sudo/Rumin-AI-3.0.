package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Test

class InstalledAppSigningFingerprintTest {
    @Test
    fun sha1UsesColonSeparatedUppercaseHex() {
        assertEquals(
            "A9:99:3E:36:47:06:81:6A:BA:3E:25:71:78:50:C2:6C:9C:D0:D8:9D",
            InstalledAppSigningFingerprint.sha1Certificate("abc".toByteArray())
        )
    }
}

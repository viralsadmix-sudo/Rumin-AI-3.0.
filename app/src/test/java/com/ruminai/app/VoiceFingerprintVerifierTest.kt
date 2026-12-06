package com.ruminai.app

import org.junit.Assert.*
import org.junit.Test

class VoiceFingerprintVerifierTest {
    @Test fun identicalVectorsHaveSimilarityOne() {
        assertEquals(1f, VoiceFingerprintVerifier.cosineSimilarity(floatArrayOf(1f, 2f), floatArrayOf(1f, 2f))!!, 0.0001f)
    }

    @Test fun oppositeVectorsHaveSimilarityMinusOne() {
        assertEquals(-1f, VoiceFingerprintVerifier.cosineSimilarity(floatArrayOf(1f, 0f), floatArrayOf(-1f, 0f))!!, 0.0001f)
    }

    @Test fun mismatchedDimensionsAreRejected() {
        assertNull(VoiceFingerprintVerifier.cosineSimilarity(floatArrayOf(1f), floatArrayOf(1f, 2f)))
    }

    @Test fun zeroVectorsAreRejected() {
        assertNull(VoiceFingerprintVerifier.cosineSimilarity(floatArrayOf(0f, 0f), floatArrayOf(1f, 0f)))
    }

    @Test fun nonFiniteValuesAreRejected() {
        assertNull(VoiceFingerprintVerifier.cosineSimilarity(floatArrayOf(Float.NaN), floatArrayOf(1f)))
    }

    @Test fun thresholdIsAppliedWithoutInventingDefault() {
        val match = VoiceFingerprintVerifier.verify(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f), 0.8f)
        assertNotNull(match)
        assertTrue(match!!.matched)
        assertNull(VoiceFingerprintVerifier.verify(floatArrayOf(1f), floatArrayOf(1f), Float.NaN))
    }

    @Test fun aggregationNormalizesAndCombinesSamples() {
        val result = VoiceFingerprintVerifier.aggregate(
            listOf(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f))
        )!!
        assertEquals(1f, result[0], 0.0001f)
        assertEquals(0f, result[1], 0.0001f)
    }

    @Test fun aggregationRejectsInvalidSample() {
        assertNull(VoiceFingerprintVerifier.aggregate(listOf(floatArrayOf(1f, 0f), floatArrayOf(0f, 0f))))
    }
}

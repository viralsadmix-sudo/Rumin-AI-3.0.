package com.ruminai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminSpeechGuardTest {
    @Test fun prefersBengaliAlternativeWhenTopHypothesisIsHindi() {
        val selected = RuminSpeechGuard.selectBestTranscript(
            listOf("फेसबुक खोलो", "ফেসবুক খোলো", "Open Facebook"),
            floatArrayOf(0.96f, 0.72f, 0.91f)
        )
        assertEquals("ফেসবুক খোলো", selected)
        assertFalse(RuminSpeechGuard.isLikelyWrongLanguageTranscript(selected))
    }

    @Test fun choosesHighestConfidenceBengaliHypothesis() {
        val selected = RuminSpeechGuard.selectBestTranscript(
            listOf("ফেসবুক খোলো", "ইনস্টাগ্রাম খোলো"),
            floatArrayOf(0.61f, 0.89f)
        )
        assertEquals("ইনস্টাগ্রাম খোলো", selected)
    }

    @Test fun keepsBestAvailableEnglishHypothesisWhenNoBengaliAlternativeExists() {
        val selected = RuminSpeechGuard.selectBestTranscript(
            listOf("Open Facebook", "Open Instagram"),
            floatArrayOf(0.55f, 0.88f)
        )
        assertEquals("Open Instagram", selected)
    }

    @Test fun rejectsDevanagariWhenBengaliWasRequested() {
        assertTrue(RuminSpeechGuard.isLikelyWrongLanguageTranscript("यह अपनी है"))
    }

    @Test fun rejectsCommonSpanishAndPortugueseRecognitionDrift() {
        assertTrue(RuminSpeechGuard.isLikelyWrongLanguageTranscript("Ha pasado un año desde la última"))
        assertTrue(RuminSpeechGuard.isLikelyWrongLanguageTranscript("Tá muito minha voz"))
    }

    @Test fun rejectsItalianRecognitionDrift() {
        assertTrue(RuminSpeechGuard.isLikelyWrongLanguageTranscript("Ho passato il game"))
        assertTrue(RuminSpeechGuard.isLikelyWrongLanguageTranscript("Sono stato oggi"))
    }

    @Test fun acceptsBengaliEvenWhenItContainsEnglishNamesAndNumbers() {
        assertFalse(RuminSpeechGuard.isLikelyWrongLanguageTranscript("সাব্বির আহমেদ Sabbir Ahmed 304"))
    }

    @Test fun acceptsShortEnglishGreetingsAndNames() {
        assertFalse(RuminSpeechGuard.isLikelyWrongLanguageTranscript("Hello"))
        assertFalse(RuminSpeechGuard.isLikelyWrongLanguageTranscript("Durgadasa"))
    }

    @Test fun emptyTranscriptIsNotMisclassified() {
        assertFalse(RuminSpeechGuard.isLikelyWrongLanguageTranscript(""))
    }
}

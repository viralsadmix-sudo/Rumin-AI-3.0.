package com.ruminai.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuminSpeechGuardTest {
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

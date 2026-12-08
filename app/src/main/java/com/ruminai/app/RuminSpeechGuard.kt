package com.ruminai.app

/** Rejects obvious speech-recognition language drift before it becomes an executable command. */
internal object RuminSpeechGuard {
    private val spanishPortugueseHints = listOf(
        Regex("\\b(?:ha|pasado|año|ano|desde|última|ultima|último|ultimo|muito|minha|voz|não|nao|você|voce|estou|obrigado)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:una|un|el|la|los|las|por|para|tá|ta)\\b", RegexOption.IGNORE_CASE)
    )

    fun isLikelyWrongLanguageTranscript(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        val hasBengali = text.any { it in '\u0980'..'\u09FF' }
        if (hasBengali) return false

        // Devanagari output is a strong mismatch for the Bengali-first voice flow.
        if (text.any { it in '\u0900'..'\u097F' }) return true

        // Speech services sometimes ignore bn-BD and return common Spanish/Portuguese phrases.
        // Require several distinct hints so ordinary English names such as "Hello" are not blocked.
        val distinctHints = spanishPortugueseHints
            .flatMap { regex -> regex.findAll(text).map { it.value.lowercase() }.toList() }
            .distinct()
        return distinctHints.size >= 3
    }

    fun rejectionMessage(): String =
        "বস, আপনার কথাটি বাংলা হিসেবে ঠিকভাবে শনাক্ত হয়নি। ভুল ভাষার কমান্ড চালাইনি। অনুগ্রহ করে বাংলায় আরেকবার বলুন।"
}

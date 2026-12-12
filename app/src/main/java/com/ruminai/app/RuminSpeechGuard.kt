package com.ruminai.app

/** Rejects obvious speech-recognition language drift before it becomes an executable command. */
internal object RuminSpeechGuard {
    private val spanishPortugueseHints = listOf(
        Regex("\\b(?:ha|pasado|año|ano|desde|última|ultima|último|ultimo|muito|minha|voz|não|nao|você|voce|estou|obrigado)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:una|un|el|la|los|las|por|para|tá|ta)\\b", RegexOption.IGNORE_CASE)
    )
    private val italianHints = Regex(
        "\\b(?:ho|passato|il|sono|stato|stata|della|dello|perché|perche|grazie|buongiorno|ciao|gioco|giocato|questa|questo|oggi|non|che|una)\\b",
        RegexOption.IGNORE_CASE
    )

    fun isLikelyWrongLanguageTranscript(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        val hasBengali = text.any { it in '\u0980'..'\u09FF' }
        if (hasBengali) return false

        val normalized = text.lowercase()
            .replace(Regex("[¿?¡!.,;:]"), " ")
            .replace(Regex("\\\\s+"), " ").trim()
        if (normalized in setOf("si", "sí", "por si", "por si por si", "en que puedo ayudarte", "en que puedo ayudarte hoy")) return true

        // Devanagari output is a strong mismatch for the Bengali-first voice flow.
        if (text.any { it in '\u0900'..'\u097F' }) return true

        // Speech services sometimes ignore bn-BD and return Spanish, Portuguese, or Italian phrases.
        // Require several distinct hints so ordinary English names such as "Hello" are not blocked.
        val distinctHints = spanishPortugueseHints
            .flatMap { regex -> regex.findAll(text).map { it.value.lowercase() }.toList() }
            .distinct()
        val italianDistinctHints = italianHints.findAll(text).map { it.value.lowercase() }.distinct().count()
        return distinctHints.size >= 3 || italianDistinctHints >= 2
    }

    fun rejectionMessage(): String =
        "বস, আপনার কথাটি পরিষ্কারভাবে শনাক্ত করতে পারিনি, তাই ভুল কাজ চালাইনি। আরেকবার বলুন অথবা লিখে দিন."
}

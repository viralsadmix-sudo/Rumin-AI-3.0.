package com.ruminai.app

/** Deterministic routing for explicit requests to read the currently visible screen. */
internal object RuminVoiceIntentGuard {
    fun isScreenReadRequest(raw: String): Boolean {
        val text = raw.trim().lowercase()
        if (text.isEmpty()) return false
        val mentionsScreen = Regex("(স্ক্রিন|স্ক্রীন|স্কিন|screen)").containsMatchIn(text)
        val asksToReadOrDescribe = Regex(
            "(পড়|পড়|পড়ে|পড়ে|লেখা|লেখাগুলো|কি আছে|কী আছে|কোথায়|কোথায়|বলো|বল|দেখ|শোনাও|read|describe|what.{0,20}screen|what.{0,20}see|where.{0,20}am i)",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(text)
        return mentionsScreen && asksToReadOrDescribe
    }
}

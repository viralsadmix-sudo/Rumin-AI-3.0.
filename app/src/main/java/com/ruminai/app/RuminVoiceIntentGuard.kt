package com.ruminai.app

/** Deterministic routing for explicit requests to inspect or read the currently visible screen. */
internal object RuminVoiceIntentGuard {
    fun isScreenReadRequest(raw: String): Boolean {
        val text = raw.trim().lowercase()
        if (text.isEmpty()) return false

        val mentionsVisibleContext = Regex(
            "(স্ক্রিন|স্ক্রীন|স্কিন|screen|এই পেজ|এই পৃষ্ঠা|এই অ্যাপ|বর্তমান অ্যাপ|current app|this page|this app)"
        ).containsMatchIn(text)
        val asksToInspect = Regex(
            "(পড়|পড়|পড়ে|পড়ে|লেখা|লেখাগুলো|কি আছে|কী আছে|কোথায়|কোথায়|কোন 앱|কোন অ্যাপ|কোন পেজ|কোন স্ক্রিন|দেখ|দেখাচ্ছে|দেখতে|পারতেছ|পারছ|শোনাও|বলো|বল|read|describe|see|view|what.{0,24}(screen|page|app)|where.{0,24}am i)",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(text)

        val asksCurrentLocation = Regex(
            "((এখন|বর্তমানে|এই মুহূর্তে).{0,24}(আমি|আমরা)|(আমি|আমরা).{0,16}(এখন|বর্তমানে)).{0,24}(কোথায়|কোথায়|কোন অ্যাপে|কোন পেজে|কোন স্ক্রিনে)"
        ).containsMatchIn(text)

        return (mentionsVisibleContext && asksToInspect) || asksCurrentLocation
    }
}

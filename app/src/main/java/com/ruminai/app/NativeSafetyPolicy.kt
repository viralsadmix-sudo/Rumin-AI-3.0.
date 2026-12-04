package com.ruminai.app

/**
 * Fail-closed policy for native actions that can create consequential side effects.
 * The OS confirmation dialog remains the final approval surface.
 */
internal object NativeSafetyPolicy {
    private val sensitiveText = Regex(
        "(?i)(send(?:\\s+money|\\s+message)?|পাঠান|পাঠাও|সেন্ড|call|কল|ডায়াল|ডায়াল|pay|payment|পেমেন্ট|purchase|buy|কিনুন|কেনাকাটা|delete|মুছ|ডিলিট|remove|রিমুভ|post|পোস্ট|publish|পাবলিশ|শেয়ার|শেয়ার|share|submit|সাবমিট|confirm|নিশ্চিত|approve|অনুমোদন|প্রকাশ|transfer|ট্রান্সফার|লেনদেন)"
    )

    private val approvalActions = setOf(
        "call", "make_call", "place_call",
        "sms", "send_sms", "send_message", "reply_sms",
        "power", "writesettings", "write_settings",
        "payment", "purchase", "transfer", "send_money", "bank_transfer",
        "delete", "delete_file", "post", "publish", "share"
    )

    fun isSensitiveTarget(value: String): Boolean =
        value.isNotBlank() && sensitiveText.containsMatchIn(value)

    fun requiresApproval(action: String, target: String = ""): Boolean {
        val normalized = action.trim().lowercase()
            .replace('-', '_')
            .replace(' ', '_')
        return when {
            normalized in approvalActions -> true
            normalized == "click_text" -> isSensitiveTarget(target)
            else -> false
        }
    }
}

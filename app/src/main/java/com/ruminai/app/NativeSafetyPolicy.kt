package com.ruminai.app

/**
 * Fail-closed policy for native actions that can create consequential side effects.
 * The OS confirmation dialog remains the final approval surface.
 */
internal object NativeSafetyPolicy {
    private val sensitiveText = Regex(
        "(?i)(send|পাঠান|সেন্ড|call|কল|ডায়াল|pay|payment|পেমেন্ট|purchase|buy|কিনুন|delete|মুছুন|ডিলিট|post|publish|শেয়ার|share|submit|confirm|approve|অনুমোদন|প্রকাশ)"
    )

    fun isSensitiveTarget(value: String): Boolean =
        value.isNotBlank() && sensitiveText.containsMatchIn(value)

    fun requiresApproval(action: String, target: String = ""): Boolean =
        when (action.trim().lowercase()) {
            "call", "sms", "power", "writesettings" -> true
            "click_text" -> isSensitiveTarget(target)
            else -> false
        }
}

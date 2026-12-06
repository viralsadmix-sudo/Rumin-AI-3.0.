package com.ruminai.app

/**
 * Fail-closed policy for native actions that can create consequential side effects.
 * The OS confirmation dialog remains the final approval surface.
 */
internal object NativeSafetyPolicy {
    private val sensitiveText = Regex(
        "(?i)(send(?:\\s+money|\\s+message)?|পাঠান|পাঠাও|সেন্ড|call|কল|ডায়াল|ডায়াল|pay|payment|পেমেন্ট|purchase|buy|কিনুন|কেনাকাটা|delete|মুছ|ডিলিট|remove|রিমুভ|post|পোস্ট|publish|পাবলিশ|শেয়ার|শেয়ার|share|submit|সাবমিট|confirm|নিশ্চিত|approve|অনুমোদন|প্রকাশ|transfer|ট্রান্সফার|লেনদেন|reply|comment|send|রিপ্লাই|প্রতিউত্তর|কমেন্ট|মন্তব্য|স্টোরি|বার্তা পাঠান|মন্তব্য করুন|কমেন্ট করুন)"
    )

    private val approvalActions = setOf(
        "call", "make_call", "place_call",
        "sms", "send_sms", "send_message", "reply_sms", "whatsapp_voice", "send_dm", "reply_comment", "post_comment", "publish_story", "social_post",
        "power", "writesettings", "write_settings",
        "payment", "purchase", "transfer", "send_money", "bank_transfer",
        "delete", "delete_file", "post", "publish", "share"
    )

    private val socialCommitText = Regex(
        "(?i)(^|\\b)(send|reply|comment|post|publish|share|submit)(\\b|$)|পাঠাও|পাঠান|রিপ্লাই|প্রতিউত্তর|কমেন্ট করুন|মন্তব্য করুন|পোস্ট করুন|প্রকাশ করুন|শেয়ার করুন|শেয়ার করুন|স্টোরি দিন|বার্তা পাঠান"
    )

    fun isSensitiveTarget(value: String): Boolean =
        value.isNotBlank() && sensitiveText.containsMatchIn(value)

    fun isSocialPublishingTarget(value: String): Boolean =
        value.isNotBlank() && socialCommitText.containsMatchIn(value)

    /** Extracts a JSON string field without relying on Android's mocked org.json in local unit tests. */
    private fun socialApprovalField(raw: String, name: String): String? {
        val pattern = Regex("\\\"\u0024{Regex.escape(name)}\\\"\\s*:\\s*\\\"((?:\\\\\\\\.|[^\\\"\\\\\\\\])*)\\\"")
        val encoded = pattern.find(raw)?.groupValues?.getOrNull(1) ?: return null
        return encoded.replace("\\\\n", "\n")
            .replace("\\\\r", "\r")
            .replace("\\\\t", "\t")
            .replace("\\\\\"", "\"")
            .replace("\\\\\\\\", "\\\\")
    }

    /** Requires a structured, inspectable account/target/content envelope for every social commit. */
    fun hasCompleteSocialApprovalDetails(raw: String): Boolean {
        val platform = socialApprovalField(raw, "platform")?.trim()?.lowercase().orEmpty()
        val account = socialApprovalField(raw, "account")?.trim().orEmpty()
        val target = socialApprovalField(raw, "target")?.trim().orEmpty()
        val content = socialApprovalField(raw, "content")?.trim().orEmpty()
        return platform in setOf("youtube", "facebook", "instagram", "whatsapp") &&
            account.isNotBlank() && target.isNotBlank() && content.isNotBlank()
    }

    fun socialApprovalSummary(raw: String): String? {
        if (!hasCompleteSocialApprovalDetails(raw)) return null
        val platform = socialApprovalField(raw, "platform") ?: return null
        val account = socialApprovalField(raw, "account") ?: return null
        val target = socialApprovalField(raw, "target") ?: return null
        val content = socialApprovalField(raw, "content") ?: return null
        return "প্ল্যাটফর্ম: $platform\nঅ্যাকাউন্ট: $account\nলক্ষ্য/প্রাপক: $target\nসম্পূর্ণ পাঠ্য:\n$content"
    }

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

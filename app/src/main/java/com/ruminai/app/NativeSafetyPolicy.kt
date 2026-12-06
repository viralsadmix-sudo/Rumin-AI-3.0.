package com.ruminai.app

import org.json.JSONObject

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

    /** Requires a structured, inspectable account/target/content envelope for every social commit. */
    fun hasCompleteSocialApprovalDetails(raw: String): Boolean = try {
        val details = JSONObject(raw)
        val platform = details.optString("platform").trim().lowercase()
        val account = details.optString("account").trim()
        val target = details.optString("target").trim()
        val content = details.optString("content").trim()
        platform in setOf("youtube", "facebook", "instagram", "whatsapp") &&
            account.isNotBlank() && target.isNotBlank() && content.isNotBlank()
    } catch (_: Exception) { false }

    fun socialApprovalSummary(raw: String): String? = try {
        val details = JSONObject(raw)
        if (!hasCompleteSocialApprovalDetails(raw)) null
        else "প্ল্যাটফর্ম: ${details.optString("platform")}\nঅ্যাকাউন্ট: ${details.optString("account")}\nলক্ষ্য/প্রাপক: ${details.optString("target")}\nসম্পূর্ণ পাঠ্য:\n${details.optString("content")}"
    } catch (_: Exception) { null }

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

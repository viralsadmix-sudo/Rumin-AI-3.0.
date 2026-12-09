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
        "sms", "send_sms", "send_message", "reply_sms", "whatsapp_text", "whatsapp_business_text", "whatsapp_voice", "whatsapp_business_voice", "send_dm", "reply_comment", "post_comment", "publish_story", "social_post", "send_email", "gmail_send",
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

    /** Reads one JSON string field, including escaped quotes and newlines, without Android org.json. */
    private fun socialApprovalField(raw: String, name: String): String? {
        val key = "\"$name\""
        var index = raw.indexOf(key)
        if (index < 0) return null
        index += key.length
        while (index < raw.length && raw[index].isWhitespace()) index++
        if (index >= raw.length || raw[index++] != ':') return null
        while (index < raw.length && raw[index].isWhitespace()) index++
        if (index >= raw.length || raw[index++] != '"') return null

        val value = StringBuilder()
        while (index < raw.length) {
            val char = raw[index++]
            when (char) {
                '"' -> return value.toString()
                '\\' -> {
                    if (index >= raw.length) return null
                    when (val escaped = raw[index++]) {
                        '"' -> value.append('"')
                        '\\' -> value.append('\\')
                        '/' -> value.append('/')
                        'b' -> value.append('\b')
                        'f' -> value.append('\u000C')
                        'n' -> value.append('\n')
                        'r' -> value.append('\r')
                        't' -> value.append('\t')
                        'u' -> {
                            if (index + 4 > raw.length) return null
                            val code = raw.substring(index, index + 4).toIntOrNull(16) ?: return null
                            value.append(code.toChar())
                            index += 4
                        }
                        else -> return null
                    }
                }
                else -> value.append(char)
            }
        }
        return null
    }

    /** Requires a structured, inspectable account/target/content envelope for every social commit. */
    fun hasCompleteSocialApprovalDetails(raw: String): Boolean {
        val platform = socialApprovalField(raw, "platform")?.trim()?.lowercase().orEmpty()
        val account = socialApprovalField(raw, "account")?.trim().orEmpty()
        val target = socialApprovalField(raw, "target")?.trim().orEmpty()
        val content = socialApprovalField(raw, "content")?.trim().orEmpty()
        return platform in setOf("youtube", "facebook", "instagram", "whatsapp", "messenger", "telegram", "imo", "sms", "gmail") &&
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

    /** Enforces the requested Rumin introduction exactly once for every WhatsApp audio message. */
    fun whatsappSpokenText(message: String): String {
        val intro = "আসসালামু আলাইকুম। আমি সাব্বির আহমেদ রুবেলের পক্ষ থেকে বলছি।"
        val body = message.trim()
        return when {
            body.isBlank() -> intro
            body.startsWith(intro) -> body
            else -> "$intro $body"
        }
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

package com.ruminai.app

/** Explicit package routing prevents a WhatsApp Business request from opening personal WhatsApp. */
internal object RuminWhatsAppRouting {
    const val PERSONAL_PACKAGE = "com.whatsapp"
    const val BUSINESS_PACKAGE = "com.whatsapp.w4b"

    fun targetPackage(preferBusiness: Boolean): String =
        if (preferBusiness) BUSINESS_PACKAGE else PERSONAL_PACKAGE
}

/** TTS voice names are provider metadata; only explicitly female-labelled Bengali voices qualify. */
internal object RuminVoicePolicy {
    fun isLikelyFemaleBengaliVoice(name: String): Boolean {
        val value = name.lowercase()
        return value.contains("female") ||
            value.contains("woman") ||
            Regex("(^|[-_])f(?:emale)?([-_]|$)").containsMatchIn(value) ||
            Regex("bn[-_][a-z]{2}[-_]x[-_][a-z]*f(?:[-_]|$)").containsMatchIn(value)
    }
}

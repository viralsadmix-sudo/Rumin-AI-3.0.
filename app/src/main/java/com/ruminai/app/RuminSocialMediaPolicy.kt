package com.ruminai.app

/** Whitelist for user-mediated media handoff into supported official social apps. */
internal object RuminSocialMediaPolicy {
    fun acceptedMimeTypes(platform: String, type: String): Array<String>? {
        val p = platform.trim().lowercase()
        val t = type.trim().lowercase()
        return when {
            p == "youtube" && (t == "video_upload" || t == "short_upload") -> arrayOf("video/*")
            p == "instagram" && (t == "media_post" || t == "story" || t == "reel") ->
                arrayOf("image/*", "video/*")
            p == "facebook" && (t == "post" || t == "story") ->
                arrayOf("image/*", "video/*")
            else -> null
        }
    }

    fun acceptsMime(platform: String, type: String, mime: String): Boolean {
        val normalized = mime.trim().lowercase()
        if (normalized.isBlank()) return false
        val accepted = acceptedMimeTypes(platform, type) ?: return false
        return accepted.any { pattern ->
            if (pattern.endsWith("/*")) {
                normalized.startsWith(pattern.removeSuffix("*"))
            } else {
                normalized == pattern
            }
        }
    }

    fun targetPackage(platform: String): String? = when (platform.trim().lowercase()) {
        "instagram" -> "com.instagram.android"
        "youtube" -> "com.google.android.youtube"
        "facebook" -> "com.facebook.katana"
        else -> null
    }
}

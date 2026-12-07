package com.ruminai.app

/** Whitelist for user-mediated media handoff into supported official social apps. */
internal object RuminSocialMediaPolicy {
    fun acceptedMimeTypes(platform: String, type: String): Array<String>? = when (platform.trim().lowercase() to type.trim().lowercase()) {
        "youtube" to "video_upload", "youtube" to "short_upload" -> arrayOf("video/*")
        "instagram" to "media_post", "instagram" to "story", "instagram" to "reel",
        "facebook" to "post", "facebook" to "story" -> arrayOf("image/*", "video/*")
        else -> null
    }

    fun acceptsMime(platform: String, type: String, mime: String): Boolean {
        val normalized = mime.trim().lowercase()
        if (normalized.isBlank()) return false
        val accepted = acceptedMimeTypes(platform, type) ?: return false
        return accepted.any { pattern ->
            pattern.endsWith("/*")
                ? normalized.startsWith(pattern.removeSuffix("*"))
                : normalized == pattern
        }
    }

    fun targetPackage(platform: String): String? = when (platform.trim().lowercase()) {
        "instagram" -> "com.instagram.android"
        "youtube" -> "com.google.android.youtube"
        "facebook" -> "com.facebook.katana"
        else -> null
    }
}

package com.ruminai.app

internal object GoogleAuthorizationDiagnostics {
    fun message(statusCode: Int, statusMessage: String?, resultCode: Int, installedSha1: String? = null): String {
        val detail = statusMessage.orEmpty()
        val unregistered = detail.contains("UNREGISTERED_ON_API_CONSOLE", ignoreCase = true)
        val reason = when {
            unregistered ->
                "Android OAuth Client Google API Console-এ নিবন্ধিত নেই বা package/SHA-1 মেলেনি। OAuth Client-এ package com.ruminai.app এবং ইনস্টল করা release APK-এর signing certificate SHA-1 যোগ/যাচাই করুন।"
            statusCode == 4 -> "Google Account-এ পুনরায় sign in করতে হতে পারে।"
            statusCode == 7 -> "নেটওয়ার্ক সংযোগ পরীক্ষা করে আবার চেষ্টা করুন।"
            statusCode == 8 -> "Google Play services authorization-এ সাময়িক সমস্যা হয়েছে। কিছুক্ষণ পর আবার চেষ্টা করুন; detail-এ OAuth registration error থাকলে Android OAuth Client পরীক্ষা করুন।"
            statusCode == 10 ->
                "OAuth app configuration পরীক্ষা করুন: package name com.ruminai.app এবং ইনস্টল করা APK-এর signing certificate SHA-1 মিলতে হবে।"
            statusCode == 16 -> "Google অনুমতির ধাপটি বাতিল বা বন্ধ হয়েছে।"
            statusCode == 17 -> "Google authorization service এখন সংযুক্ত নয়; কিছুক্ষণ পর আবার চেষ্টা করুন।"
            else -> "Google OAuth configuration, consent screen এবং প্রয়োজনীয় API/scopes পরীক্ষা করুন।"
        }
        val providerMessage = detail.takeIf { it.isNotBlank() }?.take(160)?.let { " Google detail: $it" }.orEmpty()
        val signerMessage = if ((unregistered || statusCode == 10) && !installedSha1.isNullOrBlank()) {
            " এই ডিভাইসে ইনস্টল করা APK-এর প্রকৃত SHA-1: $installedSha1"
        } else ""
        return "Google authorization ব্যর্থ (status=$statusCode, result=$resultCode): $reason$providerMessage$signerMessage"
    }
}

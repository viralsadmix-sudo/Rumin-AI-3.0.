package com.ruminai.app.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import java.util.Locale

/**
 * Executes obvious, reversible one-step commands locally.
 * App launches never require a cloud planner or API key.
 */
class FastIntentRouter(private val context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    sealed class RouteResult {
        data class ExecutedLocally(val message: String, val success: Boolean = true) : RouteResult()
        object ForwardToCloudAI : RouteResult()
    }

    private data class AppTarget(
        val aliases: List<String>,
        val packageName: String,
        val fallbackUrl: String
    )

    private val knownApps = listOf(
        AppTarget(listOf("youtube", "ইউটিউব", "ইউ টিউব"), "com.google.android.youtube", "https://www.youtube.com"),
        AppTarget(listOf("facebook", "ফেসবুক", "ফেইসবুক", "ফেইস বুক"), "com.facebook.katana", "https://www.facebook.com"),
        AppTarget(listOf("whatsapp", "হোয়াটসঅ্যাপ", "হোয়াটসঅ্যাপ", "হোয়াটস অ্যাপ"), "com.whatsapp", "https://www.whatsapp.com"),
        AppTarget(listOf("instagram", "ইনস্টাগ্রাম", "ইনস্টা"), "com.instagram.android", "https://www.instagram.com"),
        AppTarget(listOf("gmail", "জিমেইল", "জি মেইল"), "com.google.android.gm", "https://mail.google.com"),
        AppTarget(listOf("chrome", "ক্রোম", "গুগল ক্রোম"), "com.android.chrome", "https://www.google.com"),
        AppTarget(listOf("maps", "গুগল ম্যাপ", "ম্যাপস", "ম্যাপ"), "com.google.android.apps.maps", "https://maps.google.com"),
        AppTarget(listOf("play store", "playstore", "প্লে স্টোর"), "com.android.vending", "https://play.google.com/store"),
        AppTarget(listOf("chatgpt", "chat gpt", "চ্যাটজিপিটি", "চ্যাট জিপিটি"), "com.openai.chatgpt", "https://chatgpt.com"),
        AppTarget(listOf("telegram", "টেলিগ্রাম"), "org.telegram.messenger", "https://telegram.org"),
        AppTarget(listOf("tiktok", "টিকটক", "টিক টক"), "com.zhiliaoapp.musically", "https://www.tiktok.com")
    )

    fun evaluate(rawInput: String): RouteResult {
        val input = normalize(rawInput)
        if (input.isBlank()) return RouteResult.ForwardToCloudAI
        return try {
            when {
                isHomeRequest(input) -> {
                    val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(homeIntent)
                    RouteResult.ExecutedLocally("বস, হোম স্ক্রিনে ফিরে যাচ্ছি।")
                }
                containsAny(input, "volume up", "ভলিউম বাড়াও", "ভলিউম বাড়াও", "সাউন্ড বাড়াও", "সাউন্ড বাড়াও", "শব্দ বাড়াও", "শব্দ বাড়াও") -> {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    RouteResult.ExecutedLocally("ভলিউম বাড়ানো হয়েছে, বস।")
                }
                containsAny(input, "volume down", "ভলিউম কমাও", "সাউন্ড কমাও", "শব্দ কমাও") -> {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    RouteResult.ExecutedLocally("ভলিউম কমানো হয়েছে, বস।")
                }
                containsAny(input, "open camera", "ক্যামেরা খোলো", "ক্যামেরা খুলে দাও", "ক্যামেরা চালু করো", "ক্যামেরা ওপেন") -> {
                    context.startActivity(Intent("android.media.action.IMAGE_CAPTURE").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    RouteResult.ExecutedLocally("ক্যামেরা চালু করা হয়েছে।")
                }
                isAppLaunchRequest(input) -> launchRequestedApp(input)
                containsAny(input, "bluetooth settings", "ব্লুটুথ সেটিংস", "ব্লুটুথ চালু") -> {
                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    RouteResult.ExecutedLocally("ব্লুটুথ সেটিংস খোলা হয়েছে।")
                }
                containsAny(input, "wifi settings", "ওয়াইফাই সেটিংস", "ওয়াইফাই সেটিংস", "ওয়াই ফাই সেটিংস", "ওয়াইফাই খোলো", "ওয়াইফাই খোলো") -> {
                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    RouteResult.ExecutedLocally("ওয়াই-ফাই সেটিংস খোলা হয়েছে।")
                }
                else -> RouteResult.ForwardToCloudAI
            }
        } catch (error: Exception) {
            RouteResult.ExecutedLocally("বস, কাজটি ফোনে চালানো যায়নি: ${error.message ?: "Android অনুমতি বা অ্যাপের সমস্যা"}", false)
        }
    }

    private fun launchRequestedApp(input: String): RouteResult {
        val target = knownApps.firstOrNull { app -> app.aliases.any { alias -> containsPhrase(input, normalize(alias)) } }
            ?: findInstalledAppByLabel(input)
            ?: return RouteResult.ForwardToCloudAI

        val launchIntent = try { context.packageManager.getLaunchIntentForPackage(target.packageName) } catch (_: Exception) { null }
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            val name = target.aliases.firstOrNull() ?: "অ্যাপ"
            return RouteResult.ExecutedLocally("বস, ${displayName(name)} অ্যাপটি খুলেছি।")
        }

        if (target.fallbackUrl.isNotBlank()) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.fallbackUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return RouteResult.ExecutedLocally("বস, অ্যাপটি ইনস্টল করা নেই বা খোলা যায়নি। তাই ওয়েব সংস্করণ খুলেছি।")
        }
        return RouteResult.ExecutedLocally("বস, এই অ্যাপটি ইনস্টল করা নেই: ${target.packageName}", false)
    }

    private fun findInstalledAppByLabel(input: String): AppTarget? {
        val commandSubject = input
            .replace(Regex("^(আমার|আমাকে|একটু|দয়া করে|দয়া করে|প্লিজ|রুমিন|রুমিন তুমি|please|can you|could you)\\s+"), "")
            .replace(Regex("(খোলো|খুলে দাও|খুলুন|খুলে|ওপেন করো|ওপেন|চালু করো|চালু|চালাও|ঢোকো|ঢুকে পড়ো|ঢুকে পড়ো|প্রবেশ করো|open|launch|start|open karo|khol do|kholo|dhuko|enter|go to)$"), "")
            .replace(Regex("(^|\\s)(এ|তে|অ্যাপে|app e|app এ)(\\s|$)"), " ")
            .trim()
        if (commandSubject.isBlank()) return null
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = try { context.packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL) } catch (_: Exception) { emptyList() }
        val match = candidates.firstOrNull { info ->
            val label = normalize(info.loadLabel(context.packageManager).toString())
            label.isNotBlank() && (containsPhrase(commandSubject, label) || containsPhrase(label, commandSubject))
        } ?: return null
        val packageName = match.activityInfo?.packageName ?: return null
        val label = match.loadLabel(context.packageManager).toString()
        return AppTarget(listOf(label), packageName, "")
    }

    private fun isAppLaunchRequest(input: String): Boolean {
        return containsAny(input, "খোলো", "খুলে দাও", "খুলুন", "খুলে", "ওপেন", "চালু করো", "চালু", "চালাও", "ঢোকো", "ঢুকে পড়ো", "ঢুকে পড়ো", "প্রবেশ করো", "open", "launch", "start", "open karo", "khol do", "kholo", "dhuko", "enter", "go to")
    }

    private fun isHomeRequest(input: String): Boolean {
        val normalized = input.replace("য়", "য়").replace(Regex("\\s+"), " ").trim()
        val phrases = listOf(
            "হোম স্ক্রিনে যাও", "হোম স্ক্রিনে নিয়ে যাও", "হোম স্ক্রিনে নিয়ে যাও",
            "হোম স্ক্রিনে চলো", "হোমে যাও", "হোমে নিয়ে যাও", "হোমে নিয়ে যাও",
            "হোমে চলো", "মূল স্ক্রিনে যাও", "প্রথম স্ক্রিনে যাও",
            "home screen", "go home", "go to home", "go to home screen", "take me home",
            "home screen e jao", "home screen e niye jao", "home e jao"
        )
        return phrases.any { phrase -> normalized == phrase || normalized.startsWith("$phrase ") || normalized.endsWith(" $phrase") }
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace('য়', 'য়')
        .replace(Regex("[।,.!?;:]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun containsAny(input: String, vararg values: String): Boolean =
        values.any { containsPhrase(input, normalize(it)) }

    private fun containsPhrase(input: String, phrase: String): Boolean {
        if (phrase.isBlank()) return false
        return input == phrase || input.contains(" $phrase ") || input.startsWith("$phrase ") || input.endsWith(" $phrase")
    }

    private fun displayName(alias: String): String = when (alias.lowercase(Locale.ROOT)) {
        "youtube" -> "YouTube"
        "facebook" -> "Facebook"
        "whatsapp" -> "WhatsApp"
        "instagram" -> "Instagram"
        "gmail" -> "Gmail"
        "chrome" -> "Chrome"
        "maps" -> "Google Maps"
        "play store" -> "Play Store"
        "chatgpt" -> "ChatGPT"
        "telegram" -> "Telegram"
        "tiktok" -> "TikTok"
        else -> alias
    }
}

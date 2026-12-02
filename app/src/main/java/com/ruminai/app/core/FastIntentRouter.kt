package com.ruminai.app.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings
import java.util.Locale

/**
 * Executes safe, reversible, one-step Android commands locally.
 * This path intentionally does not call Gemini or any remote AI provider.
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
                isHomeRequest(input) -> openHomeScreen()
                isWifiStatusRequest(input) -> wifiStatus()
                containsAny(input, "volume up", "ভলিউম বাড়াও", "ভলিউম বাড়াও", "সাউন্ড বাড়াও", "সাউন্ড বাড়াও", "শব্দ বাড়াও", "শব্দ বাড়াও") -> {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    RouteResult.ExecutedLocally("ভলিউম বাড়ানো হয়েছে, বস।")
                }
                containsAny(input, "volume down", "ভলিউম কমাও", "সাউন্ড কমাও", "শব্দ কমাও") -> {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    RouteResult.ExecutedLocally("ভলিউম কমানো হয়েছে, বস।")
                }
                containsAny(input, "open camera", "ক্যামেরা খোলো", "ক্যামেরা খুলে দাও", "ক্যামেরা চালু করো", "ক্যামেরা ওপেন") -> {
                    launchIntent(Intent("android.media.action.IMAGE_CAPTURE"), "ক্যামেরা চালু করেছি।")
                }
                isMusicRequest(input) -> openMusicApp()
                containsAny(input, "bluetooth settings", "ব্লুটুথ সেটিংস", "ব্লুটুথ চালু") -> {
                    launchIntent(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "ব্লুটুথ সেটিংস খুলেছি।")
                }
                containsAny(input, "wifi settings", "ওয়াইফাই সেটিংস", "ওয়াইফাই সেটিংস", "ওয়াই ফাই সেটিংস", "ওয়াইফাই খোলো", "ওয়াইফাই খোলো") -> {
                    launchIntent(Intent(Settings.ACTION_WIFI_SETTINGS), "ওয়াই-ফাই সেটিংস খুলেছি।")
                }
                isAppLaunchRequest(input) -> launchRequestedApp(input)
                else -> RouteResult.ForwardToCloudAI
            }
        } catch (error: Exception) {
            RouteResult.ExecutedLocally("বস, ফোনে কাজটি চালানো যায়নি: ${error.message ?: "Android অ্যাপ বা অনুমতির সমস্যা"}", false)
        }
    }

    private fun wifiStatus(): RouteResult {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork
        val capabilities = network?.let { manager.getNetworkCapabilities(it) }
        val wifiConnected = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        if (!wifiConnected) {
            val mobileConnected = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            return RouteResult.ExecutedLocally(
                if (mobileConnected) "বস, Wi-Fi-তে কানেক্টেড নয়। বর্তমানে মোবাইল ডেটা নেটওয়ার্ক সক্রিয় আছে।"
                else "বস, বর্তমানে কোনো সক্রিয় Wi-Fi সংযোগ পাওয়া যায়নি।",
                true
            )
        }
        val hasInternet = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val detail = when {
            validated -> "ইন্টারনেট সংযোগও যাচাই করা হয়েছে।"
            hasInternet -> "Wi-Fi সংযুক্ত, তবে ইন্টারনেট অ্যাক্সেস এখনো যাচাই হয়নি।"
            else -> "Wi-Fi সংযুক্ত, তবে নেটওয়ার্কে ইন্টারনেট সুবিধা শনাক্ত হয়নি।"
        }
        return RouteResult.ExecutedLocally("বস, Wi-Fi কানেক্টেড। $detail")
    }

    private fun isWifiStatusRequest(input: String): Boolean {
        val asksStatus = containsAny(
            input, "চেক", "পরীক্ষা", "স্ট্যাটাস", "অবস্থা", "কানেক্ট", "connected",
            "connection", "check", "status", "আছে কিনা", "আছে কি না", "চালু আছে"
        )
        val mentionsWifi = containsAny(input, "ওয়াইফাই", "ওয়াইফাই", "ওয়াই ফাই", "ওয়াই ফাই", "wifi", "wi fi")
        return mentionsWifi && asksStatus
    }

    private fun openHomeScreen(): RouteResult {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(intent)
        return RouteResult.ExecutedLocally("বস, হোম স্ক্রিনে ফিরে গেছি।")
    }

    private fun openMusicApp(): RouteResult {
        // Resolve the music category first; do not blindly launch an unresolved selector Intent.
        val musicIntent = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val musicActivities = try {
            context.packageManager.queryIntentActivities(musicIntent, PackageManager.MATCH_ALL)
        } catch (_: Exception) {
            emptyList()
        }
        val categoryTarget = musicActivities.firstOrNull()?.activityInfo?.packageName
        val likelyMusicPackages = listOf(
            categoryTarget,
            "com.google.android.apps.youtube.music",
            "com.spotify.music",
            "com.miui.player",
            "com.android.music",
            "org.videolan.vlc"
        ).filterNotNull().distinct()

        for (packageName in likelyMusicPackages) {
            val launch = try { context.packageManager.getLaunchIntentForPackage(packageName) } catch (_: Exception) { null }
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                return RouteResult.ExecutedLocally("বস, মিউজিক অ্যাপ খুলেছি।")
            }
        }

        val labelMatch = findInstalledAppByKeywords(listOf("music", "মিউজিক", "গান", "player", "প্লেয়ার", "প্লেয়ার", "vlc", "spotify"))
        if (labelMatch != null) {
            val launch = context.packageManager.getLaunchIntentForPackage(labelMatch.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(launch)
                return RouteResult.ExecutedLocally("বস, ${labelMatch.aliases.first()} অ্যাপ খুলেছি।")
            }
        }
        return RouteResult.ExecutedLocally("বস, ফোনে কোনো Music Player অ্যাপ খুঁজে পাইনি।", false)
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
            return try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target.fallbackUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                RouteResult.ExecutedLocally("বস, অ্যাপটি ইনস্টল করা নেই; ওয়েব সংস্করণ খুলেছি।")
            } catch (_: Exception) {
                RouteResult.ExecutedLocally("বস, অ্যাপটি ইনস্টল করা নেই এবং ওয়েব সংস্করণও খোলা যায়নি।", false)
            }
        }
        return RouteResult.ExecutedLocally("বস, এই অ্যাপটি ইনস্টল করা নেই: ${target.packageName}", false)
    }

    private fun launchIntent(intent: Intent, successMessage: String): RouteResult {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return RouteResult.ExecutedLocally(successMessage)
    }

    private fun findInstalledAppByLabel(input: String): AppTarget? {
        val commandSubject = stripCommandWords(input)
        if (commandSubject.isBlank()) return null
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = try {
            context.packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        } catch (_: Exception) {
            emptyList()
        }
        val match = candidates.firstOrNull { info ->
            val label = normalize(info.loadLabel(context.packageManager).toString())
            label.isNotBlank() && (containsPhrase(commandSubject, label) || containsPhrase(label, commandSubject))
        } ?: return null
        val packageName = match.activityInfo?.packageName ?: return null
        val label = match.loadLabel(context.packageManager).toString()
        return AppTarget(listOf(label), packageName, "")
    }

    private fun findInstalledAppByKeywords(keywords: List<String>): AppTarget? {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = try {
            context.packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        } catch (_: Exception) {
            emptyList()
        }
        val match = candidates.firstOrNull { info ->
            val label = normalize(info.loadLabel(context.packageManager).toString())
            keywords.any { containsPhrase(label, normalize(it)) || label.contains(normalize(it)) }
        } ?: return null
        val packageName = match.activityInfo?.packageName ?: return null
        return AppTarget(listOf(match.loadLabel(context.packageManager).toString()), packageName, "")
    }

    private fun stripCommandWords(input: String): String {
        return input
            .replace(Regex("^(আচ্ছা|আচ্ছা তাহলে|ঠিক আছে|এইবার|এবার|আমাকে|আমার|একটু|দয়া করে|দয়া করে|প্লিজ|রুমিন তুমি|রুমিন|please|can you|could you)\\s+"), "")
            .replace(Regex("(খুলে দিয়ে দাও|খুলে দাও|খোলো|খুলুন|খুলে|ওপেন করো|ওপেন|চালু করে দাও|চালু করো|চালু|চালাও|ঢোকো|ঢুকে পড়ো|ঢুকে পড়ো|প্রবেশ করো|open|launch|start|open karo|khol do|kholo|dhuko|enter|go to)$"), "")
            .replace(Regex("(^|\\s)(এ|তে|অ্যাপে|app e|app এ)(\\s|$)"), " ")
            .trim()
    }

    private fun isAppLaunchRequest(input: String): Boolean {
        return containsAny(
            input,
            "খোলো", "খুলে দাও", "খুলুন", "খুলে", "ওপেন", "ওপেন করো",
            "চালু করো", "চালু করে দাও", "চালাও", "ঢোকো", "ঢুকে পড়ো", "ঢুকে পড়ো",
            "প্রবেশ করো", "open", "launch", "start", "open karo", "khol do", "kholo", "dhuko", "enter", "go to"
        )
    }

    private fun isMusicRequest(input: String): Boolean {
        val hasMusic = containsAny(input, "music", "মিউজিক", "গান", "মিউজিক অ্যাপ", "গান চালানোর অ্যাপ")
        val hasOpenVerb = isAppLaunchRequest(input) || containsAny(input, "গান চালাও", "মিউজিক চালাও")
        return hasMusic && hasOpenVerb
    }

    private fun isHomeRequest(input: String): Boolean {
        val normalized = normalize(input)
            .replace(Regex("^(আচ্ছা|ঠিক আছে|এইবার|এবার|রুমিন|please)\\s+"), "")
            .replace(Regex("^(আমার|আমাকে)\\s+"), "")
        val hasHome = containsAny(normalized, "হোম", "home", "মূল স্ক্রিন", "প্রথম স্ক্রিন")
        val hasScreen = containsAny(normalized, "স্ক্রিন", "screen", "হোমে", "home")
        val hasGoVerb = containsAny(normalized, "যাও", "যেতে চাই", "নিয়ে যাও", "নিয়ে যাও", "চলো", "ফিরে যাও", "ফিরিয়ে দাও", "ফিরিয়ে দাও", "go", "take me", "return")
        val phrases = listOf(
            "হোম স্ক্রিনে যাও", "হোম স্ক্রিনে নিয়ে যাও", "হোম স্ক্রিনে নিয়ে যাও",
            "হোম স্ক্রিনে চলো", "হোমে যাও", "হোমে নিয়ে যাও", "হোমে নিয়ে যাও",
            "হোমে চলো", "হোম পেজে যাও", "হোম পেইজে যাও", "হোমপেজে যাও",
            "হোম পেজে নিয়ে যাও", "হোম পেজে নিয়ে যাও", "হোম পেইজে নিয়ে যাও",
            "মূল স্ক্রিনে যাও", "প্রথম স্ক্রিনে যাও",
            "home screen", "homepage", "home page", "go home", "go to home",
            "go to home screen", "go to homepage", "go to home page", "take me home",
            "return to home page", "home screen e jao", "home screen e niye jao",
            "home page e jao", "homepage e jao", "home e jao"
        )
        return phrases.any { phrase -> normalized == phrase || normalized.contains(phrase) } ||
            (hasHome && (hasScreen || containsAny(normalized, "পেজ", "পেইজ", "page")) && hasGoVerb)
    }

    private fun normalize(value: String): String = value
        .lowercase(Locale.ROOT)
        .replace("য়", "য়")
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

package com.ruminai.app.core

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import java.util.Locale

/**
 * Executes only obvious, reversible one-step commands locally.
 * Ambiguous and multi-step requests are deliberately sent to the Agent planner.
 */
class FastIntentRouter(private val context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    sealed class RouteResult {
        data class ExecutedLocally(val message: String) : RouteResult()
        object ForwardToCloudAI : RouteResult()
    }

    fun evaluate(rawInput: String): RouteResult {
        val input = rawInput.trim().lowercase(Locale.ROOT)
        return try {
            when {
                // Android HOME is a system navigation action. Keep it entirely local:
                // it must never depend on Gemini/Groq availability or an Agent plan.
                isHomeRequest(input) -> {
                    val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    start(homeIntent)
                    RouteResult.ExecutedLocally("বস, হোম স্ক্রিনে ফিরে যাচ্ছি।")
                }
                input.contains("volume up") || input.contains("ভলিউম বাড়াও") ||
                    input.contains("ভলিউম বাড়াও") || input.contains("সাউন্ড বাড়াও") ||
                    input.contains("সাউন্ড বাড়াও") -> {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                    RouteResult.ExecutedLocally("ভলিউম বাড়ানো হয়েছে, বস।")
                }
                input.contains("volume down") || input.contains("ভলিউম কমাও") ||
                    input.contains("সাউন্ড কমাও") -> {
                    audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                    RouteResult.ExecutedLocally("ভলিউম কমানো হয়েছে, বস।")
                }
                input.contains("open youtube") || input.contains("ইউটিউব খোলো") ||
                    input.contains("ইউটিউব খুলে দাও") -> {
                    launchApp("com.google.android.youtube", "https://www.youtube.com")
                    RouteResult.ExecutedLocally("ইউটিউব ওপেন করছি, বস।")
                }
                input.contains("open camera") || input.contains("ক্যামেরা খোলো") ||
                    input.contains("ক্যামেরা চালু করো") -> {
                    start(Intent("android.media.action.IMAGE_CAPTURE"))
                    RouteResult.ExecutedLocally("ক্যামেরা চালু করা হয়েছে।")
                }
                input.contains("bluetooth settings") || input.contains("ব্লুটুথ সেটিংস") ||
                    input.contains("ব্লুটুথ চালু") -> {
                    start(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    RouteResult.ExecutedLocally("ব্লুটুথ সেটিংস খোলা হয়েছে।")
                }
                input.contains("wifi settings") || input.contains("ওয়াইফাই সেটিংস") ||
                    input.contains("ওয়াইফাই সেটিংস") || input.contains("ওয়াই ফাই সেটিংস") ||
                    input.contains("ওয়াইফাই খোলো") || input.contains("ওয়াইফাই খোলো") -> {
                    start(Intent(Settings.ACTION_WIFI_SETTINGS))
                    RouteResult.ExecutedLocally("ওয়াই-ফাই সেটিংস খোলা হয়েছে।")
                }
                else -> RouteResult.ForwardToCloudAI
            }
        } catch (_: Exception) {
            RouteResult.ForwardToCloudAI
        }
    }

    private fun isHomeRequest(input: String): Boolean {
        val normalized = input
            .replace("য়", "য়")
            .replace(Regex("[\\s]+"), " ")
            .trim()
            // Ignore common conversational lead-ins so natural requests stay local.
            .replace(
                Regex("^(আমার|আমাকে|একটু|দয়া করে|দয়া করে|প্লিজ|রুমিন|রুমিন তুমি|please|can you|could you)\\s+"),
                ""
            )
            .trim()
        val phrases = listOf(
            "হোম স্ক্রিনে যাও",
            "হোম স্ক্রিনে নিয়ে যাও",
            "হোম স্ক্রিনে নিয়ে যাও",
            "হোম স্ক্রিনে চলো",
            "হোমে যাও",
            "হোমে নিয়ে যাও",
            "হোমে নিয়ে যাও",
            "হোমে চলো",
            "মূল স্ক্রিনে যাও",
            "প্রথম স্ক্রিনে যাও",
            "home screen",
            "go home",
            "go to home",
            "go to home screen",
            "take me home",
            "home screen e jao",
            "home screen e niye jao",
            "home screen e niye cholo",
            "home e jao",
            "home e niye jao"
        )
        return phrases.any { phrase ->
            normalized == phrase ||
                normalized.startsWith("$phrase ") ||
                normalized.endsWith(" $phrase")
        }
    }

    private fun start(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun launchApp(packageName: String, fallbackUrl: String) {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
        } else {
            start(Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)))
        }
    }
}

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

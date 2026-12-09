package com.ruminai.app.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.Locale

/**
 * Routes only an obvious, reversible, one-step app launch to Android locally.
 * Multi-step requests are deliberately returned to the full Agent planner.
 */
internal object FastIntentCommandParser {
    private val launchVerbs = setOf(
        "খোলো", "খুলে", "খুলুন", "ওপেন", "করো", "করুন", "চালু", "চালাও",
        "ঢোকো", "ঢুকো", "ঢুকে", "প্রবেশ", "open", "launch", "start", "khol", "kholo", "khule", "khol", "do", "kore", "dao",
        "karo", "dhuko", "enter", "go", "to"
    )
    private val filler = setOf(
        "আমার", "আমাকে", "একটু", "রুমিন", "তুমি", "দয়া", "দয়া", "করে", "প্লিজ",
        "এ", "তে", "অ্যাপ", "অ্যাপটা", "অ্যাপে", "ফোনে", "মোবাইলে",
        "please", "plz", "my", "the", "app", "apps", "open", "launch", "start",
        "খোলো", "খুলে", "খুলুন", "দাও", "ওপেন", "করো", "করুন", "চালু", "চালাও",
        "ঢোকো", "ঢুকো", "ঢুকে", "প্রবেশ", "করে", "পড়ো", "পড়ো", "khol", "kholo", "khule", "do", "kore", "dao", "karo", "dhuko", "enter", "go", "to"
    )
    private val multiStepMarkers = setOf(
        "এবং", "তারপর", "সার্চ", "খুঁজে", "দেখাও", "দেখে", "পোস্ট", "পাবলিশ",
        "শেয়ার", "শেয়ার", "লিখে", "পাঠাও", "সেন্ড", "ডিলিট", "মুছ",
        "and", "then", "search", "find", "show", "post", "publish", "share",
        "send", "delete", "remove", "upload"
    )
    private val aliases = mapOf(
        "ইউটিউব" to "youtube", "ইউ টিউব" to "youtube", "ইউটিউবটা" to "youtube",
        "ফেসবুক" to "facebook", "ফেসবুকটা" to "facebook", "ফেইসবুক" to "facebook", "ফেইস বুক" to "facebook",
        "হোয়াটসঅ্যাপ" to "whatsapp", "হোয়াটসঅ্যাপ" to "whatsapp",
        "ইনস্টাগ্রাম" to "instagram", "ইনস্টা" to "instagram",
        "জিমেইল" to "gmail", "জি মেইল" to "gmail",
        "ক্রোম" to "chrome", "গুগল ক্রোম" to "chrome",
        "প্লে স্টোর" to "play store", "প্লেস্টোর" to "play store",
        "টেলিগ্রাম" to "telegram", "টিকটক" to "tiktok", "টিক টক" to "tiktok",
        "গুগল ম্যাপ" to "maps", "ম্যাপস" to "maps"
    )

    fun normalize(value: String): String = value.lowercase(Locale.ROOT)
        .replace("য়", "য়")
        .replace(Regex("[।,.!?;:]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    fun parseTarget(raw: String): String? {
        val normalized = normalize(raw)
        if (normalized.isBlank()) return null
        val tokens = normalized.split(' ').filter { it.isNotBlank() }
        if (tokens.none { it in launchVerbs }) return null
        if (tokens.any { it in multiStepMarkers }) return null
        val target = tokens.filterNot { it in filler }.joinToString(" ").trim()
        if (target.isBlank() || target.length > 80) return null
        if (target.split(' ').size > 4) return null
        return aliases[target] ?: target
    }
}

/** Executes a single exact installed-app launch without contacting an AI provider. */
class FastIntentRouter(private val context: Context) {
    sealed class RouteResult {
        data class ExecutedLocally(val message: String, val success: Boolean = true) : RouteResult()
        object ForwardToCloudAI : RouteResult()
    }

    fun evaluate(rawInput: String): RouteResult {
        val target = FastIntentCommandParser.parseTarget(rawInput) ?: return RouteResult.ForwardToCloudAI
        return try {
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val candidates = context.packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            val exactMatches = candidates.filter { info ->
                val activity = info.activityInfo ?: return@filter false
                activity.packageName != context.packageName &&
                    FastIntentCommandParser.normalize(info.loadLabel(context.packageManager).toString()) == target
            }
            val packages = exactMatches.distinctBy { it.activityInfo?.packageName }
            if (packages.size != 1) return RouteResult.ForwardToCloudAI

            val activity = packages.first().activityInfo ?: return RouteResult.ForwardToCloudAI
            val appPackage = activity.packageName
            val launch = context.packageManager.getLaunchIntentForPackage(appPackage)
                ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClassName(appPackage, activity.name)
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            val label = packages.first().loadLabel(context.packageManager).toString()
            RouteResult.ExecutedLocally("বস, $label অ্যাপটি খুলেছি।")
        } catch (error: Exception) {
            RouteResult.ExecutedLocally(
                "বস, অ্যাপটি স্থানীয়ভাবে খোলা যায়নি: ${error.message ?: "Android-এর অ্যাপ/অনুমতি সমস্যা"}",
                false
            )
        }
    }
}

package com.ruminai.app

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Stores a short, bounded queue so events received while the WebView is closed are not lost. */
internal object RuminPhoneEventStore {
    private const val PREFS = "rumin_phone_awareness"
    private const val EVENTS = "pending_events"

    fun autoRead(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("auto_read", false)

    fun setAutoRead(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("auto_read", enabled).apply()
    }

    fun isAccessEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
    }

    fun enqueue(context: Context, event: JSONObject) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = try { JSONArray(prefs.getString(EVENTS, "[]").orEmpty()) } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        for (i in maxOf(0, old.length() - 19) until old.length()) next.put(old.get(i))
        next.put(event)
        prefs.edit().putString(EVENTS, next.toString()).apply()
    }

    fun drain(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(EVENTS, "[]").orEmpty()
        prefs.edit().remove(EVENTS).apply()
        return raw
    }
}

/**
 * Receives only SMS/messaging and phone-call notifications after the user enables
 * Notification Access. It does not read the SMS database or send messages.
 */
class RuminNotificationListenerService : NotificationListenerService() {
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) tts?.setLanguage(Locale("bn", "BD"))
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        try {
            val n = sbn.notification ?: return
            if (sbn.isOngoing && n.category != Notification.CATEGORY_CALL) return
            val pkg = sbn.packageName.lowercase(Locale.ROOT)
            val category = n.category.orEmpty()
            val isPhone = pkg.contains("phone") || pkg.contains("dialer") || pkg.contains("incall") ||
                category == Notification.CATEGORY_CALL || category == Notification.CATEGORY_MISSED_CALL
            val isMessagingApp = pkg.contains("messag") || pkg.contains("sms") || pkg.contains("mms")
            val isSms = isMessagingApp || (category == Notification.CATEGORY_MESSAGE && isMessagingApp)
            if (!isPhone && !isSms) return

            val extras = n.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
            val body = sequenceOf(
                extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ).filterNotNull().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
            if (title.isBlank() && body.isBlank()) return

            // Do not read likely one-time passcodes aloud automatically.
            val combined = listOf(title, body).filter { it.isNotBlank() }.joinToString(". ")
            val looksLikeOtp = Regex("(?i)(otp|one.?time|verification code|verify code|যাচাইকরণ কোড|ওটিপি)").containsMatchIn(combined)
            val kind = when {
                category == Notification.CATEGORY_MISSED_CALL -> "missed_call"
                isPhone -> "call"
                else -> "sms"
            }
            val event = JSONObject()
                .put("id", "${sbn.key}:${sbn.postTime}")
                .put("type", kind)
                .put("title", title)
                .put("body", body)
                .put("package", pkg)
                .put("time", sbn.postTime)
                .put("sensitive", looksLikeOtp)

            val web = AgentWebViewRuntime.webView
            val spoken = when (kind) {
                "missed_call" -> "বস, আপনার একটি মিসড কল এসেছে। ${combined}"
                "call" -> "বস, আপনার ফোনে কলের নোটিফিকেশন এসেছে। ${combined}"
                else -> "বস, আপনার নতুন এসএমএস এসেছে। ${combined}"
            }
            fun queueAndSpeak() {
                RuminPhoneEventStore.enqueue(this@RuminNotificationListenerService, event)
                if (RuminPhoneEventStore.autoRead(this@RuminNotificationListenerService) && !looksLikeOtp && ttsReady) {
                    tts?.speak(spoken, TextToSpeech.QUEUE_ADD, null, "rumin_phone_${sbn.postTime}")
                }
            }
            if (web != null && AgentWebViewRuntime.pageReady) {
                web.post {
                    try {
                        web.evaluateJavascript(
                            "(function(){if(typeof window.onRuminPhoneEvent !== 'function') return false; window.onRuminPhoneEvent(${JSONObject.quote(event.toString())}); return true;})()"
                        ) { result ->
                            // A WebView can exist before its JS handler is ready. Preserve the event
                            // unless the page confirms that it received the notification.
                            if (result != "true") queueAndSpeak()
                        }
                    } catch (e: Exception) {
                        queueAndSpeak()
                        Log.w("RuminPhone", "Unable to deliver notification to WebView", e)
                    }
                }
            } else {
                queueAndSpeak()
            }
        } catch (e: Exception) {
            Log.w("RuminPhone", "Notification parsing failed", e)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}

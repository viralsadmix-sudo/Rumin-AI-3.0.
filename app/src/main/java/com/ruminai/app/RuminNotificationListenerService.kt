package com.ruminai.app

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Build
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
    private const val LATEST_CALL = "latest_call_event"
    private const val ALL_NOTIFICATIONS = "all_notifications"

    fun recordNotification(context: Context, event: JSONObject) {
        val old = try { JSONArray(SecureApiKeyStore.get(context, ALL_NOTIFICATIONS).ifBlank { "[]" }) } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        val id = event.optString("id")
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("id") != id) next.put(item)
        }
        next.put(event)
        val bounded = JSONArray()
        for (i in maxOf(0, next.length() - 40) until next.length()) bounded.put(next.get(i))
        SecureApiKeyStore.put(context, ALL_NOTIFICATIONS, bounded.toString())
    }

    fun removeNotification(context: Context, id: String) {
        val old = try { JSONArray(SecureApiKeyStore.get(context, ALL_NOTIFICATIONS).ifBlank { "[]" }) } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("id") != id) next.put(item)
        }
        SecureApiKeyStore.put(context, ALL_NOTIFICATIONS, next.toString())
    }

    fun notificationSnapshot(context: Context): String =
        SecureApiKeyStore.get(context, ALL_NOTIFICATIONS).ifBlank { "[]" }

    fun autoRead(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("auto_read", false)

    fun setAutoRead(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("auto_read", enabled).apply()
    }

    fun isAccessEnabled(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
        return flat.split(':').any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }
    }

    fun recordLatestCall(context: Context, event: JSONObject) {
        if (event.optString("type") == "call" || event.optString("type") == "missed_call") {
            SecureApiKeyStore.put(context, LATEST_CALL, event.toString())
        }
    }

    fun latestCall(context: Context): String = SecureApiKeyStore.get(context, LATEST_CALL)

    fun enqueue(context: Context, event: JSONObject) {
        recordLatestCall(context, event)
        val old = try { JSONArray(SecureApiKeyStore.get(context, EVENTS).ifBlank { "[]" }) } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        for (i in maxOf(0, old.length() - 19) until old.length()) next.put(old.get(i))
        next.put(event)
        SecureApiKeyStore.put(context, EVENTS, next.toString())
    }

    fun drain(context: Context): String {
        val raw = SecureApiKeyStore.get(context, EVENTS).ifBlank { "[]" }
        SecureApiKeyStore.put(context, EVENTS, "")
        return raw
    }
}

/** Holds only inline-reply actions exposed by the notification itself. */
internal object RuminQuickReplyStore {
    private data class Target(
        val pendingIntent: PendingIntent,
        val inputs: Array<RemoteInput>,
        val sender: String,
        val message: String
    )
    private val targets = java.util.concurrent.ConcurrentHashMap<String, Target>()
    @Volatile private var latestEventId: String = ""

    fun put(eventId: String, pendingIntent: PendingIntent, inputs: Array<RemoteInput>, sender: String, message: String) {
        val allowed = inputs.filter { it.allowFreeFormInput }.toTypedArray()
        if (eventId.isBlank() || allowed.isEmpty()) return
        targets[eventId] = Target(pendingIntent, allowed, sender, message)
        latestEventId = eventId
        while (targets.size > 20) targets.keys.firstOrNull()?.let { targets.remove(it) } ?: break
    }

    fun reset() { targets.clear(); latestEventId = "" }
    fun markLatestUnavailable() { latestEventId = "" }
    fun has(eventId: String): Boolean = targets.containsKey(eventId)
    fun hasLatest(): Boolean = has(latestEventId)
    fun latestEventId(): String = latestEventId
    fun latestSender(): String = targets[latestEventId]?.sender?.ifBlank { "অজানা প্রাপক" } ?: "অজানা প্রাপক"
    fun latestContext(): String = targets[latestEventId]?.let { target ->
        JSONObject().put("id", latestEventId).put("title", target.sender)
            .put("text", target.message).put("canReply", true).toString()
    }.orEmpty()
    fun sender(eventId: String): String = targets[eventId]?.sender?.ifBlank { "অজানা প্রাপক" } ?: "অজানা প্রাপক"

    fun sendLatest(context: Context, message: String): Boolean =
        latestEventId.takeIf { it.isNotBlank() }?.let { send(context, it, message) } ?: false

    fun send(context: Context, eventId: String, message: String): Boolean {
        if (message.isBlank()) return false
        val target = targets.remove(eventId) ?: return false
        if (latestEventId == eventId) latestEventId = ""
        return try {
            val fillIn = Intent()
            val results = Bundle().apply { target.inputs.forEach { putCharSequence(it.resultKey, message) } }
            RemoteInput.addResultsToIntent(target.inputs, fillIn, results)
            target.pendingIntent.send(context, 0, fillIn)
            true
        } catch (e: PendingIntent.CanceledException) {
            Log.w("RuminPhone", "Notification reply action expired", e)
            false
        } catch (e: Exception) {
            Log.w("RuminPhone", "Notification quick reply failed", e)
            false
        }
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

    override fun onListenerConnected() {
        super.onListenerConnected()
        // Rebuild in-memory quick-reply handles for active message notifications after process recreation.
        try {
            RuminQuickReplyStore.reset()
            activeNotifications.orEmpty().sortedBy { it.postTime }.forEach { sbn ->
                val activeNotification = sbn.notification
                if (activeNotification != null) {
                    val extras = activeNotification.extras
                    val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
                    val body = sequenceOf(
                        extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                        extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                    ).filterNotNull().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
                    val sensitive = Regex("(?i)(otp|one.?time|verification code|verify code|যাচাইকরণ কোড|ওটিপি)").containsMatchIn(title + " " + body)
                    val appLabel = try {
                        packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
                    } catch (_: Exception) { sbn.packageName }
                    RuminPhoneEventStore.recordNotification(this@RuminNotificationListenerService, JSONObject()
                        .put("id", sbn.key).put("app", appLabel).put("package", sbn.packageName)
                        .put("title", title).put("body", if (sensitive) "[নিরাপত্তার কারণে গোপন কোড লুকানো]" else body)
                        .put("time", sbn.postTime))
                }
                val pkg = sbn.packageName.lowercase(Locale.ROOT)
                if (!(pkg.contains("messag") || pkg.contains("sms") || pkg.contains("mms"))) return@forEach
                val notification = sbn.notification ?: return@forEach
                val action = notification.actions?.firstOrNull { candidate ->
                    val inputs = candidate.remoteInputs
                    candidate.actionIntent != null && inputs != null && inputs.any { it.allowFreeFormInput }
                }
                val pendingIntent = action?.actionIntent
                val inputs = action?.remoteInputs
                val extras = notification.extras
                val notificationSender = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
                val messageArray = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    extras?.getParcelableArray(Notification.EXTRA_MESSAGES)
                } else null
                val parsedMessages = if (messageArray != null) {
                    Notification.MessagingStyle.Message.getMessagesFromBundleArray(messageArray)
                } else emptyList()
                val latestMessage = parsedMessages.lastOrNull()
                val styledSender = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    latestMessage?.senderPerson?.name?.toString()
                } else latestMessage?.sender?.toString()
                val sender = styledSender?.takeIf { it.isNotBlank() } ?: notificationSender
                val message = parsedMessages.takeLast(3)
                    .mapNotNull { it.text?.toString()?.trim()?.takeIf { text -> text.isNotBlank() } }
                    .joinToString(". ").ifBlank {
                    sequenceOf(
                        extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                        extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                    ).filterNotNull().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
                }
                val sensitive = Regex("(?i)(otp|one.?time|verification code|verify code|যাচাইকরণ কোড|ওটিপি)").containsMatchIn(message)
                if (sensitive || pendingIntent == null || inputs == null) {
                    RuminQuickReplyStore.markLatestUnavailable()
                } else {
                    RuminQuickReplyStore.put("${sbn.key}:${sbn.postTime}", pendingIntent, inputs, sender, message)
                }
            }
        } catch (e: Exception) {
            Log.w("RuminPhone", "Unable to restore active notification reply actions", e)
        }
        val latest = RuminQuickReplyStore.latestContext().ifBlank { "null" }
        val web = AgentWebViewRuntime.webView
        if (web != null && AgentWebViewRuntime.pageReady) {
            web.post {
                try {
                    web.evaluateJavascript(
                        "window.onRuminLatestPhoneEventContext && window.onRuminLatestPhoneEventContext(${JSONObject.quote(latest)})",
                        null
                    )
                } catch (e: Exception) {
                    Log.w("RuminPhone", "Unable to refresh latest SMS reply context", e)
                }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        try {
            val n = sbn.notification ?: return
            val rawTitle = n.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
            val rawBody = sequenceOf(
                n.extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                n.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ).filterNotNull().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
            val sensitive = Regex("(?i)(otp|one.?time|verification code|verify code|যাচাইকরণ কোড|ওটিপি)").containsMatchIn(rawTitle + " " + rawBody)
            val appLabel = try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
            } catch (_: Exception) { sbn.packageName }
            RuminPhoneEventStore.recordNotification(this, JSONObject()
                .put("id", sbn.key)
                .put("app", appLabel)
                .put("package", sbn.packageName)
                .put("title", rawTitle)
                .put("body", if (sensitive) "[নিরাপত্তার কারণে গোপন কোড লুকানো]" else rawBody)
                .put("time", sbn.postTime))
            if (sbn.isOngoing && n.category != Notification.CATEGORY_CALL) return
            val pkg = sbn.packageName.lowercase(Locale.ROOT)
            val category = n.category.orEmpty()
            val isPhone = pkg.contains("phone") || pkg.contains("dialer") || pkg.contains("incall") ||
                category == Notification.CATEGORY_CALL || category == Notification.CATEGORY_MISSED_CALL
            val isMessagingApp = pkg.contains("messag") || pkg.contains("sms") || pkg.contains("mms")
            val isSms = isMessagingApp || (category == Notification.CATEGORY_MESSAGE && isMessagingApp)
            if (!isPhone && !isSms) return

            val extras = n.extras
            val notificationTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
            val messageArray = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                extras?.getParcelableArray(Notification.EXTRA_MESSAGES)
            } else null
            val parsedMessages = if (messageArray != null) {
                Notification.MessagingStyle.Message.getMessagesFromBundleArray(messageArray)
            } else emptyList()
            val latestMessage = parsedMessages.lastOrNull()
            val styledSender = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                latestMessage?.senderPerson?.name?.toString()
            } else latestMessage?.sender?.toString()
            val title = styledSender?.takeIf { it.isNotBlank() } ?: notificationTitle
            val styledMessages = parsedMessages.takeLast(3)
                .mapNotNull { it.text?.toString()?.trim()?.takeIf { text -> text.isNotBlank() } }
                .joinToString(". ")
            val body = styledMessages.ifBlank {
                sequenceOf(
                    extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
                    extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                ).filterNotNull().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
            }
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
            RuminPhoneEventStore.recordLatestCall(this@RuminNotificationListenerService, event)

            val replyAction = n.actions?.firstOrNull { action ->
                val inputs = action.remoteInputs
                action.actionIntent != null && inputs != null && inputs.any { it.allowFreeFormInput }
            }
            val replyIntent = replyAction?.actionIntent
            val replyInputs = replyAction?.remoteInputs
            val canReply = !looksLikeOtp && replyIntent != null && replyInputs != null && replyInputs.any { it.allowFreeFormInput }
            if (canReply) {
                RuminQuickReplyStore.put(event.optString("id"), replyIntent!!, replyInputs!!, title, body)
            } else if (kind == "sms") {
                RuminQuickReplyStore.markLatestUnavailable()
            }
            event.put("canReply", canReply)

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

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null) RuminPhoneEventStore.removeNotification(this, sbn.key)
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }
}

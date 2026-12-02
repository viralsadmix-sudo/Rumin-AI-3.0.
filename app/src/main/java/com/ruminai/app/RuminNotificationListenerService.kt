package com.ruminai.app

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.util.ArrayDeque

/**
 * Keeps a small, volatile notification buffer for user-requested briefings.
 * No notification content is written to disk or uploaded automatically.
 */
class RuminNotificationListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        activeNotifications?.forEach { onNotificationPosted(it) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        if (item.packageName == packageName) return
        val extras = item.notification?.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString()?.trim().orEmpty()
        val text = buildString {
            val big = extras.getCharSequence("android.bigText")?.toString()?.trim().orEmpty()
            val normal = extras.getCharSequence("android.text")?.toString()?.trim().orEmpty()
            val lines = extras.getCharSequenceArray("android.textLines")
                ?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
                .orEmpty()
            append(if (big.isNotBlank()) big else normal)
            if (isBlank() && lines.isNotEmpty()) append(lines.joinToString(" · "))
        }.take(700)
        if (title.isBlank() && text.isBlank()) return
        val sensitiveNotice = Regex(
            "(?i)\\b(otp|one[- ]time|verification code|passcode|password|pin code|security code)\\b|ওটিপি|যাচাইকরণ কোড|পাসওয়ার্ড|পিন কোড"
        ).containsMatchIn("$title $text")
        if (sensitiveNotice) return
        synchronized(recent) {
            recent.addLast(NotificationItem(item.packageName, title.take(160), text, item.postTime))
            while (recent.size > MAX_ITEMS) recent.removeFirst()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit

    data class NotificationItem(val packageName: String, val title: String, val text: String, val postedAt: Long)

    companion object {
        private const val MAX_ITEMS = 30
        private val recent = ArrayDeque<NotificationItem>()

        fun hasAccess(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
            val expected = ComponentName(context, RuminNotificationListenerService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
        }

        fun snapshot(limit: Int = 12): JSONArray {
            val copy = synchronized(recent) { recent.toList().takeLast(limit.coerceIn(1, MAX_ITEMS)) }
            return JSONArray().apply {
                copy.forEach { item ->
                    put(JSONObject().put("app", item.packageName).put("title", item.title)
                        .put("text", item.text).put("postedAt", item.postedAt))
                }
            }
        }

        fun clearVolatileSnapshot() {
            synchronized(recent) { recent.clear() }
        }
    }
}

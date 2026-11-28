package com.ruminai.app

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stores a short, local-only notification history after the user explicitly
 * enables Android Notification Access. OTP/security-code notifications are skipped.
 */
class RuminNotificationListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val item = sbn ?: return
        if (item.packageName == packageName || item.isOngoing) return
        val extras = item.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.trim().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val combined = "$title $text"
        if (OTP_PATTERN.containsMatchIn(combined)) return

        synchronized(LOCK) {
            val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
            val current = try { JSONArray(prefs.getString(KEY_ITEMS, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
            val next = JSONArray()
            // Keep the newest 49 before appending the current notification.
            for (i in maxOf(0, current.length() - 49) until current.length()) {
                current.optJSONObject(i)?.let { next.put(it) }
            }
            next.put(JSONObject()
                .put("package", item.packageName.take(120))
                .put("title", title.take(240))
                .put("text", text.take(1000))
                .put("time", item.postTime))
            prefs.edit().putString(KEY_ITEMS, next.toString()).apply()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit

    companion object {
        private const val PREFS = "rumin_notification_history"
        private const val KEY_ITEMS = "items"
        private val LOCK = Any()
        private val OTP_PATTERN = Regex("(?i)(\\\botp\\b|verification code|one[- ]time password|যাচাইকরণ কোড|ভেরিফিকেশন কোড)")

        fun recentJson(context: android.content.Context): String = synchronized(LOCK) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, MODE_PRIVATE)
            try { JSONArray(prefs.getString(KEY_ITEMS, "[]") ?: "[]").toString() } catch (_: Exception) { "[]" }
        }

        fun clearHistory(context: android.content.Context) = synchronized(LOCK) {
            context.applicationContext.getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_ITEMS).apply()
        }
    }
}

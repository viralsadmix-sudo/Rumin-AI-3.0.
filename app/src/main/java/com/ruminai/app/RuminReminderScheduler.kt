package com.ruminai.app

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import org.json.JSONObject

/** User-visible local reminders. Uses inexact idle-safe alarms; never claims exact timing. */
internal object RuminReminderPolicy {
    const val MAX_FUTURE_MS = 366L * 24 * 60 * 60 * 1000
    fun isValid(id: String, title: String, atMillis: Long, now: Long): Boolean =
        id.isNotBlank() && id.length <= 120 &&
            title.isNotBlank() && title.length <= 120 &&
            atMillis >= now + 1_000 && atMillis <= now + MAX_FUTURE_MS
}

internal object RuminReminderScheduler {
    private const val PREFS = "rumin_local_reminders_v1"
    private const val KEY = "items"
    private const val CHANNEL = "rumin_reminders"
    private const val ACTION_SHOW = "com.ruminai.app.action.SHOW_REMINDER"
    private val lock = Any()

    fun schedule(context: Context, id: String, title: String, message: String, atMillis: Long): Boolean = synchronized(lock) {
        val cleanTitle = title.trim()
        val cleanMessage = message.trim().take(1000)
        if (!RuminReminderPolicy.isValid(id, cleanTitle, atMillis, System.currentTimeMillis())) return@synchronized false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return@synchronized false
        val item = JSONObject().put("id", id).put("title", cleanTitle)
            .put("message", cleanMessage).put("atMillis", atMillis)
        val all = read(context)
        for (i in 0 until all.length()) if (all.optJSONObject(i)?.optString("id") == id) all.remove(i)
        all.put(item)
        if (!write(context, all)) return@synchronized false
        scheduleAlarm(context, item)
        true
    }

    fun cancel(context: Context, id: String): Boolean = synchronized(lock) {
        if (id.isBlank()) return@synchronized false
        val all = read(context)
        var found = false
        val next = JSONArray()
        for (i in 0 until all.length()) {
            val item = all.optJSONObject(i) ?: continue
            if (item.optString("id") == id) found = true else next.put(item)
        }
        cancelAlarm(context, id)
        if (!found) return@synchronized false
        write(context, next)
    }

    fun list(context: Context): String = synchronized(lock) { read(context).toString() }

    fun rescheduleAll(context: Context) = synchronized(lock) {
        val all = read(context)
        val next = JSONArray()
        val now = System.currentTimeMillis()
        for (i in 0 until all.length()) {
            val item = all.optJSONObject(i) ?: continue
            if (item.optLong("atMillis") > now) {
                next.put(item)
                scheduleAlarm(context, item)
            }
        }
        write(context, next)
    }

    internal fun fire(context: Context, id: String) = synchronized(lock) {
        val all = read(context)
        var reminder: JSONObject? = null
        val next = JSONArray()
        for (i in 0 until all.length()) {
            val item = all.optJSONObject(i) ?: continue
            if (item.optString("id") == id) reminder = item else next.put(item)
        }
        if (reminder == null) return@synchronized
        write(context, next)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return@synchronized
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, id.hashCode(), Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val item = reminder!!
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(context.applicationInfo.icon)
            .setContentTitle(item.optString("title"))
            .setContentText(item.optString("message"))
            .setStyle(NotificationCompat.BigTextStyle().bigText(item.optString("message")))
            .setContentIntent(open).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH).build()
        NotificationManagerCompat.from(context).notify(id.hashCode(), notification)
    }

    private fun scheduleAlarm(context: Context, item: JSONObject) {
        val id = item.optString("id")
        val intent = Intent(context, RuminReminderReceiver::class.java)
            .setAction(ACTION_SHOW).putExtra("reminder_id", id)
        val pending = PendingIntent.getBroadcast(
            context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.optLong("atMillis"), pending)
    }

    private fun cancelAlarm(context: Context, id: String) {
        val intent = Intent(context, RuminReminderReceiver::class.java)
            .setAction(ACTION_SHOW).putExtra("reminder_id", id)
        val pending = PendingIntent.getBroadcast(
            context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending)
        pending.cancel()
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, "Rumin Reminders", NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "আপনার নির্ধারিত ব্যক্তিগত স্মরণবার্তা" })
        }
    }

    private fun read(context: Context): JSONArray = try {
        JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]"))
    } catch (_: Exception) { JSONArray() }

    private fun write(context: Context, items: JSONArray): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, items.toString()).commit()
}

class RuminReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED -> RuminReminderScheduler.rescheduleAll(context)
            "com.ruminai.app.action.SHOW_REMINDER" ->
                RuminReminderScheduler.fire(context, intent.getStringExtra("reminder_id").orEmpty())
        }
    }
}

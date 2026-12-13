package com.ruminai.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * User-requested one-shot reminders. Uses inexact alarms deliberately: no exact-alarm
 * special access is requested. Android may defer delivery during Doze/battery restrictions.
 */
internal object ImprovementReminderScheduler {
    private const val PREFS = "rumin_improvement_reminders"
    private const val KEY_ITEMS = "items"
    private const val CHANNEL_ID = "rumin_task_reminders"

    fun schedule(context: Context, id: String, title: String, body: String, atMillis: Long): String {
        if (id.isBlank() || title.isBlank() || atMillis <= System.currentTimeMillis()) return "invalid_reminder"
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return "notification_permission_missing"
        val item = JSONObject()
            .put("id", id.take(120))
            .put("title", title.trim().take(120))
            .put("body", body.trim().take(500))
            .put("at", atMillis)
        val previous = read(context)
        val all = previous.filterNot { it.optString("id") == id } + item
        if (!write(context, all)) return "storage_error"
        return try {
            scheduleAlarm(context, item)
            "scheduled_inexact"
        } catch (_: SecurityException) {
            write(context, previous)
            "alarm_permission_denied"
        } catch (_: Exception) {
            write(context, previous)
            "schedule_failed"
        }
    }

    fun cancel(context: Context, id: String): Boolean {
        val all = read(context)
        val item = all.firstOrNull { it.optString("id") == id } ?: return false
        // Commit removal first. If storage fails, keep the alarm active rather than
        // leaving a persisted reminder with no alarm after a partial cancellation.
        if (!write(context, all.filterNot { it.optString("id") == id })) return false
        val intent = reminderIntent(context, id)
        context.getSystemService(AlarmManager::class.java)?.cancel(intent)
        return true
    }

    fun restore(context: Context, notificationPermissionOverride: Boolean? = null) {
        val now = System.currentTimeMillis()
        val items = read(context)
        // Keep overdue reminders in durable storage. If notification permission was
        // revoked when an alarm fired, the item must remain deliverable after permission
        // is granted again; dropping past-due entries here would lose the reminder.
        items.filter { it.optLong("at") > now }.forEach {
            try { scheduleAlarm(context, it) } catch (_: Exception) { }
        }
        write(context, items)
        deliverPending(context, notificationPermissionOverride)
    }

    /** Retries due reminders when the app resumes or the device finishes booting. */
    fun deliverPending(context: Context, notificationPermissionOverride: Boolean? = null): Int {
        val now = System.currentTimeMillis()
        val dueIds = read(context).filter { it.optLong("at") <= now }.map { it.optString("id") }
        return dueIds.count { id -> deliver(context, id, notificationPermissionOverride) }
    }

    /** Returns true only after notification dispatch and durable removal both succeed. */
    fun deliver(context: Context, id: String, notificationPermissionOverride: Boolean? = null): Boolean {
        val all = read(context)
        val item = all.firstOrNull { it.optString("id") == id } ?: return false
        val canPostNotifications = notificationPermissionOverride ?: (
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
        if (!canPostNotifications) return false
        return try {
            createChannel(context)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(item.optString("title", "Rumin AI Reminder"))
                .setContentText(item.optString("body"))
                .setStyle(NotificationCompat.BigTextStyle().bigText(item.optString("body")))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build()
            NotificationManagerCompat.from(context).notify(id.hashCode(), notification)
            write(context, all.filterNot { it.optString("id") == id })
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun scheduleAlarm(context: Context, item: JSONObject) {
        val id = item.optString("id")
        val alarmManager = context.getSystemService(AlarmManager::class.java)
            ?: throw IllegalStateException("AlarmManager unavailable")
        alarmManager.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            item.optLong("at"),
            reminderIntent(context, id)
        )
    }

    private fun reminderIntent(context: Context, id: String): PendingIntent {
        val intent = Intent(context, ImprovementReminderReceiver::class.java)
            .setAction("com.ruminai.app.IMPROVEMENT_REMINDER")
            .setData(Uri.parse("rumin://improvement-reminder/" + Uri.encode(id)))
            .putExtra("reminder_id", id)
        return PendingIntent.getBroadcast(
            context, id.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Rumin task reminders", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    private fun read(context: Context): List<JSONObject> = try {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ITEMS, "[]") ?: "[]"
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    } catch (_: Exception) { emptyList() }

    private fun write(context: Context, items: List<JSONObject>): Boolean = try {
        val array = JSONArray()
        items.takeLast(100).forEach { array.put(it) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ITEMS, array.toString()).commit()
    } catch (_: Exception) { false }
}

class ImprovementReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("reminder_id") ?: return
        ImprovementReminderScheduler.deliver(context, id)
    }
}

class ImprovementReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            // restore() also retries due reminders after rebuilding future alarms.
            ImprovementReminderScheduler.restore(context)
        }
    }
}

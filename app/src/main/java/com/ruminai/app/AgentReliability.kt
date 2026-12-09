package com.ruminai.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.webkit.WebView
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import org.json.JSONArray

/** Retains the active WebView while the foreground agent service is running. */
internal object AgentWebViewRuntime {
    @Volatile var webView: WebView? = null
    @Volatile var pageReady: Boolean = false
}

/** Durable checkpoint shared by the WebView agent and the native recovery layer. */
internal object AgentTaskCancellation {
    private val active = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val cancelled = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun register(taskId: String) {
        if (taskId.isBlank()) return
        // Approval callbacks re-enter executeAgentTool with the same ID. Never
        // clear a cancellation token for a task that is already active.
        if (active.add(taskId)) cancelled.remove(taskId)
    }

    fun cancel(taskId: String = "") {
        if (taskId.isBlank()) cancelled.addAll(active) else cancelled.add(taskId)
    }

    fun isCancelled(taskId: String): Boolean = taskId.isNotBlank() && cancelled.contains(taskId)

    fun finish(taskId: String) {
        if (taskId.isBlank()) return
        active.remove(taskId)
        cancelled.remove(taskId)
    }

    fun activeCount(): Int = active.size
}

internal object AgentTaskStore {
    private const val PREFS = "rumin_agent_reliability"
    private const val CHECKPOINT = "checkpoint"

    fun save(context: Context, raw: String): Boolean {
        return try {
            val json = JSONObject(raw)
            if (json.optString("goal").isBlank()) false
            else context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(CHECKPOINT, json.put("savedAt", System.currentTimeMillis()).toString()).commit()
        } catch (_: Exception) { false }
    }

    fun load(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CHECKPOINT, "").orEmpty()

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(CHECKPOINT).commit()
    }

    fun hasPending(context: Context): Boolean = try {
        val raw = load(context)
        raw.isNotBlank() && JSONObject(raw).optString("status") != "completed"
    } catch (_: Exception) { false }

    fun appendAudit(context: Context, raw: String): Boolean = try {
        val event = JSONObject(raw).put("recordedAt", System.currentTimeMillis())
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = try { JSONArray(prefs.getString("audit_log", "[]").orEmpty()) } catch (_: Exception) { JSONArray() }
        val next = JSONArray()
        val start = maxOf(0, old.length() - 99)
        for (i in start until old.length()) next.put(old.get(i))
        next.put(event)
        prefs.edit().putString("audit_log", next.toString()).commit()
    } catch (_: Exception) { false }

    fun auditLog(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("audit_log", "[]").orEmpty()

    /** Restore only missing native state; never overwrite a checkpoint already on this device. */
    fun restoreIfEmpty(context: Context, checkpointRaw: String, auditRaw: String): Boolean = try {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val edit = prefs.edit()
        var changed = false
        if (prefs.getString(CHECKPOINT, "").isNullOrBlank() && checkpointRaw.isNotBlank()) {
            val checkpoint = JSONObject(checkpointRaw)
            if (checkpoint.optString("goal").isNotBlank()) {
                edit.putString(CHECKPOINT, checkpoint.toString())
                changed = true
            }
        }
        if (auditRaw.isNotBlank()) {
            val incoming = JSONArray(auditRaw)
            val current = try { JSONArray(prefs.getString("audit_log", "[]").orEmpty()) } catch (_: Exception) { JSONArray() }
            val merged = LinkedHashMap<String, JSONObject>()
            for (i in 0 until incoming.length()) {
                val item = incoming.optJSONObject(i) ?: continue
                merged[item.toString()] = item
            }
            for (i in 0 until current.length()) {
                val item = current.optJSONObject(i) ?: continue
                merged[item.toString()] = item
            }
            val values = merged.values.toList().takeLast(100)
            val next = JSONArray()
            values.forEach { next.put(it) }
            if (next.toString() != current.toString()) {
                edit.putString("audit_log", next.toString())
                changed = true
            }
        }
        !changed || edit.commit()
    } catch (_: Exception) { false }
}

/**
 * Keeps a user-started agent session visible and raises process importance while the UI is backgrounded.
 * The WebView continues the live plan while this process survives; after process death the
 * durable checkpoint is offered to the user for safe, screen-verified resume on next launch.
 * Android Force Stop is an explicit user stop and cannot be bypassed by this service.
 */
class AgentExecutionService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    companion object {
        @Volatile var isRunning: Boolean = false
            private set
        const val ACTION_START = "com.ruminai.app.action.START_AGENT"
        const val ACTION_STOP = "com.ruminai.app.action.STOP_AGENT"
        const val EXTRA_GOAL = "agent_goal"
        private const val CHANNEL = "rumin_agent_execution"
        private const val NOTIFICATION_ID = 7302

        fun start(context: Context, goal: String) {
            val intent = Intent(context, AgentExecutionService::class.java)
                .setAction(ACTION_START).putExtra(EXTRA_GOAL, goal)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AgentExecutionService::class.java))
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL, "Rumin Agent Execution", NotificationManager.IMPORTANCE_LOW
            ).apply { description = "চলমান Rumin AI কাজের অবস্থা" })
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A sticky restart would create a foreground notification without restoring the
        // WebView planner. Keep the checkpoint for explicit, screen-verified resume instead.
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent.action == ACTION_STOP) {
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }
        val goal = intent?.getStringExtra(EXTRA_GOAL).orEmpty()
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("Rumin AI — কাজ চলছে")
            .setContentText(goal.take(120).ifBlank { "আগের কাজ পুনরুদ্ধারের জন্য সংরক্ষিত আছে" })
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)
        if (wakeLock?.isHeld != true) {
            val manager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RuminAI:AgentExecution").apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Exception) {}
        wakeLock = null
        isRunning = false
        AgentWebViewRuntime.webView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
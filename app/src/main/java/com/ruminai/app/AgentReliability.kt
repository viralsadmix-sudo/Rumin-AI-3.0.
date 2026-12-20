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

    @Synchronized fun register(taskId: String) {
        if (taskId.isBlank()) return
        // Do not clear a cancellation token here. cancelAgentTask() can arrive
        // from JavaScript before this queued bridge call reaches the UI thread.
        // Task IDs are unique per dispatch; finish() removes their token.
        // Approval callbacks may re-enter with the same ID and must preserve cancel.
        active.add(taskId)
    }

    @Synchronized fun cancel(taskId: String = "") {
        if (taskId.isBlank()) cancelled.addAll(active) else cancelled.add(taskId)
    }

    @Synchronized fun isCancelled(taskId: String): Boolean =
        taskId.isNotBlank() && cancelled.contains(taskId)

    @Synchronized fun finish(taskId: String) {
        if (taskId.isBlank()) return
        active.remove(taskId)
        cancelled.remove(taskId)
    }

    @Synchronized fun activeCount(): Int = active.size
}

/** Stable one-way fingerprint; raw recipient/message text is never written to the ledger. */
internal object AgentActionFingerprint {
    fun create(taskId: String, action: String, first: String, second: String): String {
        val canonical = listOf(taskId, action, first, second).joinToString("\u0000")
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }
}

internal object AgentSideEffectLedger {
    /** Returns the bounded updated ledger, or null when the fingerprint was already claimed. */
    fun claim(existing: List<String>, fingerprint: String, capacity: Int = 200): List<String>? {
        if (fingerprint.isBlank() || capacity < 1 || existing.contains(fingerprint)) return null
        return (existing + fingerprint).takeLast(capacity)
    }
}

internal object AgentUserTaskPolicy {
    /** A task may be marked completed only when concrete verification evidence exists. */
    fun canApplyStatus(status: String, evidence: String): Boolean =
        status != "completed" || evidence.isNotBlank()
}

internal object AgentTaskStore {
    private const val PREFS = "rumin_agent_reliability"
    private const val CHECKPOINT = "checkpoint"
    private const val SIDE_EFFECT_LEDGER = "side_effect_ledger"

    /**
     * Atomically claims a non-repeatable side effect before dispatch. A duplicate
     * task/action tuple is rejected even if the WebView retries after a late callback.
     * Only a SHA-256 fingerprint is stored, never message or contact text.
     */
    @Synchronized fun claimSideEffect(
        context: Context,
        taskId: String,
        action: String,
        first: String,
        second: String
    ): Boolean {
        if (taskId.isBlank() || action.isBlank()) return false
        return try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val old = try { JSONArray(prefs.getString(SIDE_EFFECT_LEDGER, "[]").orEmpty()) }
                catch (_: Exception) { JSONArray() }
            val existing = mutableListOf<String>()
            for (i in 0 until old.length()) existing.add(old.optString(i))
            val fingerprint = AgentActionFingerprint.create(taskId, action, first, second)
            val claimed = AgentSideEffectLedger.claim(existing, fingerprint) ?: return false
            val next = JSONArray()
            claimed.forEach { next.put(it) }
            prefs.edit().putString(SIDE_EFFECT_LEDGER, next.toString()).commit()
        } catch (_: Exception) { false }
    }

    private const val TASKS = "persistent_user_tasks"

    /** Persist a user-assigned task independently of the transient WebView checkpoint. */
    @Synchronized fun upsertUserTask(
        context: Context,
        taskId: String,
        goal: String,
        status: String,
        detail: String = "",
        evidence: String = ""
    ): Boolean {
        if (taskId.isBlank() || goal.isBlank()) return false
        val allowed = setOf("not_started", "in_progress", "completed", "blocked")
        if (status !in allowed || !AgentUserTaskPolicy.canApplyStatus(status, evidence)) return false
        return try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val old = try { JSONArray(prefs.getString(TASKS, "[]").orEmpty()) } catch (_: Exception) { JSONArray() }
            val next = JSONArray()
            val now = System.currentTimeMillis()
            var found = false
            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                if (item.optString("taskId") == taskId) {
                    item.put("goal", goal.take(4000))
                        .put("status", status)
                        .put("detail", detail.take(2000))
                        .put("updatedAt", now)
                    if (evidence.isNotBlank()) item.put("evidence", evidence.take(2000))
                    next.put(item)
                    found = true
                } else next.put(item)
            }
            if (!found) {
                next.put(JSONObject()
                    .put("taskId", taskId)
                    .put("goal", goal.take(4000))
                    .put("status", status)
                    .put("detail", detail.take(2000))
                    .put("evidence", evidence.take(2000))
                    .put("createdAt", now)
                    .put("updatedAt", now))
            }
            val bounded = JSONArray()
            val start = maxOf(0, next.length() - 300)
            for (i in start until next.length()) bounded.put(next.get(i))
            prefs.edit().putString(TASKS, bounded.toString()).commit()
        } catch (_: Exception) { false }
    }

    fun listUserTasks(context: Context, includeCompleted: Boolean = false): String = try {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TASKS, "[]").orEmpty()
        val source = JSONArray(raw)
        val result = JSONArray()
        for (i in 0 until source.length()) {
            val item = source.optJSONObject(i) ?: continue
            if (includeCompleted || item.optString("status") != "completed") result.put(item)
        }
        result.toString()
    } catch (_: Exception) { "[]" }

    fun updateUserTaskStatus(
        context: Context,
        taskId: String,
        status: String,
        detail: String = "",
        evidence: String = ""
    ): Boolean {
        if (taskId.isBlank() || status !in setOf("not_started", "in_progress", "completed", "blocked") ||
            !AgentUserTaskPolicy.canApplyStatus(status, evidence)) return false
        return try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val old = JSONArray(prefs.getString(TASKS, "[]").orEmpty())
            val next = JSONArray()
            var found = false
            for (i in 0 until old.length()) {
                val item = old.optJSONObject(i) ?: continue
                if (item.optString("taskId") == taskId) {
                    item.put("status", status).put("detail", detail.take(2000)).put("updatedAt", System.currentTimeMillis())
                    if (evidence.isNotBlank()) item.put("evidence", evidence.take(2000))
                    next.put(item)
                    found = true
                } else next.put(item)
            }
            found && prefs.edit().putString(TASKS, next.toString()).commit()
        } catch (_: Exception) { false }
    }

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
        if (raw.isBlank()) false
        else {
            val status = JSONObject(raw).optString("status")
            status != "completed" && status != "cancelled"
        }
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

    /** Restore a checkpoint only on a fresh device and merge bounded audit events. */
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
            val next = JSONArray()
            merged.values.toList().takeLast(100).forEach { next.put(it) }
            if (next.toString() != current.toString()) {
                edit.putString("audit_log", next.toString())
                changed = true
            }
        }
        !changed || edit.commit()
    } catch (_: Exception) { false }

    fun auditLog(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("audit_log", "[]").orEmpty()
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
        // The Activity owns the WebView while its page is alive. Do not clear the
        // shared bridge when an agent task finishes in the foreground; that would
        // silently disconnect notification updates and other service callbacks.
        // If the Activity was already destroyed, pageReady is false and the retained
        // WebView can now be released safely.
        if (!AgentWebViewRuntime.pageReady) AgentWebViewRuntime.webView = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
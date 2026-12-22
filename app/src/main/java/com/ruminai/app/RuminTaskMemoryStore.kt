package com.ruminai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Durable task memory, separate from the short-lived execution checkpoint and audit trail.
 * A task is never marked completed without explicit verification evidence.
 */
internal object RuminTaskMemoryStore {
    private const val PREFS = "rumin_persistent_task_memory_v1"
    private const val KEY_TASKS = "tasks"
    private const val MAX_TASKS = 300
    private val lock = Any()

    fun create(
        context: Context,
        description: String,
        origin: String = "assistant",
        taskId: String = UUID.randomUUID().toString()
    ): JSONObject? = synchronized(lock) {
        val cleanDescription = description.trim().take(4000)
        if (cleanDescription.isBlank() || taskId.isBlank()) return@synchronized null
        val tasks = read(context)
        for (i in 0 until tasks.length()) {
            val existing = tasks.optJSONObject(i) ?: continue
            if (existing.optString("id") == taskId) return@synchronized JSONObject(existing.toString())
        }
        val now = System.currentTimeMillis()
        val item = JSONObject()
            .put("id", taskId)
            .put("description", cleanDescription)
            .put("origin", origin.trim().take(80).ifBlank { "assistant" })
            .put("status", STATUS_IN_PROGRESS)
            .put("createdAt", now)
            .put("updatedAt", now)
            .put("progress", "")
            .put("evidence", "")
        tasks.put(item)
        trimOldCompleted(tasks)
        if (!persist(context, tasks)) return@synchronized null
        JSONObject(item.toString())
    }

    fun update(
        context: Context,
        taskId: String,
        status: String,
        progress: String = "",
        evidence: String = ""
    ): Boolean = synchronized(lock) {
        val normalizedStatus = status.trim().lowercase()
        if (taskId.isBlank() || normalizedStatus !in ALL_STATUSES) return@synchronized false
        if (!RuminTaskMemoryPolicy.canApplyStatus(normalizedStatus, evidence)) return@synchronized false
        val tasks = read(context)
        for (i in 0 until tasks.length()) {
            val item = tasks.optJSONObject(i) ?: continue
            if (item.optString("id") != taskId) continue
            item.put("status", normalizedStatus)
                .put("updatedAt", System.currentTimeMillis())
                .put("progress", progress.trim().take(2000))
            if (evidence.isNotBlank()) item.put("evidence", evidence.trim().take(4000))
            tasks.put(i, item)
            return@synchronized persist(context, tasks)
        }
        false
    }

    fun list(context: Context, unfinishedOnly: Boolean = false): JSONArray = synchronized(lock) {
        val source = read(context)
        val result = JSONArray()
        for (i in 0 until source.length()) {
            val item = source.optJSONObject(i) ?: continue
            if (!unfinishedOnly || (item.optString("status") != STATUS_COMPLETED && item.optString("status") != STATUS_CANCELLED)) {
                result.put(JSONObject(item.toString()))
            }
        }
        result
    }

    /**
     * Merge a validated Drive archive without replacing existing local task state.
     * Existing device records win on ID collisions; completion still requires evidence.
     */
    fun restoreMerge(context: Context, raw: String): Boolean = synchronized(lock) {
        try {
            val incoming = JSONArray(raw)
            val current = read(context)
            val merged = LinkedHashMap<String, JSONObject>()
            for (i in 0 until incoming.length()) {
                val item = incoming.optJSONObject(i) ?: continue
                val id = item.optString("id").trim()
                val description = item.optString("description").trim()
                val status = item.optString("status").trim().lowercase()
                val evidence = item.optString("evidence")
                if (id.isBlank() || description.isBlank() || status !in ALL_STATUSES ||
                    !RuminTaskMemoryPolicy.canApplyStatus(status, evidence)) continue
                val normalized = JSONObject(item.toString())
                    .put("description", description.take(4000))
                    .put("origin", item.optString("origin", "drive_restore").take(80))
                    .put("progress", item.optString("progress").take(2000))
                    .put("evidence", evidence.take(4000))
                val previous = merged[id]
                val previousUpdated = if (previous == null) Long.MIN_VALUE
                    else previous.optLong("updatedAt", previous.optLong("createdAt", 0L))
                val incomingUpdated = normalized.optLong("updatedAt", normalized.optLong("createdAt", 0L))
                if (previous == null || incomingUpdated >= previousUpdated) merged[id] = normalized
            }
            for (i in 0 until current.length()) {
                val item = current.optJSONObject(i) ?: continue
                val id = item.optString("id")
                if (id.isNotBlank()) {
                    val previous = merged[id]
                    val currentUpdated = item.optLong("updatedAt", item.optLong("createdAt", 0L))
                    val previousUpdated = if (previous == null) Long.MIN_VALUE
                        else previous.optLong("updatedAt", previous.optLong("createdAt", 0L))
                    // Keep local state on a timestamp tie; otherwise retain whichever
                    // device has the latest task transition.
                    if (previous == null || currentUpdated >= previousUpdated) {
                        merged[id] = JSONObject(item.toString())
                    }
                }
            }
            val result = JSONArray()
            merged.values.toList().takeLast(MAX_TASKS).forEach { result.put(it) }
            persist(context, result)
        } catch (_: Exception) { false }
    }

    private fun read(context: Context): JSONArray {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TASKS, "[]")
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun persist(context: Context, tasks: JSONArray): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_TASKS, tasks.toString()).commit()

    private fun trimOldCompleted(tasks: JSONArray) {
        while (tasks.length() > MAX_TASKS) {
            var removable = -1
            for (i in 0 until tasks.length()) {
                if (tasks.optJSONObject(i)?.optString("status") == STATUS_COMPLETED) {
                    removable = i
                    break
                }
            }
            if (removable < 0) break
            val compact = JSONArray()
            for (i in 0 until tasks.length()) if (i != removable) compact.put(tasks.opt(i))
            while (tasks.length() > 0) tasks.remove(tasks.length() - 1)
            for (i in 0 until compact.length()) tasks.put(compact.opt(i))
        }
    }

    const val STATUS_NOT_STARTED = "not_started"
    const val STATUS_IN_PROGRESS = "in_progress"
    const val STATUS_COMPLETED = "completed"
    const val STATUS_BLOCKED = "blocked"
    const val STATUS_CANCELLED = "cancelled"
    private val ALL_STATUSES = setOf(STATUS_NOT_STARTED, STATUS_IN_PROGRESS, STATUS_COMPLETED, STATUS_BLOCKED, STATUS_CANCELLED)
}

internal object RuminTaskMemoryPolicy {
    fun canApplyStatus(status: String, evidence: String): Boolean =
        status != RuminTaskMemoryStore.STATUS_COMPLETED || evidence.isNotBlank()
}

package com.ruminai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal enum class AgentTaskState(val persisted: String) {
    QUEUED("queued"),
    PLANNING("planning"),
    RUNNING("running"),
    WAITING_INPUT("waiting_input"),
    WAITING_PERMISSION("waiting_permission"),
    WAITING_RETRY("waiting_retry"),
    INTERRUPTED("interrupted"),
    COMPLETED("completed"),
    VERIFICATION_INCOMPLETE("verification_incomplete"),
    FAILED("failed"),
    CANCELLED("cancelled");

    fun canTransitionTo(next: AgentTaskState): Boolean {
        if (this == next) return true
        return when (this) {
            QUEUED -> next in setOf(PLANNING, RUNNING, CANCELLED, FAILED)
            PLANNING -> next in setOf(RUNNING, WAITING_INPUT, WAITING_RETRY, INTERRUPTED, FAILED, CANCELLED)
            RUNNING -> next in setOf(RUNNING, WAITING_INPUT, WAITING_PERMISSION, WAITING_RETRY, INTERRUPTED, COMPLETED, VERIFICATION_INCOMPLETE, FAILED, CANCELLED)
            WAITING_INPUT -> next in setOf(PLANNING, RUNNING, CANCELLED, FAILED, INTERRUPTED)
            WAITING_PERMISSION -> next in setOf(RUNNING, CANCELLED, FAILED, INTERRUPTED)
            WAITING_RETRY -> next in setOf(RUNNING, FAILED, CANCELLED, INTERRUPTED)
            INTERRUPTED -> next in setOf(PLANNING, RUNNING, CANCELLED, FAILED)
            VERIFICATION_INCOMPLETE -> next in setOf(RUNNING, FAILED, CANCELLED)
            FAILED, COMPLETED, CANCELLED -> false
        }
    }

    companion object {
        fun from(value: String): AgentTaskState? = values().firstOrNull { it.persisted == value }
    }
}

/**
 * Durable, bounded task journal for the Autonomous Agent.
 *
 * This journal survives Activity/WebView recreation. It does not run work in
 * the background; interrupted tasks are exposed for explicit recovery.
 */
internal class AgentTaskStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("rumin_agent_tasks_v1", Context.MODE_PRIVATE)
    private val lock = Any()

    fun save(
        taskId: String,
        goal: String,
        state: String,
        planJson: String,
        stepsJson: String,
        result: String
    ): Boolean {
        if (taskId.isBlank() || taskId.length > 120) return false
        val nextState = AgentTaskState.from(state) ?: return false
        return synchronized(lock) {
            try {
                val all = readAll()
                val previous = all.optJSONObject(taskId) ?: JSONObject()
                val previousState = previous.optString("state").takeIf { it.isNotBlank() }?.let { AgentTaskState.from(it) }
                if (previousState != null && !previousState.canTransitionTo(nextState)) return@synchronized false
                val now = System.currentTimeMillis()
                val item = JSONObject()
                    .put("taskId", taskId)
                    .put("goal", goal.take(1000))
                    .put("state", state.take(80))
                    .put("plan", safeJson(planJson, JSONObject()))
                    .put("steps", safeJson(stepsJson, JSONArray()))
                    .put("result", result.take(2000))
                    .put("createdAt", previous.optLong("createdAt", now))
                    .put("updatedAt", now)
                all.put(taskId, item)
                trim(all, 30)
                prefs.edit().putString("tasks", all.toString()).commit()
            } catch (_: Exception) {
                false
            }
        }
    }

    fun recoverable(): JSONArray = synchronized(lock) {
        val now = System.currentTimeMillis()
        val result = JSONArray()
        val all = readAll()
        val keys = all.keys()
        while (keys.hasNext()) {
            val item = all.optJSONObject(keys.next()) ?: continue
            val state = item.optString("state")
            val updated = item.optLong("updatedAt")
            val age = now - updated
            if (state in setOf("running", "interrupted", "waiting_retry", "waiting_permission", "waiting_input") && age in 0..(7L * 24 * 60 * 60 * 1000)) {
                result.put(item)
            }
        }
        result
    }

    fun markRunningAsInterrupted() = synchronized(lock) {
        val all = readAll()
        val keys = all.keys()
        val now = System.currentTimeMillis()
        while (keys.hasNext()) {
            val key = keys.next()
            val item = all.optJSONObject(key) ?: continue
            if (item.optString("state") == "running") {
                item.put("state", "interrupted")
                    .put("result", "অ্যাপ বন্ধ বা পুনরায় চালু হয়েছে; আগের কাজটি পুনরুদ্ধারের অপেক্ষায়।")
                    .put("updatedAt", now)
            }
        }
        prefs.edit().putString("tasks", all.toString()).apply()
    }

    fun all(): JSONArray = synchronized(lock) {
        val result = JSONArray()
        val all = readAll()
        val keys = all.keys()
        while (keys.hasNext()) {
            val item = all.optJSONObject(keys.next()) ?: continue
            result.put(item)
        }
        result
    }

    private fun readAll(): JSONObject = try {
        JSONObject(prefs.getString("tasks", "{}") ?: "{}")
    } catch (_: Exception) {
        JSONObject()
    }

    private fun safeJson(raw: String, fallback: Any): Any = try {
        if (raw.isBlank()) fallback else if (fallback is JSONArray) JSONArray(raw) else JSONObject(raw)
    } catch (_: Exception) {
        fallback
    }

    private fun trim(all: JSONObject, limit: Int) {
        if (all.length() <= limit) return
        val entries = mutableListOf<Pair<String, Long>>()
        val keys = all.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            entries.add(key to (all.optJSONObject(key)?.optLong("updatedAt") ?: 0L))
        }
        entries.sortedBy { it.second }.take(entries.size - limit).forEach { all.remove(it.first) }
    }
}

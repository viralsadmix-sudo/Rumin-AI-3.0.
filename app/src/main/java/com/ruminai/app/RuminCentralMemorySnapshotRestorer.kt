package com.ruminai.app

import android.content.Context
import org.json.JSONObject

/** Restores every native memory domain from a validated central-memory snapshot. */
internal object RuminCentralMemorySnapshotRestorer {
    fun restore(context: Context, raw: String): Boolean = try {
        val backup = JSONObject(raw)
        require(backup.optString("format") == "rumin-ai-backup" && backup.optInt("version") == 1)
        val native = backup.optJSONObject("native") ?: JSONObject()
        val facts = native.optString("savedFacts", "[]")
        val summary = native.optString("savedSummary", "null")
        val chatHistory = native.optString("chatHistory", "[]")
        val tasks = native.optString("tasks", "[]")
        val checkpoint = native.optString("checkpoint", "")
        val auditLog = native.optString("auditLog", "[]")
        val factsOk = RuminSavedMemoryStore.save(context, "facts", facts)
        val summaryOk = RuminSavedMemoryStore.save(context, "summary", summary)
        val chatOk = RuminChatHistoryStore.importLegacy(context, chatHistory)
        val tasksOk = RuminTaskMemoryStore.restoreMerge(context, tasks)
        val checkpointOk = AgentTaskStore.restoreIfEmpty(context, checkpoint, auditLog)
        factsOk && summaryOk && chatOk && tasksOk && checkpointOk
    } catch (_: Exception) {
        false
    }
}

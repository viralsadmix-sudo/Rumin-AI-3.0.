package com.ruminai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Restores every native memory domain from a validated central-memory snapshot. */
internal object RuminCentralMemorySnapshotRestorer {
    /**
     * Compatibility wrapper for the WebView bridge. Worker code should use restoreOrThrow()
     * so a failed store is identified instead of being reported as an opaque merge failure.
     */
    fun restore(context: Context, raw: String): Boolean = try {
        restoreOrThrow(context, raw)
        true
    } catch (_: Exception) {
        false
    }

    @Throws(IllegalStateException::class)
    fun restoreOrThrow(context: Context, raw: String) {
        val backup = try { JSONObject(raw) } catch (error: Exception) {
            throw IllegalStateException("Central Drive snapshot is not valid JSON.", error)
        }
        require(backup.optString("format") == "rumin-ai-backup" && backup.optInt("version") == 1) {
            "Central Drive snapshot format/version is unsupported."
        }
        val native = backup.optJSONObject("native") ?: JSONObject()
        val facts = native.optString("savedFacts", "[]")
        val summary = native.optString("savedSummary", "null")
        val chatHistory = native.optString("chatHistory", "[]")
        val tasks = native.optString("tasks", "[]")
        val checkpoint = native.optString("checkpoint", "")
        val auditLog = native.optString("auditLog", "[]")

        // Validate serialized containers before mutating any local store.
        try { JSONArray(facts) } catch (error: Exception) {
            throw IllegalStateException("Drive Memory restore validation failed: saved facts are malformed.", error)
        }
        try {
            val tokener = JSONTokener(summary)
            tokener.nextValue()
            require(tokener.nextClean() == 0.toChar())
        } catch (error: Exception) {
            throw IllegalStateException("Drive Memory restore validation failed: saved summary is malformed.", error)
        }
        try { JSONArray(chatHistory) } catch (error: Exception) {
            throw IllegalStateException("Drive Memory restore validation failed: chat history is malformed.", error)
        }
        try { JSONArray(tasks) } catch (error: Exception) {
            throw IllegalStateException("Drive Memory restore validation failed: task memory is malformed.", error)
        }
        try { JSONArray(auditLog) } catch (error: Exception) {
            throw IllegalStateException("Drive Memory restore validation failed: audit log is malformed.", error)
        }

        check(RuminSavedMemoryStore.save(context, "facts", facts)) {
            "Drive Memory restore failed at saved facts store."
        }
        check(RuminSavedMemoryStore.save(context, "summary", summary)) {
            "Drive Memory restore failed at saved summary store."
        }
        check(RuminChatHistoryStore.importLegacy(context, chatHistory)) {
            "Drive Memory restore failed at chat history store."
        }
        check(RuminTaskMemoryStore.restoreMerge(context, tasks)) {
            "Drive Memory restore failed at task memory store."
        }
        check(AgentTaskStore.restoreIfEmpty(context, checkpoint, auditLog)) {
            "Drive Memory restore failed at execution checkpoint store."
        }
    }
}

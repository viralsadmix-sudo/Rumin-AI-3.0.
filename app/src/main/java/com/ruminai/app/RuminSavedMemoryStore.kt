package com.ruminai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONTokener

/**
 * Device-local saved facts and compact summary memory.
 * Chat transcripts remain in RuminChatHistoryStore; task state remains in RuminTaskMemoryStore.
 */
internal object RuminSavedMemoryStore {
    private const val PREFS = "rumin_saved_memory_v1"
    private const val MAX_BYTES = 2_000_000
    private val allowedKeys = setOf("facts", "summary")
    private val lock = Any()

    fun save(context: Context, key: String, data: String): Boolean = synchronized(lock) {
        val normalizedKey = key.trim().lowercase()
        if (normalizedKey !in allowedKeys || data.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return@synchronized false
        val parsed = try {
            val tokener = JSONTokener(data)
            val value = tokener.nextValue()
            if (tokener.nextClean() != 0.toChar()) return@synchronized false
            value
        } catch (_: Exception) { return@synchronized false }

        if (normalizedKey == "facts") {
            val facts = parsed as? JSONArray ?: return@synchronized false
            if (facts.length() > 40) return@synchronized false
            for (i in 0 until facts.length()) {
                val fact = facts.optString(i, "")
                if (fact.isBlank() || fact.length > 4000) return@synchronized false
            }
        }
        try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(normalizedKey, data).commit()
        } catch (_: Exception) { false }
    }

    fun load(context: Context, key: String): String = synchronized(lock) {
        val normalizedKey = key.trim().lowercase()
        if (normalizedKey !in allowedKeys) return@synchronized ""
        val fallback = if (normalizedKey == "facts") "[]" else "null"
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(normalizedKey, fallback) ?: fallback
    }
}

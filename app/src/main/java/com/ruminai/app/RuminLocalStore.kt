package com.ruminai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Explicit, on-device memory for facts the user asks Rumin to remember.
 * Nothing is uploaded or inferred automatically.
 */
internal class RuminLocalStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("rumin_local_memory", Context.MODE_PRIVATE)

    @Synchronized
    fun remember(key: String, value: String): Boolean {
        val cleanKey = key.trim().take(100)
        val cleanValue = value.trim().take(1000)
        if (cleanKey.isBlank() || cleanValue.isBlank()) return false
        val items = readItems()
        val existing = (0 until items.length()).firstOrNull {
            items.optJSONObject(it)?.optString("key")?.equals(cleanKey, ignoreCase = true) == true
        }
        val item = JSONObject().put("key", cleanKey).put("value", cleanValue).put("updatedAt", System.currentTimeMillis())
        if (existing == null) items.put(item) else items.put(existing, item)
        prefs.edit().putString("items", items.toString()).apply()
        return true
    }

    @Synchronized
    fun recall(key: String): String? {
        val query = key.trim()
        if (query.isBlank()) return null
        val items = readItems()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            if (item.optString("key").equals(query, ignoreCase = true)) return item.optString("value")
        }
        return null
    }

    @Synchronized
    fun forget(key: String): Boolean {
        val query = key.trim()
        if (query.isBlank()) return false
        val old = readItems()
        val updated = JSONArray()
        var removed = false
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (!removed && item.optString("key").equals(query, ignoreCase = true)) {
                removed = true
            } else {
                updated.put(item)
            }
        }
        if (removed) prefs.edit().putString("items", updated.toString()).apply()
        return removed
    }

    @Synchronized
    fun listJson(): String = readItems().toString()

    @Synchronized
    fun clear(): Boolean {
        prefs.edit().remove("items").apply()
        return true
    }

    private fun readItems(): JSONArray = try {
        JSONArray(prefs.getString("items", "[]") ?: "[]")
    } catch (_: Exception) {
        JSONArray()
    }
}

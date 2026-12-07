package com.ruminai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Device-local queue for social content prepared by the user.
 * Drafts are never published by this store; publishing requires an explicit
 * user action in the Social Agent UI and a separately verified Android task.
 */
internal object RuminSocialDraftStore {
    private const val PREFS = "rumin_social_drafts"
    private const val KEY = "items"
    private val allowedPlatforms = setOf("facebook", "instagram", "youtube")
    private val allowedTypesByPlatform = mapOf(
        "facebook" to setOf("post", "story", "comment_reply", "message"),
        "instagram" to setOf("post", "story", "comment_reply", "message"),
        "youtube" to setOf("post", "comment_reply")
    )
    private val allowedStatuses = setOf("draft", "approved", "in_progress", "verified_published", "failed")

    fun save(context: Context, type: String, content: String, target: String = ""): JSONObject? {
        val normalizedType = type.trim().lowercase()
        val clean = content.trim()
        if (normalizedType !in allowedTypes || clean.isBlank() || clean.length > 10000 || target.length > 5000) return null
        val id = UUID.randomUUID().toString()
        val item = JSONObject()
            .put("id", id)
            .put("platform", normalizedPlatform)\n            .put("type", normalizedType)
            .put("content", clean)
            .put("target", target.trim())
            .put("status", "draft")
            .put("createdAt", System.currentTimeMillis())
            .put("updatedAt", System.currentTimeMillis())
        val all = read(context)
        all.put(item)
        write(context, all)
        return JSONObject(item.toString())
    }

    fun list(context: Context): JSONArray = read(context)

    fun updateStatus(context: Context, id: String, status: String): Boolean {
        if (id.isBlank() || status !in allowedStatuses) return false
        val all = read(context)
        for (i in 0 until all.length()) {
            val item = all.optJSONObject(i) ?: continue
            if (item.optString("id") == id) {
                item.put("status", status).put("updatedAt", System.currentTimeMillis())
                write(context, all)
                return true
            }
        }
        return false
    }

    fun delete(context: Context, id: String): Boolean {
        if (id.isBlank()) return false
        val all = read(context)
        val kept = JSONArray()
        var removed = false
        for (i in 0 until all.length()) {
            val item = all.optJSONObject(i) ?: continue
            if (item.optString("id") == id) removed = true else kept.put(item)
        }
        if (removed) write(context, kept)
        return removed
    }

    private fun read(context: Context): JSONArray = try {
        JSONArray(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]")
    } catch (_: Exception) { JSONArray() }

    private fun write(context: Context, items: JSONArray) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, items.toString()).apply()
    }
}

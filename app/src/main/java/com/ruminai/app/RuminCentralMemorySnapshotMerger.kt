package com.ruminai.app

import org.json.JSONArray
import org.json.JSONObject

/** Merges encrypted central snapshots after decryption so one device cannot erase another device's history. */
internal object RuminCentralMemorySnapshotMerger {
    private val mergeableWebKeys = setOf(
        "rumin_text_history",
        "rumin_voice_history",
        "rumin_saved_facts",
        "rumin_agent_skills_v1"
    )

    fun merge(localRaw: String, remoteRaw: String): String {
        val local = JSONObject(localRaw)
        val remote = JSONObject(remoteRaw)
        require(local.optString("format") == "rumin-ai-backup" && local.optInt("version") == 1)
        require(remote.optString("format") == "rumin-ai-backup" && remote.optInt("version") == 1)

        val merged = JSONObject(remote.toString())
        val remoteWeb = remote.optJSONObject("webStorage") ?: JSONObject()
        val localWeb = local.optJSONObject("webStorage") ?: JSONObject()
        val web = JSONObject(remoteWeb.toString())
        val webKeys = (0 until localWeb.length()).map { localWeb.keys().asSequence().toList()[it] }
        webKeys.forEach { key ->
            val localValue = localWeb.optString(key, "")
            val remoteValue = remoteWeb.optString(key, "")
            if (key in mergeableWebKeys) {
                web.put(key, mergeArrayStrings(remoteValue, localValue, 500))
            } else if (localValue.isNotEmpty()) {
                web.put(key, localValue)
            }
        }
        merged.put("webStorage", web)

        val remoteNative = remote.optJSONObject("native") ?: JSONObject()
        val localNative = local.optJSONObject("native") ?: JSONObject()
        val native = JSONObject(remoteNative.toString())
        listOf("chatHistory", "tasks", "auditLog", "savedFacts").forEach { key ->
            val localValue = localNative.optString(key, "")
            val remoteValue = remoteNative.optString(key, "")
            if (localValue.isNotEmpty() || remoteValue.isNotEmpty()) {
                native.put(key, mergeArrayStrings(remoteValue, localValue, if (key == "chatHistory") 500 else 1000))
            }
        }
        listOf("savedSummary", "checkpoint").forEach { key ->
            val value = localNative.optString(key, "")
            if (value.isNotEmpty()) native.put(key, value)
        }
        merged.put("native", native)
        if (local.has("gmail") && !local.isNull("gmail")) merged.put("gmail", local.opt("gmail"))
        merged.put("createdAt", java.time.Instant.now().toString())
        return merged.toString()
    }

    private fun mergeArrayStrings(remoteRaw: String, localRaw: String, limit: Int): String {
        val merged = JSONArray()
        val seen = LinkedHashSet<String>()
        fun append(raw: String) {
            if (raw.isBlank()) return
            val array = try { JSONArray(raw) } catch (_: Exception) { return }
            for (index in 0 until array.length()) {
                val item = array.opt(index) ?: continue
                val encoded = JSONObject.wrap(item)?.toString() ?: item.toString()
                if (seen.add(encoded)) merged.put(item)
            }
        }
        append(remoteRaw)
        append(localRaw)
        val bounded = JSONArray()
        val start = (merged.length() - limit).coerceAtLeast(0)
        for (index in start until merged.length()) bounded.put(merged.opt(index))
        return bounded.toString()
    }
}

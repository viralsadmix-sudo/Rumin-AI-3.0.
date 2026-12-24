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
        val webKeys = mutableListOf<String>()
        val webIterator = localWeb.keys()
        while (webIterator.hasNext()) webKeys.add(webIterator.next())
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
                native.put(
                    key,
                    if (key == "tasks") mergeTasksById(remoteValue, localValue, 1000)
                    else mergeArrayStrings(remoteValue, localValue, if (key == "chatHistory") Int.MAX_VALUE else 1000)
                )
            }
        }
        listOf("savedSummary", "checkpoint").forEach { key ->
            val value = localNative.optString(key, "")
            if (value.isNotEmpty() && value != "null") native.put(key, value)
        }
        merged.put("native", native)
        if (local.has("gmail") && !local.isNull("gmail")) merged.put("gmail", local.opt("gmail"))
        val localCreated = local.optString("createdAt", "")
        val remoteCreated = remote.optString("createdAt", "")
        merged.put("createdAt", if (localCreated >= remoteCreated) localCreated else remoteCreated)
        return merged.toString()
    }

    private fun mergeTasksById(remoteRaw: String, localRaw: String, limit: Int): String {
        val remote = try { if (remoteRaw.isBlank()) JSONArray() else JSONArray(remoteRaw) } catch (_: Exception) { JSONArray() }
        val local = try { if (localRaw.isBlank()) JSONArray() else JSONArray(localRaw) } catch (_: Exception) { JSONArray() }
        val byId = LinkedHashMap<String, JSONObject>()
        val unkeyed = LinkedHashMap<String, Any?>()

        fun append(array: JSONArray) {
            for (index in 0 until array.length()) {
                val item = array.opt(index) ?: continue
                val task = item as? JSONObject
                val id = task?.optString("id")?.trim().orEmpty()
                if (task == null || id.isBlank()) {
                    unkeyed.putIfAbsent(item.toString(), item)
                    continue
                }
                val previous = byId[id]
                val nextUpdated = task.optLong("updatedAt", task.optLong("createdAt", 0L))
                val previousUpdated = if (previous == null) Long.MIN_VALUE
                    else previous.optLong("updatedAt", previous.optLong("createdAt", 0L))
                // Remote is appended first and local second: a timestamp tie deliberately
                // prefers the local copy, while a newer remote state is retained.
                if (previous == null || nextUpdated >= previousUpdated) {
                    byId[id] = JSONObject(task.toString())
                }
            }
        }
        append(remote)
        append(local)

        val merged = JSONArray()
        val records = byId.values.toList().sortedBy { it.optLong("updatedAt", it.optLong("createdAt", 0L)) }
        val bounded = records.takeLast(limit)
        bounded.forEach { merged.put(it) }
        unkeyed.values.forEach { merged.put(it) }
        return merged.toString()
    }

    private fun mergeArrayStrings(remoteRaw: String, localRaw: String, limit: Int): String {
        val remoteArray = try { if (remoteRaw.isBlank()) JSONArray() else JSONArray(remoteRaw) } catch (_: Exception) { null }
        val localArray = try { if (localRaw.isBlank()) JSONArray() else JSONArray(localRaw) } catch (_: Exception) { null }
        if (remoteArray == null && localArray == null) return localRaw.ifBlank { remoteRaw }
        val merged = JSONArray()
        val seen = LinkedHashSet<String>()
        fun append(array: JSONArray?) {
            if (array == null) return
            for (index in 0 until array.length()) {
                val item = array.opt(index) ?: continue
                val encoded = item.toString()
                if (seen.add(encoded)) merged.put(item)
            }
        }
        append(remoteArray)
        append(localArray)
        val bounded = JSONArray()
        val start = (merged.length() - limit).coerceAtLeast(0)
        for (index in start until merged.length()) bounded.put(merged.opt(index))
        return bounded.toString()
    }
}

package com.ruminai.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/** Append-only local archive, separate from planner context and task memory. */
internal object RuminChatHistoryStore {
    private const val DB_NAME = "rumin_chat_history_v1.db"
    private const val TABLE = "messages"

    private class Helper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE $TABLE (id INTEGER PRIMARY KEY AUTOINCREMENT, role TEXT NOT NULL, content TEXT NOT NULL, created_at INTEGER NOT NULL)")
            db.execSQL("CREATE INDEX idx_\${TABLE}_created_at ON $TABLE(created_at)")
        }
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    @Volatile private var cachedHelper: Helper? = null
    private fun helper(context: Context): Helper = cachedHelper ?: synchronized(this) {
        cachedHelper ?: Helper(context.applicationContext).also { cachedHelper = it }
    }
    private fun database(context: Context) = helper(context).writableDatabase

    @Synchronized fun append(context: Context, role: String, content: String): Boolean {
        val normalized = when (role.trim().lowercase()) {
            "u", "user" -> "user"
            "b", "assistant", "rumin" -> "assistant"
            else -> return false
        }
        val clean = content.trim().take(20000)
        if (clean.isBlank()) return false
        return try {
            val values = ContentValues().apply {
                put("role", normalized)
                put("content", clean)
                put("created_at", System.currentTimeMillis())
            }
            database(context).insertOrThrow(TABLE, null, values) > 0
        } catch (_: Exception) { false }
    }

    /** Imports the legacy WebView histories exactly once, without overwriting archived rows. */
    @Synchronized fun importLegacy(context: Context, raw: String): Boolean {
        return try {
            val db = database(context)
            val source = JSONArray(raw)
            db.beginTransaction()
            try {
                for (i in 0 until source.length()) {
                    val item = source.optJSONObject(i) ?: continue
                    val role = when (item.optString("r")) {
                        "u", "user" -> "user"
                        "b", "assistant" -> "assistant"
                        else -> continue
                    }
                    val content = item.optString("t").trim().take(20000)
                    if (content.isBlank()) continue
                    val hasTimestamp = item.has("at")
                    val createdAt = item.optLong("at", System.currentTimeMillis() + i)
                    val selection = if (hasTimestamp) "role=? AND content=? AND created_at=?" else "role=? AND content=?"
                    val selectionArgs = if (hasTimestamp) arrayOf(role, content, createdAt.toString()) else arrayOf(role, content)
                    val alreadyPresent = db.query(
                        TABLE, arrayOf("id"), selection, selectionArgs,
                        null, null, "id DESC", "1"
                    ).use { it.moveToFirst() }
                    if (alreadyPresent) continue
                    val values = ContentValues().apply {
                        put("role", role)
                        put("content", content)
                        put("created_at", createdAt)
                    }
                    db.insertOrThrow(TABLE, null, values)
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            true
        } catch (_: Exception) { false }
    }

    @Synchronized fun clear(context: Context): Boolean = try {
        database(context).delete(TABLE, null, null) >= 0
    } catch (_: Exception) { false }

    /** Returns archive metadata without exposing conversation contents. */
    @Synchronized fun stats(context: Context): String {
        return try {
            val db = database(context)
            val count = db.rawQuery("SELECT COUNT(*) FROM $TABLE", null).use { cursor ->
                cursor.moveToFirst()
                cursor.getLong(0)
            }
            val latestAt = db.rawQuery("SELECT MAX(created_at) FROM $TABLE", null).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else 0L
            }
            JSONObject().put("count", count).put("latestAt", latestAt).toString()
        } catch (_: Exception) {
            JSONObject().put("count", -1).put("latestAt", 0).toString()
        }
    }

    /** Returns newest entries in chronological order for current AI context. */
    @Synchronized fun loadRecent(context: Context, requestedLimit: Int): String {
        val limit = requestedLimit.coerceIn(1, 200)
        return try {
            val rows = JSONArray()
            database(context).rawQuery(
                "SELECT role, content, created_at FROM $TABLE ORDER BY id DESC LIMIT ?",
                arrayOf(limit.toString())
            ).use { cursor ->
                val reversed = ArrayList<JSONObject>()
                while (cursor.moveToNext()) {
                    reversed.add(JSONObject()
                        .put("r", if (cursor.getString(0) == "user") "u" else "b")
                        .put("t", cursor.getString(1))
                        .put("at", cursor.getLong(2)))
                }
                reversed.asReversed().forEach { rows.put(it) }
            }
            rows.toString()
        } catch (_: Exception) { "[]" }
    }

    /** Searches the full local mirror of the encrypted Drive archive for relevant older turns. */
    @Synchronized fun searchRelevant(context: Context, query: String, requestedLimit: Int): String {
        return try {
            val stopWords = setOf("আমি", "আমার", "আপনি", "তুমি", "এটা", "সেটা", "করে", "করো", "কী", "কি", "হবে", "হয়", "হয়", "একটা", "the", "and", "for", "with", "that", "this", "what", "when", "where", "how")
            val terms = Regex("[\\p{L}\\p{N}]{2,}")
                .findAll(query.lowercase())
                .map { it.value }
                .filter { it !in stopWords }
                .distinct()
                .take(8)
                .toList()
            if (terms.isEmpty()) return "[]"
            val where = terms.joinToString(" OR ") { "content LIKE ?" }
            val args = terms.map { "%$it%" }.toTypedArray()
            data class Match(val role: String, val content: String, val at: Long, val score: Int)
            val matches = ArrayList<Match>()
            database(context).rawQuery(
                "SELECT role, content, created_at FROM $TABLE WHERE $where ORDER BY created_at DESC LIMIT 400",
                args
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val content = cursor.getString(1)
                    val lower = content.lowercase()
                    val score = terms.sumOf { term ->
                        Regex(Regex.escape(term)).findAll(lower).count()
                    }
                    if (score > 0) matches.add(Match(cursor.getString(0), content, cursor.getLong(2), score))
                }
            }
            val selected = matches.sortedWith(compareByDescending<Match> { it.score }.thenByDescending { it.at })
                .take(requestedLimit.coerceIn(1, 12))
                .sortedBy { it.at }
            val result = JSONArray()
            selected.forEach { item ->
                result.put(JSONObject()
                    .put("r", if (item.role == "user") "u" else "b")
                    .put("t", item.content.take(1800))
                    .put("at", item.at)
                    .put("score", item.score))
            }
            result.toString()
        } catch (_: Exception) { "[]" }
    }

    /** Exports the complete append-only archive for encrypted Drive backup/sync, not AI context. */
    @Synchronized fun loadAll(context: Context): String {
        return try {
            val rows = JSONArray()
            database(context).rawQuery(
                "SELECT role, content, created_at FROM $TABLE ORDER BY id ASC",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    rows.put(JSONObject()
                        .put("r", if (cursor.getString(0) == "user") "u" else "b")
                        .put("t", cursor.getString(1))
                        .put("at", cursor.getLong(2)))
                }
            }
            rows.toString()
        } catch (_: Exception) { "[]" }
    }
}

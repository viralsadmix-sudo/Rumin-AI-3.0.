package com.ruminai.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Read-only Gmail metadata importer.
 * It deliberately stores headers and snippets only; message bodies and attachments are not downloaded.
 */
internal object GmailMemoryManager {
    private const val API = "https://gmail.googleapis.com/gmail/v1/users/me"
    private const val USER_INFO = "https://www.googleapis.com/oauth2/v2/userinfo"

    fun accountEmail(accessToken: String): String {
        val json = JSONObject(request("GET", USER_INFO, accessToken))
        return json.optString("email").trim().also {
            require(it.isNotBlank()) { "Google account email পাওয়া যায়নি।" }
        }
    }

    fun searchMetadata(accessToken: String, query: String, requestedLimit: Int = 15): JSONObject {
        val cleanQuery = query.trim().take(200).ifBlank { "newer_than:30d" }
        val limit = requestedLimit.coerceIn(1, 20)
        val listUrl = "$API/messages?q=${encode(cleanQuery)}&maxResults=$limit"
        val listed = JSONObject(request("GET", listUrl, accessToken))
        val ids = listed.optJSONArray("messages") ?: JSONArray()
        val messages = JSONArray()
        for (index in 0 until ids.length()) {
            val id = ids.optJSONObject(index)?.optString("id").orEmpty()
            if (id.isBlank()) continue
            val detailUrl = "$API/messages/${encode(id)}?format=metadata&metadataHeaders=Subject&metadataHeaders=From&metadataHeaders=Date"
            val detail = JSONObject(request("GET", detailUrl, accessToken))
            val headers = detail.optJSONObject("payload")?.optJSONArray("headers") ?: JSONArray()
            var subject = ""
            var from = ""
            var date = ""
            for (headerIndex in 0 until headers.length()) {
                val header = headers.optJSONObject(headerIndex) ?: continue
                when (header.optString("name").lowercase()) {
                    "subject" -> subject = header.optString("value").take(500)
                    "from" -> from = header.optString("value").take(500)
                    "date" -> date = header.optString("value").take(120)
                }
            }
            messages.put(JSONObject()
                .put("id", id)
                .put("threadId", detail.optString("threadId"))
                .put("subject", subject)
                .put("from", from)
                .put("date", date)
                .put("snippet", detail.optString("snippet").take(1000)))
        }
        return JSONObject()
            .put("query", cleanQuery)
            .put("count", messages.length())
            .put("messages", messages)
            .put("note", "Only email headers and short snippets were retrieved; bodies and attachments were not downloaded.")
    }

    private fun request(method: String, url: String, accessToken: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Authorization", "Bearer $accessToken")
            connection.setRequestProperty("Accept", "application/json")
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = try { JSONObject(body).optJSONObject("error")?.optString("message").orEmpty() } catch (_: Exception) { "" }
                throw IllegalStateException("Gmail API HTTP $code" + if (detail.isBlank()) "" else ": $detail")
            }
            return body
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

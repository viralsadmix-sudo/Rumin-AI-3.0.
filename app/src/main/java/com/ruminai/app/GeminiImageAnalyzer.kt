package com.ruminai.app

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** One-shot, user-triggered image understanding using the owner's encrypted Gemini API key. */
internal object GeminiImageAnalyzer {
    fun analyze(apiKey: String, image: ByteArray, mimeType: String, prompt: String): String {
        require(apiKey.isNotBlank()) { "Gemini API Key সেট করা নেই। Settings থেকে key যোগ করুন।" }
        require(image.isNotEmpty()) { "বিশ্লেষণের জন্য ছবি খালি।" }
        require(mimeType == "image/jpeg" || mimeType == "image/png" || mimeType == "image/webp") {
            "এই ছবির ফরম্যাট সমর্থিত নয়: $mimeType"
        }
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" +
            java.net.URLEncoder.encode(apiKey, "UTF-8"))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray()
                .put(JSONObject().put("text", prompt.ifBlank { "ছবিটি বাংলায় বিশ্লেষণ করো। দৃশ্যমান তথ্যের বাইরে অনুমান কোরো না।" }))
                .put(JSONObject().put("inline_data", JSONObject()
                    .put("mime_type", mimeType)
                    .put("data", Base64.encodeToString(image, Base64.NO_WRAP))))))
            .put("generationConfig", JSONObject().put("temperature", 0.2).put("maxOutputTokens", 900))
        val connection = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 45000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = runCatching { JSONObject(response).optJSONObject("error")?.optString("message") }.getOrNull()
                throw IllegalStateException("Gemini HTTP $code: ${detail?.take(500) ?: response.take(500)}")
            }
            val root = JSONObject(response)
            val candidates = root.optJSONArray("candidates")
            val parts = candidates?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            val text = buildString {
                if (parts != null) for (i in 0 until parts.length()) {
                    val part = parts.optJSONObject(i) ?: continue
                    val piece = part.optString("text")
                    if (piece.isNotBlank()) { if (isNotEmpty()) append("\n"); append(piece) }
                }
            }.trim()
            return text.ifBlank { "Gemini ছবিটি বিশ্লেষণ করে কোনো পাঠ্য উত্তর দেয়নি।" }
        } finally {
            connection.disconnect()
        }
    }
}

package com.ruminai.app

import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Requests raw 24 kHz PCM from ElevenLabs. The API key is read from Android Keystore
 * by the caller and is never embedded in source code or persisted by this client.
 */
internal object ElevenLabsSpeechClient {
    const val DEFAULT_VOICE_ID = "zUJLnjPDsuwAOkLFqZLP"
    private const val MODEL_ID = "eleven_multilingual_v2"
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    fun validateKey(apiKey: String): String {
        require(apiKey.isNotBlank()) { "ElevenLabs API Key সেট করা নেই।" }
        val request = Request.Builder()
            .url("https://api.elevenlabs.io/v1/user")
            .header("xi-api-key", apiKey)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = try {
                    val json = JSONObject(body)
                    json.optJSONObject("detail")?.optString("message")
                        ?.takeIf { it.isNotBlank() }
                        ?: json.optJSONObject("detail")?.optString("status")
                } catch (_: Exception) { null }
                throw IllegalStateException("ElevenLabs Key যাচাই ব্যর্থ (HTTP ${response.code}): ${detail ?: response.message}")
            }
            val json = JSONObject(body)
            return json.optString("first_name").ifBlank { "সফল" }
        }
    }

    fun createSynthesisCall(apiKey: String, text: String, voiceId: String = DEFAULT_VOICE_ID): Call {
        require(apiKey.isNotBlank()) { "ElevenLabs API Key সেট করা নেই।" }
        require(text.isNotBlank()) { "কণ্ঠে বলার মতো লেখা নেই।" }
        require(voiceId.matches(Regex("[A-Za-z0-9_-]{8,128}"))) { "ElevenLabs Voice ID সঠিক নয়।" }

        val payload = JSONObject()
            .put("text", text)
            .put("model_id", MODEL_ID)
            .put("voice_settings", JSONObject()
                .put("stability", 0.42)
                .put("similarity_boost", 0.78)
                .put("style", 0.25)
                .put("use_speaker_boost", true))
        val request = Request.Builder()
            .url("https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=pcm_24000")
            .header("xi-api-key", apiKey)
            .header("Accept", "application/octet-stream")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return client.newCall(request)
    }

    fun readSynthesisPcm(call: Call): ByteArray {
        call.execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty().take(500)
                throw IllegalStateException("ElevenLabs TTS ব্যর্থ (HTTP ${response.code}): ${detail.ifBlank { response.message }}")
            }
            val bytes = response.body?.bytes() ?: ByteArray(0)
            if (bytes.isEmpty() || bytes.size % 2 != 0) {
                throw IllegalStateException("ElevenLabs থেকে সঠিক PCM অডিও পাওয়া যায়নি।")
            }
            return bytes
        }
    }

    fun synthesize(apiKey: String, text: String, voiceId: String = DEFAULT_VOICE_ID): ByteArray =
        readSynthesisPcm(createSynthesisCall(apiKey, text, voiceId))
}

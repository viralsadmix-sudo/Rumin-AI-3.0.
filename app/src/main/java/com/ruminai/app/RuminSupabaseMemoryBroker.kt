package com.ruminai.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Temporary private cloud-memory transport backed by Supabase Auth + PostgREST.
 * Only the public publishable key is embedded in the app. Every row is protected by
 * authenticated-user RLS and contains a client-side AES-GCM encrypted memory envelope.
 */
internal object RuminSupabaseMemoryBroker {
    private const val TABLE = "rumin_app_memory"
    private const val MAX_RESPONSE_CHARS = 16 * 1024 * 1024

    private data class Session(val accessToken: String, val refreshToken: String, val userId: String)

    private fun baseUrl(): String = BuildConfig.RUMIN_SUPABASE_URL.trim().trimEnd('/')
    private fun publishableKey(): String = BuildConfig.RUMIN_SUPABASE_PUBLISHABLE_KEY.trim()

    fun isConfigured(): Boolean =
        baseUrl().startsWith("https://") && publishableKey().startsWith("sb_publishable_")

    /** Reuse this installation's anonymous identity, or create one on first use. */
    fun enroll(context: Context, deviceId: String): JSONObject {
        require(isConfigured()) { "Supabase Memory URL বা Publishable Key Build-এ কনফিগার করা নেই।" }
        val existing = try { RuminCentralSyncStore.loadSupabaseToken(context) } catch (_: Exception) { null }
        if (!existing.isNullOrBlank()) {
            val session = refreshSession(context, existing)
            return JSONObject().put("ok", true)
                .put("syncToken", session.refreshToken)
                .put("accessToken", session.accessToken)
                .put("userId", session.userId)
                .put("existing", true)
        }

        val response = try {
            JSONObject(request(
                "POST", "/auth/v1/signup",
                body = JSONObject().put("data", JSONObject().put("device_id", deviceId))
            ))
        } catch (error: Exception) {
            val detail = error.message.orEmpty()
            if (detail.contains("anonymous", true) || detail.contains("disabled", true)) {
                throw IllegalStateException(
                    "Supabase Auth-এ Anonymous Sign-Ins চালু নেই। Dashboard → Authentication → Sign In / Providers → Anonymous সক্রিয় করুন।",
                    error
                )
            }
            throw error
        }
        val access = response.optString("access_token")
        val refresh = response.optString("refresh_token")
        val userId = response.optJSONObject("user")?.optString("id").orEmpty()
        require(access.isNotBlank() && refresh.isNotBlank() && userId.isNotBlank()) {
            val detail = response.optString("msg").ifBlank { response.optString("message") }
            if (detail.contains("anonymous", true) || detail.contains("disabled", true)) {
                "Supabase Auth-এ Anonymous Sign-Ins চালু নেই। Auth → Sign In / Providers → Anonymous সক্রিয় করতে হবে।"
            } else "Supabase anonymous session তৈরি হয়নি। " + detail
        }
        return JSONObject().put("ok", true)
            .put("syncToken", refresh)
            .put("accessToken", access)
            .put("userId", userId)
            .put("existing", false)
    }

    fun download(context: Context, refreshToken: String, initialAccessToken: String = ""): JSONObject {
        val session = if (initialAccessToken.isNotBlank()) {
            Session(initialAccessToken, refreshToken, currentUserId(initialAccessToken))
        } else refreshSession(context, refreshToken)
        val path = "/rest/v1/$TABLE?select=envelope&user_id=eq.${session.userId}&limit=1"
        val rows = JSONArray(request("GET", path, accessToken = session.accessToken))
        if (rows.length() == 0) return JSONObject().put("ok", false).put("code", "MEMORY_NOT_FOUND").put("syncToken", session.refreshToken).put("accessToken", session.accessToken)
        val envelope = rows.optJSONObject(0)?.optJSONObject("envelope")
            ?: throw IllegalStateException("Supabase Memory row-এ encrypted envelope পাওয়া যায়নি।")
        return JSONObject().put("ok", true).put("envelope", envelope).put("syncToken", session.refreshToken).put("accessToken", session.accessToken)
    }

    fun upload(
        context: Context,
        refreshToken: String,
        envelope: JSONObject,
        initialAccessToken: String = ""
    ): JSONObject {
        validateEnvelope(envelope)
        val session = if (initialAccessToken.isNotBlank()) {
            Session(initialAccessToken, refreshToken, currentUserId(initialAccessToken))
        } else refreshSession(context, refreshToken)
        val row = JSONObject().put("user_id", session.userId)
            .put("envelope", JSONObject(envelope.toString()))
            .put("updated_at", utcNow())
        val response = request(
            "POST", "/rest/v1/$TABLE?on_conflict=user_id",
            accessToken = session.accessToken,
            body = row,
            prefer = "resolution=merge-duplicates,return=representation"
        )
        require(JSONArray(response).length() == 1) { "Supabase Memory upload response যাচাই করা যায়নি।" }
        return JSONObject().put("ok", true)
    }

    fun revoke(context: Context, refreshToken: String): JSONObject {
        val session = refreshSession(context, refreshToken)
        request("POST", "/auth/v1/logout", accessToken = session.accessToken)
        return JSONObject().put("revoked", true)
    }

    @Synchronized
    private fun refreshSession(context: Context, refreshToken: String): Session {
        val storedToken = try { RuminCentralSyncStore.loadSupabaseToken(context) } catch (_: Exception) { null }
        val currentRefreshToken = storedToken?.takeIf { it.isNotBlank() } ?: refreshToken
        require(currentRefreshToken.isNotBlank()) { "Supabase Memory session পাওয়া যায়নি। আবার Connect করুন।" }
        val response = JSONObject(request(
            "POST", "/auth/v1/token?grant_type=refresh_token",
            body = JSONObject().put("refresh_token", currentRefreshToken)
        ))
        val access = response.optString("access_token")
        val rotatedRefresh = response.optString("refresh_token").ifBlank { refreshToken }
        val userId = response.optJSONObject("user")?.optString("id")
            ?.takeIf { it.isNotBlank() } ?: currentUserId(access)
        require(access.isNotBlank() && userId.isNotBlank()) {
            "Supabase session refresh সফল হলেও user identity পাওয়া যায়নি।"
        }
        if (rotatedRefresh != currentRefreshToken) RuminCentralSyncStore.saveSupabaseToken(context, rotatedRefresh)
        return Session(access, rotatedRefresh, userId)
    }

    private fun currentUserId(accessToken: String): String {
        val user = JSONObject(request("GET", "/auth/v1/user", accessToken = accessToken))
        return user.optString("id").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Supabase Auth user ID পাওয়া যায়নি।")
    }

    private fun validateEnvelope(envelope: JSONObject) {
        require(envelope.optString("format") == "rumin-central-memory-encrypted" &&
            envelope.optInt("version") == 1 && envelope.optJSONObject("wrappedKey") != null) {
            "Rumin encrypted Memory envelope-এর format সঠিক নয়।"
        }
        require(envelope.toString().toByteArray(StandardCharsets.UTF_8).size <= 15 * 1024 * 1024) {
            "Encrypted Memory Supabase-এর নিরাপদ upload সীমার চেয়ে বড়।"
        }
    }

    private fun utcNow(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

    private fun request(
        method: String,
        path: String,
        accessToken: String? = null,
        body: JSONObject? = null,
        prefer: String? = null
    ): String {
        val connection = URL(baseUrl() + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 45_000
            connection.setRequestProperty("apikey", publishableKey())
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "Rumin-AI-Android-Memory")
            if (!accessToken.isNullOrBlank()) connection.setRequestProperty("Authorization", "Bearer $accessToken")
            if (!prefer.isNullOrBlank()) connection.setRequestProperty("Prefer", prefer)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (raw.length > MAX_RESPONSE_CHARS) throw IllegalStateException("Supabase Memory response নির্ধারিত সীমার চেয়ে বড়।")
            if (code !in 200..299) {
                val parsed = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
                val detail = parsed.optString("msg")
                    .ifBlank { parsed.optString("message") }
                    .ifBlank { parsed.optString("error_description") }
                    .ifBlank { parsed.optString("error") }
                throw IllegalStateException("Supabase HTTP $code" + if (detail.isBlank()) "" else ": $detail")
            }
            return raw
        } finally {
            connection.disconnect()
        }
    }
}

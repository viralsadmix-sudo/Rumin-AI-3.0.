package com.ruminai.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Apps Script Web Apps support doGet/doPost only and do not expose arbitrary
 * request headers to server code. Keep all broker operations on POST and put
 * the credential in the JSON body (never in the URL).
 */
internal object RuminCentralMemoryBroker {
    private fun baseUrl(): String = BuildConfig.RUMIN_CENTRAL_BROKER_URL.trim().trimEnd('/')

    fun isConfigured(): Boolean = baseUrl().startsWith("https://")

    fun enroll(googleAccessToken: String, deviceId: String): JSONObject {
        require(isConfigured()) { "Central Drive Broker URL এখনো Build-এ কনফিগার করা হয়নি।" }
        val body = JSONObject()
            .put("googleAccessToken", googleAccessToken)
            .put("deviceId", deviceId)
        val response = request("/v1/devices/enroll", body)
        require(response.optBoolean("ok") && response.optString("syncToken").length >= 32) {
            response.optString("message", "Central Drive enrollment ব্যর্থ।")
        }
        return response
    }

    fun upload(syncToken: String, envelope: JSONObject): JSONObject {
        val body = JSONObject()
            .put("syncToken", syncToken)
            .put("operation", "upload")
            .put("envelope", JSONObject(envelope.toString()))
        return request("/v1/memory", body)
    }

    fun download(syncToken: String): JSONObject =
        request("/v1/memory", JSONObject().put("syncToken", syncToken).put("operation", "download"))

    fun revoke(syncToken: String): JSONObject =
        request("/v1/devices/revoke", JSONObject().put("syncToken", syncToken))

    private fun request(path: String, body: JSONObject): JSONObject {
        val route = URLEncoder.encode(path, "UTF-8")
        val connection = URL(baseUrl() + "?route=" + route).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 15_000
            connection.readTimeout = 60_000
            connection.setRequestProperty("Accept", "application/json")
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            val parsed = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            if (code !in 200..299) {
                val message = parsed.optString("message").ifBlank { "Central Drive Broker HTTP $code" }
                throw IllegalStateException(message)
            }
            return parsed
        } finally {
            connection.disconnect()
        }
    }
}

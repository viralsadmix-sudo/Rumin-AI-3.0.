package com.ruminai.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

internal object RuminCentralMemoryBroker {
    private fun baseUrl(): String = BuildConfig.RUMIN_CENTRAL_BROKER_URL.trim().trimEnd('/')

    fun isConfigured(): Boolean = baseUrl().startsWith("https://")

    fun enroll(googleAccessToken: String, deviceId: String): JSONObject {
        require(isConfigured()) { "Central Drive Broker URL এখনো Build-এ কনফিগার করা হয়নি।" }
        val body = JSONObject().put("deviceId", deviceId)
        val response = request("POST", "/v1/devices/enroll", googleAccessToken, body)
        require(response.optBoolean("ok") && response.optString("syncToken").length >= 32) {
            response.optString("message", "Central Drive enrollment ব্যর্থ।")
        }
        return response
    }

    fun upload(syncToken: String, envelope: JSONObject): JSONObject =
        request("PUT", "/v1/memory", syncToken, envelope)

    fun download(syncToken: String): JSONObject =
        request("GET", "/v1/memory", syncToken, null)

    fun revoke(syncToken: String): JSONObject =
        request("POST", "/v1/devices/revoke", syncToken, JSONObject())

    private fun request(method: String, path: String, token: String, body: JSONObject?): JSONObject {
        val connection = URL(baseUrl() + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            val parsed = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
            if (code !in 200..299) {
                val message = parsed.optString("message").ifBlank { "Central Drive Broker HTTP $code" }
                throw IllegalStateException(message)
            }
            return parsed
        } finally { connection.disconnect() }
    }
}

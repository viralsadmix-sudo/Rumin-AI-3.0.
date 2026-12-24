package com.ruminai.app

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.BadPaddingException
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** User-owned Google Drive backup; data is encrypted locally before upload. */
internal object DriveBackupManager {
    private const val FOLDER_NAME = "Rumin AI Backups"
    private const val FOLDER_MIME = "application/vnd.google-apps.folder"
    private const val BACKUP_PREFIX = "Rumin-AI-backup-"
    private const val PBKDF2_ITERATIONS = 210_000

    fun upload(accessToken: String, plainJson: String, passphrase: String): String {
        require(passphrase.length >= 10) { "Backup password কমপক্ষে ১০ অক্ষরের হতে হবে।" }
        val folderId = findOrCreateFolder(accessToken)
        val encrypted = encrypt(plainJson, passphrase)
        val fileName = BACKUP_PREFIX + System.currentTimeMillis() + ".json.enc"
        val metadata = JSONObject().put("name", fileName)
            .put("mimeType", "application/octet-stream")
            .put("parents", JSONArray().put(folderId))
        val boundary = "rumin_${System.currentTimeMillis()}_${SecureRandom().nextInt(999999)}"
        val body = buildMultipart(boundary, metadata.toString(), encrypted)
        val response = request("POST",
            "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id%2Cname",
            accessToken, "multipart/related; boundary=$boundary", body)
        return JSONObject(response).optString("name", fileName)
    }

    fun restore(accessToken: String, passphrase: String): String {
        require(passphrase.length >= 10) { "Backup password কমপক্ষে ১০ অক্ষরের হতে হবে।" }
        val folderId = findFolder(accessToken)
            ?: throw IllegalStateException("Google Drive-এ Rumin AI Backups ফোল্ডার পাওয়া যায়নি।")
        val q = "'$folderId' in parents and trashed=false and name contains '$BACKUP_PREFIX'"
        val url = "https://www.googleapis.com/drive/v3/files?q=" + enc(q) +
            "&orderBy=modifiedTime%20desc&pageSize=25&fields=files(id%2Cname%2CmodifiedTime)"
        val files = JSONObject(request("GET", url, accessToken)).optJSONArray("files") ?: JSONArray()
        if (files.length() == 0) throw IllegalStateException("Drive-এ কোনো Rumin backup নেই।")

        // A user may have backups created with different passwords. Never assume the newest
        // file is the one whose password they entered; try recent backups without modifying them.
        var lastPasswordError: IllegalArgumentException? = null
        for (index in 0 until files.length()) {
            val fileId = files.getJSONObject(index).getString("id")
            val encrypted = request("GET", "https://www.googleapis.com/drive/v3/files/$fileId?alt=media", accessToken)
            try {
                return decrypt(encrypted, passphrase)
            } catch (error: IllegalArgumentException) {
                lastPasswordError = error
            }
        }
        throw IllegalArgumentException(
            "Drive-এর সর্বশেষ ${files.length()}টি Rumin Backup-এর কোনোটিই এই Password দিয়ে খোলা যায়নি। Backup করার সময়কার Password হুবহু দিন। কোনো Backup মুছে ফেলা হয়নি।",
            lastPasswordError
        )
    }

    private fun findOrCreateFolder(token: String): String {
        findFolder(token)?.let { return it }
        val metadata = JSONObject().put("name", FOLDER_NAME).put("mimeType", FOLDER_MIME)
        val created = JSONObject(request("POST",
            "https://www.googleapis.com/drive/v3/files?fields=id%2Cname", token,
            "application/json; charset=utf-8", metadata.toString().toByteArray(StandardCharsets.UTF_8)))
        return created.getString("id")
    }

    private fun findFolder(token: String): String? {
        val q = "name='$FOLDER_NAME' and mimeType='$FOLDER_MIME' and trashed=false"
        val url = "https://www.googleapis.com/drive/v3/files?q=" + enc(q) + "&pageSize=10&fields=files(id%2Cname)"
        val files = JSONObject(request("GET", url, token)).optJSONArray("files") ?: return null
        return if (files.length() > 0) files.getJSONObject(0).optString("id").takeIf { it.isNotBlank() } else null
    }

    private fun encrypt(plain: String, passphrase: String): String {
        val random = SecureRandom()
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(passphrase, salt), GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return JSONObject().put("format", "rumin-drive-backup-encrypted").put("version", 1)
            .put("kdf", "PBKDF2WithHmacSHA256").put("iterations", PBKDF2_ITERATIONS)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP)).toString()
    }

    private fun decrypt(raw: String, passphrase: String): String {
        val envelope = JSONObject(raw)
        require(envelope.optString("format") == "rumin-drive-backup-encrypted" && envelope.optInt("version") == 1) {
            "এই Drive ফাইলটি Rumin-এর সমর্থিত backup নয়।"
        }
        val salt = Base64.decode(envelope.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
        val ciphertext = Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)
        val iterations = envelope.optInt("iterations", PBKDF2_ITERATIONS)
        require(iterations in 100_000..1_000_000) { "Backup encryption setting অগ্রহণযোগ্য।" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(passphrase, salt, iterations), GCMParameterSpec(128, iv))
        return try {
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        } catch (_: BadPaddingException) {
            throw IllegalArgumentException("এই Backup-এর Memory Password মিলছে না, অথবা encrypted Backup ক্ষতিগ্রস্ত। পাসওয়ার্ডের বড়/ছোট অক্ষর ও স্পেস হুবহু মিলিয়ে আবার চেষ্টা করুন।")
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int = PBKDF2_ITERATIONS): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally { spec.clearPassword() }
    }

    private fun buildMultipart(boundary: String, metadata: String, encrypted: String): ByteArray {
        val head = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$metadata\r\n" +
            "--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n"
        return head.toByteArray(StandardCharsets.UTF_8) + encrypted.toByteArray(StandardCharsets.UTF_8) +
            "\r\n--$boundary--".toByteArray(StandardCharsets.UTF_8)
    }

    private fun request(method: String, url: String, token: String, contentType: String? = null, body: ByteArray? = null): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/json")
            if (contentType != null) connection.setRequestProperty("Content-Type", contentType)
            if (body != null) {
                connection.doOutput = true
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val detail = try { JSONObject(text).optJSONObject("error")?.optString("message").orEmpty() } catch (_: Exception) { "" }
                throw IllegalStateException("Google Drive API HTTP $code" + if (detail.isBlank()) "" else ": $detail")
            }
            return text
        } finally { connection.disconnect() }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}

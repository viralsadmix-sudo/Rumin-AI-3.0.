package com.ruminai.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Device-local API key storage encrypted with a non-exportable Android Keystore AES key. */
internal object SecureApiKeyStore {
    private const val PREFS = "rumin_secure_api_keys"
    private const val KEY_ALIAS = "rumin_api_key_aes_gcm_v1"
    private const val IV_LENGTH = 12
    private val allowedKeys = setOf(
        "rumin_gemini_key",
        "rumin_grok_key",
        "rumin_openai_key",
        "rumin_muse_key",
        "rumin_groqcloud_key",
        "rumin_elevenlabs_key",
        "rumin_phone_pending_events"
    )

    fun isAllowed(name: String): Boolean = name in allowedKeys

    fun get(context: Context, name: String): String {
        if (!isAllowed(name)) return ""
        return try {
            val encoded = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(name, null)
                ?: return ""
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            if (payload.size <= IV_LENGTH) return ""
            val iv = payload.copyOfRange(0, IV_LENGTH)
            val ciphertext = payload.copyOfRange(IV_LENGTH, payload.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun put(context: Context, name: String, value: String): Boolean {
        if (!isAllowed(name)) return false
        return try {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (value.isBlank()) {
                prefs.edit().remove(name).commit()
            } else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                val iv = cipher.iv
                if (iv.size != IV_LENGTH) return false
                val ciphertext = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
                val payload = iv + ciphertext
                prefs.edit().putString(name, Base64.encodeToString(payload, Base64.NO_WRAP)).commit()
            }
        } catch (_: Exception) {
            false
        }
    }

    fun clear(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}

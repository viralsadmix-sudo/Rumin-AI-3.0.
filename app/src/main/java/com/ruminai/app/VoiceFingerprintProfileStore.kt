package com.ruminai.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted storage for a future on-device speaker embedding.
 *
 * Raw enrollment audio is deliberately not persisted by this class. Only a
 * bounded float embedding is encrypted with an AES-GCM key held by Android
 * Keystore. This class does not perform speaker recognition by itself.
 */
internal object VoiceFingerprintProfileStore {
    private const val PREFS = "rumin_voice_fingerprint_profile"
    private const val CIPHERTEXT = "embedding_ciphertext"
    private const val IV = "embedding_iv"
    private const val DIMENSIONS = "embedding_dimensions"
    private const val CREATED_AT = "created_at"
    private const val KEY_ALIAS = "rumin_voice_fingerprint_profile_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val MIN_DIMENSIONS = 32
    private const val MAX_DIMENSIONS = 4096
    private val AAD = "RuminAI:VoiceFingerprint:Embedding:v1".toByteArray(Charsets.UTF_8)

    @Synchronized
    fun saveEmbedding(context: Context, embedding: FloatArray): Boolean {
        if (!isValidEmbedding(embedding)) return false
        return try {
            val plain = ByteBuffer.allocate(4 + embedding.size * 4)
                .order(ByteOrder.BIG_ENDIAN)
                .putInt(embedding.size)
                .apply { embedding.forEach { putFloat(it) } }
                .array()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            cipher.updateAAD(AAD)
            val encrypted = cipher.doFinal(plain)
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(CIPHERTEXT, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
                .putInt(DIMENSIONS, embedding.size)
                .putLong(CREATED_AT, System.currentTimeMillis())
                .commit()
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    fun loadEmbedding(context: Context): FloatArray? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encoded = prefs.getString(CIPHERTEXT, null) ?: return null
        val encodedIv = prefs.getString(IV, null) ?: return null
        val expectedDimensions = prefs.getInt(DIMENSIONS, 0)
        if (expectedDimensions !in MIN_DIMENSIONS..MAX_DIMENSIONS) return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(TAG_BITS, Base64.decode(encodedIv, Base64.NO_WRAP))
            )
            cipher.updateAAD(AAD)
            val plain = cipher.doFinal(Base64.decode(encoded, Base64.NO_WRAP))
            val buffer = ByteBuffer.wrap(plain).order(ByteOrder.BIG_ENDIAN)
            val dimensions = buffer.int
            if (dimensions != expectedDimensions || dimensions !in MIN_DIMENSIONS..MAX_DIMENSIONS ||
                plain.size != 4 + dimensions * 4) return null
            FloatArray(dimensions) { buffer.float }.takeIf(::isValidEmbedding)
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun hasEmbedding(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return !prefs.getString(CIPHERTEXT, null).isNullOrBlank() &&
            !prefs.getString(IV, null).isNullOrBlank()
    }

    @Synchronized
    fun clear(context: Context): Boolean {
        val cleared = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        return try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
            cleared
        } catch (_: Exception) {
            false
        }
    }

    private fun isValidEmbedding(values: FloatArray): Boolean =
        values.size in MIN_DIMENSIONS..MAX_DIMENSIONS &&
            values.all { it.isFinite() } &&
            values.any { it != 0f }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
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

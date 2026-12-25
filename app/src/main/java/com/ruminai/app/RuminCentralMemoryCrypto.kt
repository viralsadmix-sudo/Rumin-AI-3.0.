package com.ruminai.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.BadPaddingException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts the local sync token/cache with Android Keystore and the cloud archive with
 * a random AES-256 data key wrapped by a user passphrase. The passphrase is never saved.
 */
internal object RuminCentralMemoryCrypto {
    private const val PREFS = "rumin_central_memory_crypto_v1"
    private const val LOCAL_DATA_KEY = "local_data_key"
    private const val REMOTE_WRAPPED_KEY = "remote_wrapped_key"
    private const val KEY_ALIAS = "rumin_central_memory_keystore_v1"
    private const val ITERATIONS = 210_000
    private val aadLocal = "rumin-central-local-v1".toByteArray(StandardCharsets.UTF_8)
    private val aadCloud = "rumin-central-memory-v1".toByteArray(StandardCharsets.UTF_8)

    /** First use creates a data key; later uses unlock it with the passphrase. */
    @Synchronized
    fun initializeOrUnlock(context: Context, passphrase: String, remoteWrappedKey: JSONObject? = null): Boolean {
        require(passphrase.length >= 10) { "Memory password কমপক্ষে ১০ অক্ষরের হতে হবে।" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val wrapped = remoteWrappedKey ?: prefs.getString(REMOTE_WRAPPED_KEY, null)?.let { JSONObject(it) }
        val dataKey = if (wrapped != null) {
            unwrapDataKey(wrapped, passphrase)
        } else {
            ByteArray(32).also(SecureRandom()::nextBytes).also { key ->
                prefs.edit().putString(REMOTE_WRAPPED_KEY, wrapDataKey(key, passphrase).toString()).commit()
            }
        }
        saveLocalDataKey(context, dataKey)
        if (remoteWrappedKey != null) prefs.edit().putString(REMOTE_WRAPPED_KEY, remoteWrappedKey.toString()).commit()
        return true
    }

    /**
     * Supabase has confirmed that this installation has no remote row yet.
     * Reuse a cached recovery key only when this password unlocks it; otherwise
     * create a fresh key for the new Supabase archive. This method must never be
     * used when a remote envelope exists, because that archive must remain protected
     * by its original recovery password.
     */
    @Synchronized
    fun initializeForEmptySupabase(context: Context, passphrase: String): Boolean {
        require(passphrase.length >= 10) { "Memory password কমপক্ষে ১০ অক্ষরের হতে হবে।" }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val cachedWrapped = prefs.getString(REMOTE_WRAPPED_KEY, null)
        val unlockedCachedKey = cachedWrapped?.let { encoded ->
            try {
                unwrapDataKey(JSONObject(encoded), passphrase)
            } catch (_: Exception) {
                null
            }
        }
        val dataKey = unlockedCachedKey ?: ByteArray(32).also(SecureRandom()::nextBytes)
        val wrapped = if (unlockedCachedKey != null) {
            JSONObject(cachedWrapped!!)
        } else {
            wrapDataKey(dataKey, passphrase)
        }
        saveLocalDataKey(context, dataKey)
        prefs.edit().putString(REMOTE_WRAPPED_KEY, wrapped.toString()).commit()
        return true
    }

    @Synchronized
    fun encryptSnapshot(context: Context, plaintextJson: String): JSONObject {
        val dataKey = loadLocalDataKey(context) ?: throw IllegalStateException("Central Memory Password দিয়ে একবার Sync চালু করুন।")
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(dataKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aadCloud)
        val encrypted = cipher.doFinal(plaintextJson.toByteArray(StandardCharsets.UTF_8))
        val wrapped = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(REMOTE_WRAPPED_KEY, null)
            ?: throw IllegalStateException("Memory recovery key পাওয়া যায়নি।")
        return JSONObject()
            .put("format", "rumin-central-memory-encrypted")
            .put("version", 1)
            .put("wrappedKey", JSONObject(wrapped))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
    }

    @Synchronized
    fun decryptSnapshot(context: Context, envelope: JSONObject, passphrase: String): String {
        require(envelope.optString("format") == "rumin-central-memory-encrypted" && envelope.optInt("version") == 1) {
            "Central Memory backup format সঠিক নয়।"
        }
        val wrapped = envelope.getJSONObject("wrappedKey")
        val dataKey = unwrapDataKey(wrapped, passphrase)
        val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
        val encrypted = Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)
        require(iv.size == 12 && encrypted.size >= 16 && encrypted.size <= 10 * 1024 * 1024) {
            "Central Memory encrypted data-এর আকার সঠিক নয়।"
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dataKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aadCloud)
        val plaintext = try {
            cipher.doFinal(encrypted)
        } catch (_: BadPaddingException) {
            throw IllegalStateException("Central Memory-এর encrypted snapshot যাচাই করা যায়নি। Password ঠিক হলেও archive-এর key বা data ভিন্ন/ক্ষতিগ্রস্ত হতে পারে।")
        }
        saveLocalDataKey(context, dataKey)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(REMOTE_WRAPPED_KEY, wrapped.toString()).commit()
        return String(plaintext, StandardCharsets.UTF_8)
    }

    @Synchronized
    fun sealLocal(context: Context, plaintext: ByteArray, purpose: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKeystoreKey())
        cipher.updateAAD("$purpose-v1".toByteArray(StandardCharsets.UTF_8))
        val ciphertext = cipher.doFinal(plaintext)
        return JSONObject()
            .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(ciphertext, Base64.NO_WRAP)).toString()
    }

    @Synchronized
    fun openLocal(context: Context, sealed: String, purpose: String): ByteArray {
        val envelope = JSONObject(sealed)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKeystoreKey(),
            GCMParameterSpec(128, Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)))
        cipher.updateAAD("$purpose-v1".toByteArray(StandardCharsets.UTF_8))
        return try {
            cipher.doFinal(Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP))
        } catch (_: BadPaddingException) {
            throw IllegalStateException("এই ডিভাইসের Android Keystore দিয়ে Memory key খোলা যাচ্ছে না। Drive Memory Password দিয়ে Central Sync আবার Unlock করুন; Drive Backup মুছবেন না।")
        }
    }

    private fun saveLocalDataKey(context: Context, key: ByteArray) {
        val sealed = sealLocal(context, key, "data-key")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(LOCAL_DATA_KEY, sealed).commit()
    }

    private fun loadLocalDataKey(context: Context): ByteArray? {
        val sealed = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(LOCAL_DATA_KEY, null) ?: return null
        return openLocal(context, sealed, "data-key")
    }

    private fun wrapDataKey(dataKey: ByteArray, passphrase: String): JSONObject {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, derivePassphraseKey(passphrase, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(aadCloud)
        return JSONObject()
            .put("kdf", "PBKDF2WithHmacSHA256")
            .put("iterations", ITERATIONS)
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(cipher.doFinal(dataKey), Base64.NO_WRAP))
    }

    private fun unwrapDataKey(wrapped: JSONObject, passphrase: String): ByteArray {
        require(wrapped.optString("kdf") == "PBKDF2WithHmacSHA256") { "Memory recovery key format সমর্থিত নয়।" }
        val iterations = wrapped.optInt("iterations", -1)
        require(iterations in 100_000..1_000_000) { "Memory recovery key-এর নিরাপত্তা সেটিং সঠিক নয়।" }
        val salt = Base64.decode(wrapped.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(wrapped.getString("iv"), Base64.NO_WRAP)
        val ciphertext = Base64.decode(wrapped.getString("ciphertext"), Base64.NO_WRAP)
        require(salt.size == 16 && iv.size == 12 && ciphertext.size == 48) { "Memory recovery key নষ্ট বা অসম্পূর্ণ।" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, derivePassphraseKey(passphrase, salt, iterations), GCMParameterSpec(128, iv))
        cipher.updateAAD(aadCloud)
        return try {
            cipher.doFinal(ciphertext)
        } catch (_: BadPaddingException) {
            throw IllegalArgumentException("Central Memory Password এই recovery key-এর সঙ্গে মিলছে না, অথবা recovery key ক্ষতিগ্রস্ত।")
        }
    }

    /** Decrypts another device snapshot after this installation has unlocked the shared data key. */
    @Synchronized
    fun decryptSnapshotWithLocalKey(context: Context, envelope: JSONObject): String {
        require(envelope.optString("format") == "rumin-central-memory-encrypted" && envelope.optInt("version") == 1) {
            "Central Memory backup format সঠিক নয়।"
        }
        val dataKey = loadLocalDataKey(context)
            ?: throw IllegalStateException("Central Memory Password দিয়ে আগে এই ডিভাইসটি unlock করুন।")
        val iv = Base64.decode(envelope.getString("iv"), Base64.NO_WRAP)
        val encrypted = Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)
        require(iv.size == 12 && encrypted.size >= 16 && encrypted.size <= 10 * 1024 * 1024) {
            "Central Memory encrypted data-এর আকার সঠিক নয়।"
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dataKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aadCloud)
        return try {
            String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
        } catch (_: BadPaddingException) {
            throw IllegalStateException("এই ডিভাইসের Central Memory key দিয়ে অন্য ডিভাইসের Backup খোলা যাচ্ছে না। একই Central Memory Password দিয়ে পুনরায় Unlock/Sync করুন; archive মুছবেন না।")
        }
    }

    private fun derivePassphraseKey(passphrase: String, salt: ByteArray, iterations: Int = ITERATIONS): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally { spec.clearPassword() }
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build())
        return generator.generateKey()
    }
}

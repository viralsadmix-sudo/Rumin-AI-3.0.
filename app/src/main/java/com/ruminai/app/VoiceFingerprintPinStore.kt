package com.ruminai.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * PIN gate for Voice Fingerprint enrollment/settings.
 * The PIN is never stored: only a keyed HMAC is persisted. The HMAC key is
 * non-exportable and held by Android Keystore.
 */
internal object VoiceFingerprintPinStore {
    private const val PREFS = "rumin_voice_fingerprint_security"
    private const val PIN_DIGEST = "pin_hmac"
    private const val FAILURES = "failed_attempts"
    private const val LOCK_UNTIL = "lock_until"
    private const val KEY_ALIAS = "rumin_voice_fingerprint_pin_hmac_v1"
    private const val MAX_FAILURES = 5
    private const val LOCK_MILLIS = 30_000L

    fun hasPin(context: Context): Boolean =
        !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(PIN_DIGEST, null).isNullOrBlank()

    fun createPin(context: Context, pin: String): Boolean {
        if (!isValidPin(pin) || hasPin(context)) return false
        return try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PIN_DIGEST, digest(pin))
                .remove(FAILURES)
                .remove(LOCK_UNTIL)
                .commit()
        } catch (_: Exception) { false }
    }

    fun verifyPin(context: Context, pin: String): Boolean {
        if (!isValidPin(pin)) return false
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (prefs.getLong(LOCK_UNTIL, 0L) > now) return false
        val expected = prefs.getString(PIN_DIGEST, null) ?: return false
        val actual = try { digest(pin) } catch (_: Exception) { return false }
        val matches = try {
            MessageDigest.isEqual(
                Base64.decode(expected, Base64.NO_WRAP),
                Base64.decode(actual, Base64.NO_WRAP)
            )
        } catch (_: Exception) { false }

        if (matches) {
            prefs.edit().remove(FAILURES).remove(LOCK_UNTIL).commit()
            return true
        }
        val failures = prefs.getInt(FAILURES, 0) + 1
        val edit = prefs.edit().putInt(FAILURES, failures)
        if (failures >= MAX_FAILURES) edit.putLong(LOCK_UNTIL, now + LOCK_MILLIS).putInt(FAILURES, 0)
        edit.commit()
        return false
    }

    fun changePin(context: Context, oldPin: String, newPin: String): Boolean {
        if (!verifyPin(context, oldPin) || !isValidPin(newPin)) return false
        return try {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PIN_DIGEST, digest(newPin))
                .remove(FAILURES)
                .remove(LOCK_UNTIL)
                .commit()
        } catch (_: Exception) { false }
    }

    private fun isValidPin(pin: String): Boolean = pin.length in 6..12 && pin.all { it in '0'..'9' }

    private fun digest(pin: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(getOrCreateKey())
        val bytes = ("RuminAI:VoiceFingerprint:PIN:v1:" + pin).toByteArray(StandardCharsets.UTF_8)
        return Base64.encodeToString(mac.doFinal(bytes), Base64.NO_WRAP)
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
        )
        return generator.generateKey()
    }
}

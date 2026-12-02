package com.ruminai.app.safety

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens the system dialer or message composer only.
 * This class never places a call or sends an SMS itself.
 */
class SafeCommunicationDispatcher(private val context: Context) {

    private fun normalizePhoneNumber(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed.length > 40) return null
        val cleaned = trimmed.filter { it.isDigit() || it == '+' }
        if (cleaned.isBlank() || cleaned.count { it == '+' } > 1 ||
            (cleaned.contains('+') && !cleaned.startsWith('+')) ||
            cleaned.count { it.isDigit() } < 3
        ) return null
        return cleaned
    }

    fun openDialerSafely(phoneNumber: String): Boolean {
        val number = normalizePhoneNumber(phoneNumber) ?: return false
        return try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun prepareSmsSafely(recipientNumber: String, messageBody: String): Boolean {
        val number = normalizePhoneNumber(recipientNumber) ?: return false
        if (messageBody.length > 5000) return false
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
                .putExtra("sms_body", messageBody)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}

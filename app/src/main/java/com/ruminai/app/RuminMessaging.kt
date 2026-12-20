package com.ruminai.app

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.telephony.SmsManager
import java.util.concurrent.atomic.AtomicInteger

data class RuminContactMatch(val name: String, val number: String)

object RuminMessaging {
    private val nextSmsRequestCode = AtomicInteger(1)

    private fun digits(value: String): String = value.filter { it.isDigit() }

    fun resolveRecipient(context: Context, input: String): List<RuminContactMatch> {
        val query = input.trim()
        if (query.isBlank()) return emptyList()
        val directDigits = digits(query)
        if (directDigits.length >= 7) {
            val normalized = when {
                query.trim().startsWith("+") -> "+$directDigits"
                directDigits.startsWith("880") -> "+$directDigits"
                directDigits.startsWith("0") -> directDigits
                directDigits.length == 10 -> "0$directDigits"
                else -> directDigits
            }
            return listOf(RuminContactMatch(query, normalized))
        }
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.READ_CONTACTS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED) return emptyList()

        val uri = Uri.withAppendedPath(
            ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI,
            Uri.encode(query)
        )
        val found = linkedMapOf<String, RuminContactMatch>()
        context.contentResolver.query(
            uri,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null, null,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
        )?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && found.size < 30) {
                val name = if (nameIndex >= 0) cursor.getString(nameIndex).orEmpty() else ""
                val number = if (numberIndex >= 0) cursor.getString(numberIndex).orEmpty() else ""
                if (name.isNotBlank() && number.isNotBlank()) {
                    val key = digits(number)
                    if (key.length >= 7) found.putIfAbsent(key, RuminContactMatch(name, number))
                }
            }
        }
        return found.values.toList()
    }

    fun whatsappNumberForLink(raw: String): String? {
        val value = raw.trim()
        if (value.isBlank()) return null
        val digits = value.filter { it.isDigit() }
        if (digits.length !in 8..17) return null
        val international = when {
            value.startsWith("+") -> digits
            value.startsWith("00") -> digits.drop(2)
            digits.startsWith("880") -> digits
            digits.startsWith("0") -> "88$digits"
            digits.length == 10 -> "880$digits"
            else -> digits
        }
        return international.takeIf { it.length in 8..15 }
    }

    /**
     * Wait for Android's per-part SENT broadcast before reporting success.
     * This confirms network hand-off, not delivery to the recipient.
     */
    fun sendSmsAsync(
        context: Context,
        phone: String,
        message: String,
        onResult: (Boolean, String) -> Unit
    ) {
        require(phone.isNotBlank()) { "প্রাপকের নম্বর ফাঁকা।" }
        require(message.isNotBlank() && message.length <= 4000) { "SMS বার্তার দৈর্ঘ্য গ্রহণযোগ্য নয়।" }
        require(androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.SEND_SMS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED) { "SMS পাঠানোর অনুমতি নেই।" }

        val appContext = context.applicationContext
        val manager = if (Build.VERSION.SDK_INT >= 31) {
            appContext.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        } ?: error("ফোনের SMS সেবা পাওয়া যায়নি।")
        val parts = manager.divideMessage(message)
        val partCount = parts.size.coerceAtLeast(1)
        val operation = nextSmsRequestCode.getAndIncrement()
        val action = "\${appContext.packageName}.SMS_SENT.\${operation}"
        val filter = IntentFilter(action)
        val handler = Handler(Looper.getMainLooper())
        var remaining = partCount
        var failedPart: Int? = null
        var finished = false
        lateinit var receiver: BroadcastReceiver
        lateinit var timeoutRunnable: Runnable

        fun finish(ok: Boolean, result: String) {
            if (finished) return
            finished = true
            handler.removeCallbacks(timeoutRunnable)
            try { appContext.unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {}
            onResult(ok, result)
        }

        receiver = object : BroadcastReceiver() {
            override fun onReceive(receiveContext: Context?, intent: Intent?) {
                if (finished || intent?.action != action) return
                if (resultCode != Activity.RESULT_OK && failedPart == null) failedPart = resultCode
                remaining--
                if (remaining <= 0) {
                    val errorCode = failedPart
                    if (errorCode == null) {
                        finish(true, "Android SMS নেটওয়ার্কে পাঠানোর জন্য গ্রহণ করেছে। প্রাপকের কাছে পৌঁছানো নিশ্চিত নয়।")
                    } else {
                        val reason = when (errorCode) {
                            SmsManager.RESULT_ERROR_RADIO_OFF -> "মোবাইল রেডিও বন্ধ।"
                            SmsManager.RESULT_ERROR_NO_SERVICE -> "মোবাইল নেটওয়ার্ক সেবা পাওয়া যাচ্ছে না।"
                            SmsManager.RESULT_ERROR_NULL_PDU -> "SMS ডেটা তৈরি করা যায়নি।"
                            SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "SMS পাঠানোর সীমা অতিক্রম হয়েছে।"
                            else -> "অপারেটর/মডেম SMS পাঠানো গ্রহণ করেনি (কোড \${errorCode})।"
                        }
                        finish(false, "SMS পাঠানো ব্যর্থ: \${reason}")
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= 33) {
            appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            appContext.registerReceiver(receiver, filter)
        }

        timeoutRunnable = Runnable {
            if (!finished) finish(false, "SMS পাঠানোর ফলাফল ১২০ সেকেন্ডে পাওয়া যায়নি; পাঠানো নিশ্চিত নয়।")
        }
        handler.postDelayed(timeoutRunnable, 120_000L)

        try {
            val sentIntents = ArrayList<PendingIntent>(partCount)
            repeat(partCount) {
                val requestCode = nextSmsRequestCode.getAndIncrement() and 0x7fffffff
                sentIntents.add(PendingIntent.getBroadcast(
                    appContext,
                    requestCode,
                    Intent(action).setPackage(appContext.packageName),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                ))
            }
            if (parts.size <= 1) {
                manager.sendTextMessage(phone, null, message, sentIntents.first(), null)
            } else {
                manager.sendMultipartTextMessage(phone, null, parts, sentIntents, null)
            }
        } catch (error: Exception) {
            finish(false, "SMS পাঠানোর অনুরোধ ব্যর্থ: \${error.message ?: "অজানা সমস্যা"}")
        }
    }

    /** Legacy synchronous helper retained for callers that only need queue acceptance. */
    fun sendSms(context: Context, phone: String, message: String): String {
        require(phone.isNotBlank()) { "প্রাপকের নম্বর ফাঁকা।" }
        require(message.isNotBlank() && message.length <= 4000) { "SMS বার্তার দৈর্ঘ্য গ্রহণযোগ্য নয়।" }
        require(androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.SEND_SMS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED) { "SMS পাঠানোর অনুমতি নেই।" }
        val manager = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        } ?: error("ফোনের SMS সেবা পাওয়া যায়নি।")
        val parts = manager.divideMessage(message)
        if (parts.size <= 1) manager.sendTextMessage(phone, null, message, null, null)
        else manager.sendMultipartTextMessage(phone, null, parts, null, null)
        return "Android SMS সিস্টেম বার্তাটি পাঠানোর জন্য গ্রহণ করেছে। অপারেটর ডেলিভারি নিশ্চিত না করা পর্যন্ত প্রাপকের কাছে পৌঁছেছে বলা যাবে না।"
    }
}

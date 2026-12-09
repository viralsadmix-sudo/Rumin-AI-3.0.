package com.ruminai.app

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.SmsManager

data class RuminContactMatch(val name: String, val number: String)

object RuminMessaging {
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

    fun sendSms(context: Context, phone: String, message: String): String {
        require(phone.isNotBlank()) { "প্রাপকের নম্বর ফাঁকা।" }
        require(message.isNotBlank() && message.length <= 4000) { "SMS বার্তার দৈর্ঘ্য গ্রহণযোগ্য নয়।" }
        require(androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.SEND_SMS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED) { "SMS পাঠানোর অনুমতি নেই।" }
        val manager = if (android.os.Build.VERSION.SDK_INT >= 31) {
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

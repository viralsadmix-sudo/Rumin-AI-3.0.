package com.ruminai.app

import org.json.JSONObject

/**
 * Privacy-preserving screen reader facade.
 *
 * Uses Rumin's existing Accessibility tree and on-device Latin/Bengali OCR.
 * Screen pixels and recognized screen text are not uploaded to a third-party
 * vision endpoint by this class. Sensitive editable fields are redacted by
 * AccessibilitySnapshotCollector before data is exposed to the agent.
 */
internal object ScreenReader {
    data class ScreenItem(
        val text: String,
        val kind: String,
        val clickable: Boolean,
        val left: Int = 0,
        val top: Int = 0,
        val right: Int = 0,
        val bottom: Int = 0
    )

    data class ScreenSnapshot(
        val packageName: String,
        val appName: String,
        val items: List<ScreenItem>,
        val capturedAt: Long
    ) {
        fun toSpeech(maxItems: Int = 8): String {
            if (items.isEmpty()) return "এই স্ক্রিনে পড়ার মতো কোনো লেখা পাচ্ছি না।"
            val result = StringBuilder(
                if (appName.isBlank()) "এখন একটি অ্যাপ খোলা আছে। "
                else "এখন $appName খোলা আছে। "
            )
            val texts = items.filter { it.kind == "লেখা" }.take(maxItems)
            val buttons = items.filter { it.kind == "বাটন" }.take(5)
            val fields = items.filter { it.kind == "লেখার ঘর" }.take(3)
            if (texts.isNotEmpty()) result.append("এখানে লেখা আছে: ")
                .append(texts.joinToString("। ") { it.text.take(100) }).append("। ")
            if (fields.isNotEmpty()) result.append("লেখার ঘর আছে: ")
                .append(fields.joinToString(", ") { it.text.take(40) }).append("। ")
            if (buttons.isNotEmpty()) result.append("বাটন আছে: ")
                .append(buttons.joinToString(", ") { it.text.take(25) }).append("।")
            return result.toString().trim()
        }

        fun toPromptText(maxItems: Int = 60): String = buildString {
            append("অ্যাপ: $appName ($packageName)\n")
            items.take(maxItems).forEach {
                append("[${it.kind}${if (it.clickable) ", ট্যাপযোগ্য" else ""}] ${it.text.take(150)}\n")
            }
        }
    }

    fun describeCurrentScreen(onResult: (String) -> Unit) {
        RuminAccessibilityService.inspectSmart { result ->
            val snapshot = fromNativeResult(result)
            onResult(snapshot?.toSpeech() ?: result.optString(
                "message", "স্ক্রিন পড়তে পারছি না। Accessibility চালু আছে কি না পরীক্ষা করুন।"
            ))
        }
    }

    fun captureCurrentScreen(onResult: (ScreenSnapshot?) -> Unit) {
        RuminAccessibilityService.inspectSmart { onResult(fromNativeResult(it)) }
    }

    private fun fromNativeResult(result: JSONObject): ScreenSnapshot? {
        if (!result.optBoolean("ok")) return null
        val rows = result.optJSONArray("elements") ?: return null
        val items = ArrayList<ScreenItem>(rows.length())
        for (index in 0 until rows.length()) {
            val node = rows.optJSONObject(index) ?: continue
            if (node.optBoolean("sensitive")) continue
            val text = listOf(node.optString("text"), node.optString("description"))
                .firstOrNull { it.isNotBlank() }.orEmpty()
            if (text.isBlank()) continue
            val className = node.optString("className")
            val kind = when {
                node.optBoolean("editable") -> "লেখার ঘর"
                className.contains("Button", true) || node.optBoolean("clickable") -> "বাটন"
                else -> "লেখা"
            }
            items += ScreenItem(
                text = text,
                kind = kind,
                clickable = node.optBoolean("clickable"),
                left = node.optInt("left"),
                top = node.optInt("top"),
                right = node.optInt("right"),
                bottom = node.optInt("bottom")
            )
        }
        return ScreenSnapshot(
            packageName = result.optString("packageName"),
            appName = result.optString("appLabel"),
            items = items,
            capturedAt = result.optLong("capturedAt", System.currentTimeMillis())
        )
    }
}

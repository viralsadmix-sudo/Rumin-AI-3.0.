package com.ruminai.app

/** Pure safety/selection rules shared by the native cross-app text-entry path and JVM tests. */
internal object RuminTextInputPolicy {
    private val sensitivePattern = Regex(
        "(?i)(otp|one.?time|verification|password|passcode|security.?code|cvv|pin|পাসওয়ার্ড|পাসওয়ার্ড|ওটিপি|যাচাইকরণ|নিরাপত্তা কোড|পিন)"
    )

    /** Select one focused editor, or the only visible editor; never guess among several. */
    fun selectEditableIndex(focused: List<Boolean>): Int? {
        if (focused.isEmpty()) return null
        val focusedIndices = focused.indices.filter { focused[it] }
        return when {
            focusedIndices.size == 1 -> focusedIndices.single()
            focusedIndices.size > 1 -> null
            focused.size == 1 -> 0
            else -> null
        }
    }

    fun isSensitiveField(isPassword: Boolean, metadata: String): Boolean =
        isPassword || sensitivePattern.containsMatchIn(metadata)

    /** InputConnection may replace text only after the existing editor value is readable and selected. */
    fun canReplaceViaInputConnection(existingText: String?, selectionAccepted: Boolean): Boolean =
        existingText != null && selectionAccepted

    /** Restore the old clipboard only while the temporary Rumin text is still present. */
    fun shouldRestoreClipboard(currentClipboardText: String?, insertedText: String): Boolean =
        currentClipboardText != null && currentClipboardText == insertedText
}

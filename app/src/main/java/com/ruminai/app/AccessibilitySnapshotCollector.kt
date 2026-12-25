package com.ruminai.app

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/** Converts the live Android Accessibility tree into a bounded, redacted snapshot. */
internal object AccessibilitySnapshotCollector {
    private const val MAX_NODES = 180
    private const val MAX_DEPTH = 22
    private val sensitivePattern = Regex(
        "(?i)(otp|one.?time|verification|password|passcode|security.?code|cvv|pin|পাসওয়ার্ড|পাসওয়ার্ড|ওটিপি|যাচাইকরণ|নিরাপত্তা কোড|পিন)"
    )

    fun collect(root: AccessibilityNodeInfo, capturedAt: Long = System.currentTimeMillis()): UiSnapshot {
        val nodes = ArrayList<UiNodeSnapshot>(64)
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > MAX_DEPTH || nodes.size >= MAX_NODES) return
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val text = node.text?.toString().orEmpty()
            val description = node.contentDescription?.toString().orEmpty()
            val metadata = listOf(
                node.hintText?.toString(), node.viewIdResourceName,
                node.className?.toString(), text, description
            ).filterNotNull().joinToString(" ")
            val sensitive = node.isPassword || (node.isEditable && sensitivePattern.containsMatchIn(metadata))
            val hasBounds = bounds.width() > 0 && bounds.height() > 0
            if (node.isVisibleToUser && hasBounds && (text.isNotBlank() || description.isNotBlank() ||
                    node.isClickable || node.isEditable || node.isScrollable)) {
                nodes += UiNodeSnapshot(
                    index = nodes.size,
                    text = text.take(160),
                    description = description.take(160),
                    viewId = node.viewIdResourceName.orEmpty().take(160),
                    className = node.className?.toString().orEmpty().take(120),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    focusable = node.isFocusable,
                    focused = node.isFocused,
                    scrollable = node.isScrollable,
                    enabled = node.isEnabled,
                    visible = node.isVisibleToUser,
                    left = bounds.left, top = bounds.top, right = bounds.right, bottom = bounds.bottom,
                    sensitive = sensitive
                )
            }
            for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1)
        }
        visit(root, 0)
        return UiSnapshot(
            packageName = root.packageName?.toString().orEmpty(),
            windowClass = root.className?.toString().orEmpty(),
            capturedAt = capturedAt,
            nodes = nodes
        ).safeForModel()
    }
}

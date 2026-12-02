package com.ruminai.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import com.ruminai.app.agent.AgentJobManager
import org.json.JSONObject

/** Accessibility bridge: inspect semantic UI nodes and use node actions with gesture fallbacks. */
class RuminAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    fun runGlobalAction(name: String): Boolean {
        val action = when (name) {
            "home" -> GLOBAL_ACTION_HOME
            "back" -> GLOBAL_ACTION_BACK
            "recents" -> GLOBAL_ACTION_RECENTS
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "quicksettings" -> GLOBAL_ACTION_QUICK_SETTINGS
            "power" -> GLOBAL_ACTION_POWER_DIALOG
            else -> return false
        }
        return performGlobalAction(action)
    }

    private fun gesture(points: List<Pair<Float, Float>>, duration: Long = 350L, shouldContinue: () -> Boolean = { true }): Boolean {
        if (Build.VERSION.SDK_INT < 24 || points.isEmpty() || !shouldContinue()) return false
        return try {
            val path = Path().apply {
                moveTo(points.first().first, points.first().second)
                points.drop(1).forEach { lineTo(it.first, it.second) }
            }
            lastGestureStatus = "pending"
            lastGestureAt = System.currentTimeMillis()
            val dispatched = dispatchGesture(
                GestureDescription.Builder().addStroke(
                    GestureDescription.StrokeDescription(path, 0, duration)
                ).build(),
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription) {
                        lastGestureStatus = "completed"
                        lastGestureAt = System.currentTimeMillis()
                    }
                    override fun onCancelled(gestureDescription: GestureDescription) {
                        lastGestureStatus = "cancelled"
                        lastGestureAt = System.currentTimeMillis()
                    }
                },
                null
            )
            if (!dispatched) {
                lastGestureStatus = "rejected"
                lastGestureAt = System.currentTimeMillis()
            }
            dispatched
        } catch (_: Exception) {
            lastGestureStatus = "rejected"
            lastGestureAt = System.currentTimeMillis()
            false
        }
    }

    private fun walk(root: AccessibilityNodeInfo?, shouldContinue: () -> Boolean, visit: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (root == null || !shouldContinue()) return null
        if (visit(root)) return root
        for (i in 0 until root.childCount) {
            if (!shouldContinue()) return null
            val found = walk(root.getChild(i), shouldContinue, visit)
            if (found != null) return found
        }
        return null
    }

    private fun nodeLabel(node: AccessibilityNodeInfo): String {
        val labels = mutableListOf<String>()
        node.text?.toString()?.let { labels.add(it) }
        node.contentDescription?.toString()?.let { labels.add(it) }
        if (Build.VERSION.SDK_INT >= 26) node.hintText?.toString()?.let { labels.add(it) }
        if (Build.VERSION.SDK_INT >= 28) {
            node.paneTitle?.toString()?.let { labels.add(it) }
            node.tooltipText?.toString()?.let { labels.add(it) }
        }
        if (Build.VERSION.SDK_INT >= 30) node.stateDescription?.toString()?.let { labels.add(it) }
        return labels.map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(" ")
    }

    private fun nodeJson(node: AccessibilityNodeInfo, index: Int): JSONObject {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        bounds.intersect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        return JSONObject()
            .put("index", index)
            .put("visibleToUser", node.isVisibleToUser)
            .put("text", node.text?.toString().orEmpty().take(160))
            .put("description", node.contentDescription?.toString().orEmpty().take(160))
            .put("viewId", node.viewIdResourceName.orEmpty().take(160))
            .put("className", node.className?.toString().orEmpty().take(120))
            .put("clickable", node.isClickable)
            .put("longClickable", node.isLongClickable)
            .put("editable", node.isEditable)
            .put("focusable", node.isFocusable)
            .put("focused", node.isFocused)
            .put("enabled", node.isEnabled)
            .put("selected", node.isSelected)
            .put("checkable", node.isCheckable)
            .put("checked", node.isChecked)
            .put("scrollable", node.isScrollable)
            .put("x", bounds.centerX()).put("y", bounds.centerY())
            .put("left", bounds.left).put("top", bounds.top)
            .put("right", bounds.right).put("bottom", bounds.bottom)
    }

    private fun isSensitiveControlAt(x: Float, y: Float): Boolean {
        val root = rootInActiveWindow ?: return false
        val sensitive = Regex(
            "(?i)\\b(send|submit|call|delete|remove|pay|purchase|buy|publish|post|merge|confirm)\\b|পাঠাও|পাঠান|প্রেরণ|কল কর|মুছে ফেল|ডিলিট|পেমেন্ট|কিনুন|প্রকাশ|পোস্ট|নিশ্চিত করুন|এসএমএস পাঠান|বার্তা পাঠান"
        )
        var found = false
        walk(root, { true }) { node ->
            if (!node.isVisibleToUser || !node.isEnabled) return@walk false
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val coversPoint = bounds.contains(x.toInt(), y.toInt())
            if (coversPoint && sensitive.containsMatchIn(nodeLabel(node))) {
                found = true
                true
            } else false
        }
        return found
    }

    fun runNativeAction(name: String, value: String, taskAware: Boolean = false): JSONObject {
        val shouldContinue = { !taskAware || AgentJobManager.isTaskAlive() }
        return try {
            when (name) {
                "inspect_screen" -> {
                    val root = rootInActiveWindow
                    if (root == null) JSONObject().put("ok", false).put("message", "সক্রিয় স্ক্রিন পড়া যাচ্ছে না।")
                    else {
                        val rows = JSONArray()
                        val elements = JSONArray()
                        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
                            if (node == null || !shouldContinue() || depth > 22 || elements.length() >= 180) return
                            val visible = node.isVisibleToUser
                            val label = if (visible) nodeLabel(node) else ""
                            if (label.isNotBlank() && rows.length() < 180) rows.put(label.take(180))
                            val bounds = Rect(); node.getBoundsInScreen(bounds)
                            val intersectsScreen = bounds.intersect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                            if (visible && intersectsScreen && bounds.width() > 0 && bounds.height() > 0 &&
                                (label.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable)) {
                                elements.put(nodeJson(node, elements.length()))
                            }
                            for (i in 0 until node.childCount) {
                                if (!shouldContinue()) return
                                visit(node.getChild(i), depth + 1)
                            }
                        }
                        visit(root, 0)
                        if (!shouldContinue()) {
                            JSONObject().put("ok", false).put("cancelled", true).put("message", "স্ক্রিন পড়ার কাজ বাতিল করা হয়েছে।")
                        } else {
                            JSONObject().put("ok", true).put("items", rows).put("elements", elements)
                                .put("packageName", root.packageName?.toString().orEmpty())
                                .put("windowClass", root.className?.toString().orEmpty())
                                .put("lastGestureStatus", lastGestureStatus)
                                .put("lastGestureAt", lastGestureAt)
                                .put("message", if (elements.length() == 0) "স্ক্রিনে শনাক্তযোগ্য উপাদান পাওয়া যায়নি।" else "স্ক্রিনের উপাদান পড়েছি।")
                        }
                    }
                }
                "click_text" -> {
                    val wanted = value.trim().lowercase()
                    val sensitiveAction = Regex("(?i)\\b(send|submit|call|delete|remove|pay|purchase|buy|publish|post|merge|confirm)\\b|পাঠাও|পাঠান|প্রেরণ|কল কর|মুছে ফেল|ডিলিট|পেমেন্ট|কিনুন|প্রকাশ|পোস্ট|নিশ্চিত করুন")
                    if (sensitiveAction.containsMatchIn(wanted)) {
                        JSONObject().put("ok", false).put("blocked", true)
                            .put("message", "নিরাপত্তার জন্য Send/Call/Pay/Delete/Publish-এর মতো চূড়ান্ত বোতাম Rumin নিজে চাপবে না। আপনি নিজে যাচাই করে বোতাম চাপুন।")
                    } else {
                    val root = rootInActiveWindow
                    // Prefer an exact, visible, enabled match over a broad substring match.
                    // This avoids tapping a similarly named control elsewhere on the screen.
                    var matched: AccessibilityNodeInfo? = null
                    var bestScore = -1
                    fun findBest(node: AccessibilityNodeInfo?, depth: Int) {
                        if (node == null || depth > 22 || !shouldContinue()) return
                        if (node.isVisibleToUser && node.isEnabled) {
                            val label = nodeLabel(node).trim().lowercase()
                            val id = node.viewIdResourceName.orEmpty().lowercase()
                            val score = when {
                                wanted.isNotBlank() && (label == wanted || id.substringAfterLast('/').substringAfterLast(':') == wanted) -> 1000
                                wanted.isNotBlank() && (label.startsWith(wanted) || id.contains(wanted)) -> 650
                                wanted.isNotBlank() && label.contains(wanted) -> 350
                                else -> -1
                            } + (if (node.isClickable) 120 else 0) + (if (node.isFocusable) 20 else 0)
                            if (score > bestScore) { bestScore = score; matched = node }
                        }
                        for (i in 0 until node.childCount) {
                            if (!shouldContinue()) return
                            findBest(node.getChild(i), depth + 1)
                        }
                    }
                    findBest(root, 0)
                    var target = matched
                    var climbed = 0
                    while (target != null && (!target.isClickable || !target.isEnabled || !target.isVisibleToUser) && climbed < 14) {
                        target = target.parent; climbed++
                    }
                    var ok = shouldContinue() && target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    if (!ok && matched != null && matched!!.isVisibleToUser && matched!!.isEnabled) {
                        val bounds = Rect(); matched!!.getBoundsInScreen(bounds)
                        if (bounds.width() > 0 && bounds.height() > 0 && shouldContinue()) {
                            ok = gesture(listOf(bounds.centerX().toFloat() to bounds.centerY().toFloat()), shouldContinue = shouldContinue)
                        }
                    }
                    JSONObject().put("ok", ok).put("message", when {
                        ok -> "‘$value’ উপাদানে চাপ দেওয়া হয়েছে।"
                        matched == null -> "‘$value’ নামে লেখা বা উপাদান স্ক্রিনে পাওয়া যায়নি।"
                        else -> "উপাদানটি পাওয়া গেছে, কিন্তু ট্যাপ করা যায়নি।"
                    })
                    }
                }
                "type_text" -> {
                    val root = rootInActiveWindow
                    val editable = mutableListOf<AccessibilityNodeInfo>()
                    fun collectFields(node: AccessibilityNodeInfo?, depth: Int) {
                        if (node == null || depth > 22 || !shouldContinue()) return
                        if (node.isEditable && node.isVisibleToUser) editable.add(node)
                        for (i in 0 until node.childCount) collectFields(node.getChild(i), depth + 1)
                    }
                    collectFields(root, 0)
                    val focusedField = editable.firstOrNull { it.isFocused }
                    // Never type into an arbitrary field when several inputs are visible.
                    val field = focusedField ?: editable.singleOrNull()
                    if (!shouldContinue()) {
                        JSONObject().put("ok", false).put("cancelled", true).put("message", "লেখার কাজ বাতিল করা হয়েছে।")
                    } else if (field == null) {
                        JSONObject().put("ok", false).put("message", if (editable.isEmpty()) "স্ক্রিনে কোনো দৃশ্যমান লেখার ঘর পাওয়া যায়নি।" else "একাধিক লেখার ঘর আছে; সঠিক ঘরটি আগে নির্বাচন করুন।")
                    } else {
                        if (!field.isFocused) field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                        val args = Bundle().apply {
                            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                        }
                        val accepted = shouldContinue() && field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                        val refreshed = try { field.refresh() } catch (_: Exception) { false }
                        val isPassword = field.isPassword
                        val matches = if (refreshed && !isPassword) field.text?.toString() == value else accepted
                        JSONObject()
                            .put("ok", accepted && matches)
                            .put("verified", refreshed && !isPassword && matches)
                            .put("message", when {
                                !accepted -> "Android এই লেখার ঘরে লেখা বসানোর অনুরোধ গ্রহণ করেনি।"
                                isPassword -> "লেখা বসানোর অনুরোধ গ্রহণ হয়েছে; নিরাপত্তার কারণে পাসওয়ার্ড ঘরের লেখা পড়ে যাচাই করা যায়নি।"
                                matches -> "লেখা বসেছে এবং ঘরের লেখা মিলিয়ে যাচাই করেছি।"
                                else -> "লেখা বসানোর অনুরোধ গিয়েছে, কিন্তু ঘরের লেখা মেলেনি; কাজটি সফল বলা যাচ্ছে না।"
                            })
                    }
                }
                "tap", "long_press" -> {
                    val args = try { JSONObject(value) } catch (_: Exception) { JSONObject() }
                    val x = args.optDouble("x", Double.NaN).toFloat()
                    val y = args.optDouble("y", Double.NaN).toFloat()
                    val bounds = android.graphics.Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                    val valid = x.isFinite() && y.isFinite() && x >= bounds.left && x < bounds.right && y >= bounds.top && y < bounds.bottom
                    val sensitiveTarget = valid && isSensitiveControlAt(x, y)
                    if (sensitiveTarget) {
                        JSONObject().put("ok", false).put("blocked", true)
                            .put("message", "নিরাপত্তার জন্য সংবেদনশীল Send/Call/Pay/Delete/Publish বোতামে Rumin নিজে চাপবে না। আপনি নিজে যাচাই করে চাপুন।")
                    } else {
                        val duration = if (name == "long_press") args.optLong("duration", 900L).coerceIn(500L, 2000L) else 90L
                        val ok = valid && shouldContinue() && gesture(listOf(x to y), duration, shouldContinue)
                        JSONObject().put("ok", ok).put("message", if (ok) "টাচ ইঙ্গিত পাঠানো হয়েছে; পরের স্ক্রিন পড়ে ফল যাচাই করতে হবে।" else "স্থানাঙ্ক অবৈধ অথবা টাচ ইঙ্গিত পাঠানো যায়নি।")
                    }
                }
                "swipe" -> {
                    val args = try { JSONObject(value) } catch (_: Exception) { JSONObject() }
                    val x1 = args.optDouble("x1", Double.NaN).toFloat()
                    val y1 = args.optDouble("y1", Double.NaN).toFloat()
                    val x2 = args.optDouble("x2", Double.NaN).toFloat()
                    val y2 = args.optDouble("y2", Double.NaN).toFloat()
                    val bounds = android.graphics.Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
                    val valid = listOf(x1, y1, x2, y2).all { it.isFinite() } &&
                        x1 >= bounds.left && x1 < bounds.right && x2 >= bounds.left && x2 < bounds.right &&
                        y1 >= bounds.top && y1 < bounds.bottom && y2 >= bounds.top && y2 < bounds.bottom
                    val duration = args.optLong("duration", 450L).coerceIn(150L, 1500L)
                    val ok = valid && shouldContinue() && gesture(listOf(x1 to y1, x2 to y2), duration, shouldContinue)
                    JSONObject().put("ok", ok).put("message", if (ok) "Swipe পাঠানো হয়েছে; পরের স্ক্রিন পড়ে ফল যাচাই করতে হবে।" else "স্থানাঙ্ক অবৈধ অথবা swipe পাঠানো যায়নি।")
                }
                "scroll_down", "scroll_up" -> {
                    val root = rootInActiveWindow
                    // Select the largest visible scroll container. Never swipe the whole
                    // screen as a fallback when Android exposes no scrollable region.
                    var target: AccessibilityNodeInfo? = null
                    var targetArea = 0L
                    fun findScrollable(node: AccessibilityNodeInfo?, depth: Int) {
                        if (node == null || depth > 22 || !shouldContinue()) return
                        if (node.isScrollable && node.isVisibleToUser && node.isEnabled) {
                            val bounds = Rect(); node.getBoundsInScreen(bounds)
                            val area = bounds.width().coerceAtLeast(0).toLong() * bounds.height().coerceAtLeast(0).toLong()
                            if (area > targetArea) { target = node; targetArea = area }
                        }
                        for (i in 0 until node.childCount) {
                            if (!shouldContinue()) return
                            findScrollable(node.getChild(i), depth + 1)
                        }
                    }
                    findScrollable(root, 0)
                    val action = if (name == "scroll_down") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    var ok = shouldContinue() && target?.performAction(action) == true
                    if (!ok && target != null) {
                        val bounds = Rect(); target!!.getBoundsInScreen(bounds)
                        if (bounds.width() > 80 && bounds.height() > 160) {
                            val x = bounds.centerX().toFloat()
                            val startY = if (name == "scroll_down") bounds.bottom - (bounds.height() * 0.2f) else bounds.top + (bounds.height() * 0.2f)
                            val endY = if (name == "scroll_down") bounds.top + (bounds.height() * 0.2f) else bounds.bottom - (bounds.height() * 0.2f)
                            ok = shouldContinue() && gesture(listOf(x to startY, x to endY), 500L, shouldContinue)
                        }
                    }
                    JSONObject().put("ok", ok).put("message", if (ok) "দৃশ্যমান স্ক্রল এলাকার মধ্যে স্ক্রল করার নির্দেশ পাঠানো হয়েছে।" else "এই স্ক্রিনে দৃশ্যমান স্ক্রলযোগ্য এলাকা পাওয়া যায়নি বা স্ক্রল করা যায়নি।")
                }
                "back", "home", "recents", "notifications", "quicksettings", "power" -> {
                    val ok = shouldContinue() && runGlobalAction(name)
                    JSONObject().put("ok", ok).put("message", if (ok) "ফোনের কমান্ড চালানো হয়েছে।" else "ফোনের কমান্ড চালানো যায়নি।")
                }
                else -> JSONObject().put("ok", false).put("message", "এই Native Action সমর্থিত নয়।")
            }
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("message", "Action চালাতে গিয়ে ত্রুটি: ${e.message ?: "অজানা"}")
        }
    }

    companion object {
        @Volatile private var instance: RuminAccessibilityService? = null
        @Volatile private var lastGestureStatus: String = "none"
        @Volatile private var lastGestureAt: Long = 0L
        fun perform(name: String): Boolean = instance?.runGlobalAction(name) ?: false
        fun nativeAction(name: String, value: String, taskAware: Boolean = false): JSONObject =
            instance?.runNativeAction(name, value, taskAware)
                ?: JSONObject().put("ok", false).put("message", "RUMIN AI Accessibility Service চালু নেই।")
    }
}

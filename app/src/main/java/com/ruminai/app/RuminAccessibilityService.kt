package com.ruminai.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.content.ClipData
import android.content.ClipboardManager
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import android.hardware.HardwareBuffer
import android.view.Display
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

/** Accessibility bridge: inspect semantic UI nodes and use node actions with gesture fallbacks. */
class RuminAccessibilityService : AccessibilityService() {
    private val snapshotCache = UiSnapshotCache()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val relevant = when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED -> true
            else -> false
        }
        if (!relevant) return
        try {
            val root = rootInActiveWindow ?: run {
                snapshotCache.invalidate()
                return
            }
            snapshotCache.update(AccessibilitySnapshotCollector.collect(root))
        } catch (_: Exception) {
            snapshotCache.invalidate()
        }
    }
    override fun onInterrupt() { snapshotCache.invalidate() }

    // Android 13+: lets AccessibilityService write through the focused editor's
    // own InputConnection, even when a third-party chat view rejects ACTION_SET_TEXT.
    override fun onCreateInputMethod(): InputMethod = InputMethod(this)
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        try { rootInActiveWindow?.let { snapshotCache.update(AccessibilitySnapshotCollector.collect(it)) } }
        catch (_: Exception) { snapshotCache.invalidate() }
    }
    override fun onDestroy() {
        snapshotCache.invalidate()
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * Reads semantic Android UI nodes, Latin text via ML Kit, and Bengali script
     * via on-device Tesseract. Screenshot pixels stay on device.
     */
    /**
     * Agent startup path: use the cheap Accessibility tree when it already
     * contains enough readable content; run screenshot OCR only for sparse or
     * image-heavy screens. Explicit user screen-read requests still use full OCR.
     */
    fun inspectScreenSmart(callback: (JSONObject) -> Unit) {
        val snapshot = runNativeAction("inspect_screen", "")
        val elements = snapshot.optJSONArray("elements")
        val labels = snapshot.optJSONArray("items")
        var readableChars = 0
        if (labels != null) for (i in 0 until labels.length()) {
            readableChars += labels.optString(i).length
        }
        val readableCount = labels?.length() ?: 0
        if (snapshot.optBoolean("ok") && readableCount >= 6 && readableChars >= 70) {
            snapshot.put("ocrSkipped", true)
                .put("ocrReason", "Accessibility tree already contains sufficient readable text")
            callback(snapshot)
        } else {
            inspectScreenWithOcr(callback)
        }
    }

    fun inspectScreenWithOcr(callback: (JSONObject) -> Unit) {
        val base = runNativeAction("inspect_screen", "")
        if (Build.VERSION.SDK_INT < 30) {
            base.put("ocrAvailable", false)
                .put("ocrError", "স্ক্রিনশট OCR-এর জন্য Android 11 বা নতুন সংস্করণ দরকার।")
            callback(base)
            return
        }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    var hardwareBuffer: HardwareBuffer? = null
                    try {
                        val buffer = screenshot.hardwareBuffer
                        hardwareBuffer = buffer
                        val hardwareBitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                        val softwareBitmap = hardwareBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                        buffer.close()
                        hardwareBuffer = null
                        if (softwareBitmap == null) {
                            base.put("ocrAvailable", false)
                                .put("ocrError", "স্ক্রিনশট থেকে ছবি তৈরি করা যায়নি।")
                            callback(base)
                            return
                        }

                        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                        var completed = false
                        fun finishOcr(latinText: String, latinError: String = "") {
                            if (completed) return
                            completed = true
                            BengaliScreenOcr.recognizeAsync(this@RuminAccessibilityService, softwareBitmap) { bengali ->
                                try {
                                    val merged = ScreenOcrText.merge(latinText, bengali.text)
                                    val latinAvailable = latinText.isNotBlank()
                                    val bengaliTextDetected = bengali.text.isNotBlank()
                                    val detectedLanguages = buildList {
                                        if (latinAvailable) add("Latin")
                                        if (bengaliTextDetected) add("Bengali")
                                    }.joinToString(" + ")
                                    base.put("ocrAvailable", merged.isNotBlank())
                                        .put("ocrLatinEngineAvailable", true)
                                        .put("ocrLatinTextDetected", latinAvailable)
                                        .put("ocrLatinAvailable", latinAvailable)
                                        .put("ocrBengaliEngineAvailable", bengali.available)
                                        .put("ocrBengaliTextDetected", bengaliTextDetected)
                                        .put("ocrText", merged)
                                        .put("ocrLanguages", detectedLanguages)
                                    if (merged.isNotBlank()) {
                                        base.put("ok", true)
                                        val languageSummary = when {
                                            latinAvailable && bengaliTextDetected -> "Latin ও বাংলা লেখা"
                                            bengaliTextDetected -> "বাংলা লেখা"
                                            latinAvailable -> "Latin লেখা"
                                            else -> "স্ক্রিনের লেখা"
                                        }
                                        base.put(
                                            "message",
                                            base.optString("message") + " স্ক্রিনশটের $languageSummary অন-ডিভাইসে পড়া হয়েছে।"
                                        )
                                    } else {
                                        val errors = listOf(latinError, bengali.error)
                                            .filter { it.isNotBlank() }.distinct()
                                        base.put(
                                            "ocrError",
                                            errors.joinToString(" ") .ifBlank { "স্ক্রিনে পড়ার মতো লেখা শনাক্ত হয়নি।" }
                                        )
                                    }
                                } finally {
                                    if (!softwareBitmap.isRecycled) softwareBitmap.recycle()
                                    recognizer.close()
                                    callback(base)
                                }
                            }
                        }

                        try {
                            recognizer.process(InputImage.fromBitmap(softwareBitmap, 0))
                                .addOnSuccessListener { visionText ->
                                    finishOcr(visionText.text.trim().take(8000))
                                }
                                .addOnFailureListener { error ->
                                    finishOcr("", error.message ?: "Latin OCR পড়া যায়নি।")
                                }
                        } catch (error: Exception) {
                            // ML Kit may throw before returning a Task (for example,
                            // if its native recognizer is unavailable). Route this
                            // through the same completion path so Bengali OCR still
                            // runs and the bitmap/recognizer are released exactly once.
                            finishOcr("", error.message ?: "Latin OCR শুরু করা যায়নি।")
                        }
                    } catch (error: Exception) {
                        try { hardwareBuffer?.close() } catch (_: Exception) {}
                        base.put("ocrAvailable", false)
                            .put("ocrError", error.message ?: "স্ক্রিনশট OCR ব্যর্থ হয়েছে।")
                        callback(base)
                    }
                }

                override fun onFailure(errorCode: Int) {
                    base.put("ocrAvailable", false)
                        .put("ocrError", "Android স্ক্রিনশট নিতে পারেনি (কোড $errorCode)।")
                    callback(base)
                }
            })
        } catch (error: Exception) {
            base.put("ocrAvailable", false)
                .put("ocrError", error.message ?: "স্ক্রিনশট OCR চালু করা যায়নি।")
            callback(base)
        }
    }



    fun sensitiveTargetAt(value: String): String {
        val coordinates = value.split(",").map { it.trim().toIntOrNull() }
        if (coordinates.size != 2 || coordinates.any { it == null }) return ""
        val x = coordinates[0]!!
        val y = coordinates[1]!!
        val root = rootInActiveWindow ?: return ""
        var bestLabel = ""
        var bestArea = Long.MAX_VALUE
        val unlabeledControl = "লেবেলবিহীন clickable control"
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 22) return
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.contains(x, y) && (node.isClickable || node.isFocusable)) {
                val label = listOf(nodeLabel(node), node.viewIdResourceName.orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" ").ifBlank { unlabeledControl }
                val area = bounds.width().toLong() * bounds.height().toLong()
                if (area in 1 until bestArea) {
                    bestArea = area
                    bestLabel = label
                }
            }
            for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1)
        }
        visit(root, 0)
        return bestLabel.takeIf { it == unlabeledControl || NativeSafetyPolicy.isSensitiveTarget(it) }.orEmpty()
    }

    fun hasSensitiveEditableField(): Boolean {
        val root = rootInActiveWindow ?: return false
        val field = walk(root) { it.isEditable && (it.isFocused || it.isVisibleToUser) } ?: return false
        val metadata = listOf(
            field.hintText?.toString(),
            field.contentDescription?.toString(),
            field.viewIdResourceName,
            field.className?.toString(),
            field.text?.toString()
        ).filterNotNull().joinToString(" ")
        val sensitive = Regex(
            "(?i)(otp|one.?time|verification|password|passcode|security.?code|cvv|pin|পাসওয়ার্ড|পাসওয়ার্ড|ওটিপি|যাচাইকরণ|নিরাপত্তা কোড|পিন)"
        )
        return field.isPassword || sensitive.containsMatchIn(metadata)
    }

    private fun visibleNodes(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 22) return
            if (node.isVisibleToUser) nodes.add(node)
            for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1)
        }
        visit(root, 0)
        return nodes
    }

    private fun normalizedUiText(value: String): String =
        value.lowercase(java.util.Locale.ROOT)
            .replace(Regex("[\\u200b\\u200c\\u200d\\s\\p{Punct}]"), "")

    /** Match the selected WhatsApp identity only in the actual conversation header. */
    private fun whatsappRecipientHeaderMatches(
        root: AccessibilityNodeInfo,
        nodes: List<AccessibilityNodeInfo>,
        expectedRecipient: String
    ): Boolean {
        val recipientKey = normalizedUiText(expectedRecipient)
        if (recipientKey.length < 2) return false
        val rootBounds = Rect()
        root.getBoundsInScreen(rootBounds)
        if (rootBounds.height() <= 0) return false
        val headerBottom = rootBounds.top + (rootBounds.height() * 0.30f).toInt()
        return nodes.any { node ->
            if (!node.isVisibleToUser) return@any false
            val exactHeaderText = listOf(node.text?.toString(), node.contentDescription?.toString())
                .filterNotNull().any { normalizedUiText(it) == recipientKey }
            if (!exactHeaderText) return@any false
            val viewId = node.viewIdResourceName.orEmpty().lowercase(java.util.Locale.ROOT)
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val knownHeaderId = viewId.contains("conversation_contact_name") ||
                viewId.contains("conversation_title")
            val insideHeader = bounds.height() > 0 &&
                bounds.top >= rootBounds.top && bounds.centerY() <= headerBottom
            knownHeaderId || insideHeader
        }
    }

    /**
     * Sends only after explicit user approval in MainActivity and only when the
     * foreground app, visible chat identity, and exact composer text all match.
     * This method dispatches the Send button; a separate fresh-screen check is
     * required before the caller reports the message as sent.
     */
    fun sendWhatsAppTextIfVerified(
        expectedPackage: String,
        expectedRecipient: String,
        expectedMessage: String
    ): JSONObject {
        val root = rootInActiveWindow
            ?: return JSONObject().put("ok", false).put("status", "NO_ACTIVE_WINDOW")
                .put("message", "WhatsApp-এর সক্রিয় চ্যাট পড়া যাচ্ছে না।")
        val actualPackage = root.packageName?.toString().orEmpty()
        if (actualPackage != expectedPackage) {
            return JSONObject().put("ok", false).put("status", "WRONG_APP")
                .put("packageName", actualPackage)
                .put("message", "সামনের অ্যাপটি নির্বাচিত WhatsApp নয়; ভুল অ্যাপে পাঠানো ঠেকানো হয়েছে।")
        }
        val nodes = visibleNodes(root)
        val recipientVisible = whatsappRecipientHeaderMatches(root, nodes, expectedRecipient)
        if (!recipientVisible) {
            return JSONObject().put("ok", false).put("status", "RECIPIENT_NOT_VERIFIED")
                .put("packageName", actualPackage)
                .put("message", "WhatsApp চ্যাটের শিরোনামে ‘$expectedRecipient’ মেলেনি; বার্তা পাঠানো হয়নি।")
        }
        val composer = nodes.firstOrNull { it.isEditable && it.isVisibleToUser }
            ?: return JSONObject().put("ok", false).put("status", "COMPOSER_NOT_READY")
                .put("packageName", actualPackage)
                .put("message", "WhatsApp লেখার ঘর এখনো প্রস্তুত হয়নি; পাঠানো হয়নি।")
        val composerText = composer.text?.toString().orEmpty()
        if (composerText != expectedMessage) {
            return JSONObject().put("ok", false).put("status", "MESSAGE_MISMATCH")
                .put("message", "WhatsApp লেখার ঘরে অনুমোদিত সম্পূর্ণ বার্তার সঙ্গে এখনো মিল নেই; পাঠানো হয়নি।")
        }
        // Count matching messages already present so an older duplicate cannot
        // satisfy the post-send verification for this newly approved action.
        val previousMatchingMessageCount = nodes.count { node ->
            node.isVisibleToUser && !node.isEditable &&
                listOf(node.text?.toString(), node.contentDescription?.toString())
                .filterNotNull().any { it == expectedMessage }
        }
        val sendPattern = Regex("(?i)(^|\\b)(send|পাঠান|প্রেরণ)(\\b|$)")
        val sendNode = nodes.firstOrNull { node ->
            val label = (nodeLabel(node) + " " + node.viewIdResourceName.orEmpty()).trim()
            node.isVisibleToUser && (node.isClickable || node.isFocusable) &&
                (sendPattern.containsMatchIn(label) || label.contains("send_message", ignoreCase = true))
        }
        if (sendNode == null) {
            return JSONObject().put("ok", false).put("status", "SEND_CONTROL_NOT_FOUND")
                .put("message", "চ্যাটে নির্ভরযোগ্য Send বোতাম শনাক্ত হয়নি; বার্তা পাঠানো হয়নি।")
        }
        var target: AccessibilityNodeInfo? = sendNode
        var climbed = 0
        while (target != null && !target.isClickable && climbed < 8) {
            target = target.parent
            climbed++
        }
        val dispatched = target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        return JSONObject().put("ok", dispatched)
            .put("status", if (dispatched) "SEND_DISPATCHED" else "SEND_FAILED")
            .put("packageName", actualPackage)
            .put("previousMatchingMessageCount", previousMatchingMessageCount)
            .put("verificationRequired", dispatched)
            .put("message", if (dispatched) "সঠিক চ্যাট ও সম্পূর্ণ বার্তা মিলে Send action পাঠানো হয়েছে; নতুন স্ক্রিনে প্রেরিত বার্তা যাচাই বাকি।" else "WhatsApp Send action গ্রহণ করেনি; বার্তা পাঠানো নিশ্চিত নয়।")
    }

    /** Verify the post-send state: correct chat, exact outgoing text, and empty composer. */
    fun verifyWhatsAppTextSent(
        expectedPackage: String,
        expectedRecipient: String,
        expectedMessage: String,
        previousMatchingMessageCount: Int = 0
    ): JSONObject {
        val root = rootInActiveWindow
            ?: return JSONObject().put("ok", false).put("status", "NO_ACTIVE_WINDOW")
        val actualPackage = root.packageName?.toString().orEmpty()
        if (actualPackage != expectedPackage) {
            return JSONObject().put("ok", false).put("status", "WRONG_APP")
                .put("message", "WhatsApp এখন foreground-এ নেই; পাঠানো যাচাই করা যায়নি।")
        }
        val nodes = visibleNodes(root)
        val recipientVisible = whatsappRecipientHeaderMatches(root, nodes, expectedRecipient)
        val outgoingMessageCount = nodes.count { node ->
            node.isVisibleToUser && !node.isEditable &&
                listOf(node.text?.toString(), node.contentDescription?.toString())
                .filterNotNull().any { it == expectedMessage }
        }
        val newOutgoingMessageVisible = outgoingMessageCount > previousMatchingMessageCount
        val composerEmpty = nodes.none { it.isEditable && it.isVisibleToUser &&
            it.text?.toString().orEmpty().isNotBlank() }
        val verified = recipientVisible && newOutgoingMessageVisible && composerEmpty
        return JSONObject().put("ok", verified)
            .put("status", if (verified) "SENT_VISIBLE_IN_CHAT" else "SEND_NOT_VERIFIED")
            .put("packageName", actualPackage)
            .put("previousMatchingMessageCount", previousMatchingMessageCount)
            .put("outgoingMessageCount", outgoingMessageCount)
            .put("message", if (verified) "নির্বাচিত WhatsApp চ্যাটে বার্তাটি প্রেরিত মেসেজ হিসেবে দেখা যাচ্ছে এবং লেখার ঘর খালি। Delivery/read receipt আলাদা বিষয়।" else "Send-এর পর সঠিক চ্যাটে বার্তাটি প্রেরিত অবস্থায় নিশ্চিত করা যায়নি।")
    }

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

    private fun gesture(points: List<Pair<Float, Float>>, duration: Long = 350L): Boolean {
        if (Build.VERSION.SDK_INT < 24 || points.isEmpty()) return false
        return try {
            val path = Path().apply {
                moveTo(points.first().first, points.first().second)
                points.drop(1).forEach { lineTo(it.first, it.second) }
            }
            // dispatchGesture returns whether Android accepted the gesture for dispatch.
            // It is not proof that the target app completed the requested UI transition;
            // the Agent must inspect a fresh screen before reporting task completion.
            dispatchGesture(GestureDescription.Builder().addStroke(
                GestureDescription.StrokeDescription(path, 0, duration)
            ).build(), null, null)
        } catch (_: Exception) { false }
    }

    private fun walk(root: AccessibilityNodeInfo?, visit: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (root == null) return null
        if (visit(root)) return root
        for (i in 0 until root.childCount) {
            val found = walk(root.getChild(i), visit)
            if (found != null) return found
        }
        return null
    }

    private fun nodeLabel(node: AccessibilityNodeInfo): String =
        listOf(node.text?.toString(), node.contentDescription?.toString())
            .filterNotNull().map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(" ")

    /** Maps a collector index back to the live node using the collector's exact inclusion rules. */
    private fun nodeAtSnapshotIndex(root: AccessibilityNodeInfo, wantedIndex: Int): AccessibilityNodeInfo? {
        var index = 0
        var found: AccessibilityNodeInfo? = null
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 22 || found != null) return
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            val label = nodeLabel(node)
            if (node.isVisibleToUser && bounds.width() > 0 && bounds.height() > 0 &&
                (label.isNotBlank() || node.isClickable || node.isEditable || node.isScrollable)) {
                if (index == wantedIndex) {
                    found = node
                    return
                }
                index++
            }
            for (i in 0 until node.childCount) visit(node.getChild(i), depth + 1)
        }
        visit(root, 0)
        return found
    }

    private fun nodeJson(node: AccessibilityNodeInfo, index: Int): JSONObject {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        return JSONObject()
            .put("index", index)
            .put("text", node.text?.toString().orEmpty().take(160))
            .put("description", node.contentDescription?.toString().orEmpty().take(160))
            .put("viewId", node.viewIdResourceName.orEmpty().take(160))
            .put("className", node.className?.toString().orEmpty().take(120))
            .put("clickable", node.isClickable)
            .put("editable", node.isEditable)
            .put("focusable", node.isFocusable)
            .put("focused", node.isFocused)
            .put("scrollable", node.isScrollable)
            .put("x", bounds.centerX()).put("y", bounds.centerY())
            .put("left", bounds.left).put("top", bounds.top)
            .put("right", bounds.right).put("bottom", bounds.bottom)
    }

    private fun applicationLabel(packageName: String): String {
        if (packageName.isBlank()) return ""
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info).toString().take(100)
        } catch (_: Exception) { packageName }
    }

    /**
     * Fallback for editors that expose an editable Accessibility node but reject
     * ACTION_SET_TEXT. The caller has already selected the intended field and
     * checked that it is not a password/PIN/OTP field.
     *
     * Preserve the user's previous clipboard contents and restore them after the
     * editor has had time to consume ACTION_PASTE.
     */
    private fun pasteTextIntoField(target: AccessibilityNodeInfo, value: String): Boolean {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return false
        // Reacquire the live focused editor immediately before paste. Never paste
        // into a stale node or whichever field happens to be focused now.
        val liveRoot = rootInActiveWindow ?: return false
        val focusedTarget = walk(liveRoot) {
            it.isEditable && it.isVisibleToUser && it.isEnabled && it.isFocused
        } ?: return false
        val expectedBounds = Rect().also { target.getBoundsInScreen(it) }
        val focusedBounds = Rect().also { focusedTarget.getBoundsInScreen(it) }
        if (target.packageName != focusedTarget.packageName || expectedBounds != focusedBounds) return false
        val metadata = listOf(
            focusedTarget.hintText?.toString(),
            focusedTarget.contentDescription?.toString(),
            focusedTarget.viewIdResourceName,
            focusedTarget.className?.toString(),
            focusedTarget.text?.toString()
        ).filterNotNull().joinToString(" ")
        if (RuminTextInputPolicy.isSensitiveField(focusedTarget.isPassword, metadata)) return false

        val previousClip = try {
            if (clipboard.hasPrimaryClip()) clipboard.primaryClip else null
        } catch (_: Exception) { null }
        val pasted = try {
            val existingText = focusedTarget.text?.toString().orEmpty()
            if (existingText.isNotEmpty()) {
                val selection = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, existingText.length)
                }
                if (!focusedTarget.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selection)) {
                    return false
                }
            }
            clipboard.setPrimaryClip(ClipData.newPlainText("Rumin text", value))
            focusedTarget.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        } catch (_: Exception) {
            false
        }

        // ACTION_PASTE can be consumed asynchronously by custom chat editors.
        // Restore only after a short delay, and only if the clipboard still
        // contains Rumin's temporary text (do not overwrite a newer user copy).
        val restore = Runnable {
            try {
                val currentText = if (clipboard.hasPrimaryClip() && (clipboard.primaryClip?.itemCount ?: 0) > 0) {
                    clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                } else null
                if (!RuminTextInputPolicy.shouldRestoreClipboard(currentText, value)) return@Runnable
                if (previousClip != null) clipboard.setPrimaryClip(previousClip)
                else if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip()
                else clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            } catch (_: Exception) { }
        }
        if (pasted) Handler(Looper.getMainLooper()).postDelayed(restore, 900L)
        else restore.run()
        return pasted
    }

    fun runNativeAction(name: String, value: String): JSONObject {
        return try {
            when (name) {
                "inspect_screen" -> {
                    val root = rootInActiveWindow
                    if (root == null) JSONObject().put("ok", false).put("message", "সক্রিয় স্ক্রিন পড়া যাচ্ছে না।")
                    else {
                        val snapshot = AccessibilitySnapshotCollector.collect(root)
                        snapshotCache.update(snapshot)
                        val rows = JSONArray()
                        val elements = JSONArray()
                        snapshot.nodes.forEach { node ->
                            if (node.label.isNotBlank()) rows.put(node.label.take(180))
                            elements.put(JSONObject()
                                .put("index", node.index)
                                .put("text", node.text)
                                .put("description", node.description)
                                .put("viewId", node.viewId)
                                .put("className", node.className)
                                .put("clickable", node.clickable)
                                .put("editable", node.editable)
                                .put("focusable", node.focusable)
                                .put("focused", node.focused)
                                .put("scrollable", node.scrollable)
                                .put("x", (node.left + node.right) / 2)
                                .put("y", (node.top + node.bottom) / 2)
                                .put("left", node.left).put("top", node.top)
                                .put("right", node.right).put("bottom", node.bottom)
                                .put("sensitive", node.sensitive))
                        }
                        val readable = elements.length() > 0
                        JSONObject().put("ok", readable).put("items", rows).put("elements", elements)
                            .put("packageName", snapshot.packageName)
                            .put("appLabel", applicationLabel(snapshot.packageName))
                            .put("windowClass", snapshot.windowClass)
                            .put("fingerprint", snapshot.fingerprint)
                            .put("capturedAt", snapshot.capturedAt)
                            .put("message", if (readable) "স্ক্রিনের উপাদান পড়েছি; সংবেদনশীল ঘরের লেখা আড়াল করা হয়েছে।" else "স্ক্রিনে শনাক্তযোগ্য UI উপাদান পাওয়া যায়নি; স্ক্রিন পড়া সফল নয়।")
                    }
                }
                "click_text" -> {
                    val root = rootInActiveWindow
                    if (root == null) {
                        JSONObject().put("ok", false).put("message", "সক্রিয় স্ক্রিন পড়া যাচ্ছে না।")
                    } else {
                        val snapshot = AccessibilitySnapshotCollector.collect(root)
                        val resolution = UiTargetResolver.resolve(snapshot, value)
                        if (resolution.status == TargetStatus.AMBIGUOUS) {
                            JSONObject().put("ok", false)
                                .put("status", "AMBIGUOUS")
                                .put("candidates", JSONArray(resolution.candidateIndices))
                                .put("message", "‘$value’ নামে একাধিক মিল আছে। ভুল উপাদানে চাপ না দিতে কাজটি থামানো হয়েছে।")
                        } else if (resolution.status == TargetStatus.PARTIAL_MATCH) {
                            JSONObject().put("ok", false)
                                .put("status", "PARTIAL_MATCH")
                                .put("candidates", JSONArray(resolution.candidateIndices))
                                .put("confidence", resolution.confidence)
                                .put("message", "‘$value’ শুধু আংশিকভাবে মিলে গেছে। ভুল বোতামে চাপ এড়াতে সঠিক দৃশ্যমান label বা view ID দরকার; কোনো action চালানো হয়নি।")
                        } else if (resolution.status == TargetStatus.NOT_FOUND || resolution.node == null) {
                            JSONObject().put("ok", false).put("status", "NOT_FOUND")
                                .put("message", "‘$value’ নামে দৃশ্যমান উপাদান পাওয়া যায়নি।")
                        } else {
                            val matched = nodeAtSnapshotIndex(root, resolution.node.index)
                            var target = matched
                            var climbed = 0
                            while (target != null && !target.isClickable && climbed < 14) {
                                target = target.parent
                                climbed++
                            }
                            var dispatched = target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                            if (!dispatched && matched != null) {
                                val bounds = Rect()
                                matched.getBoundsInScreen(bounds)
                                if (bounds.width() > 0 && bounds.height() > 0) {
                                    dispatched = gesture(listOf(bounds.centerX().toFloat() to bounds.centerY().toFloat()))
                                }
                            }
                            JSONObject().put("ok", dispatched)
                                .put("status", if (dispatched) "ACTION_DISPATCHED" else "ACTION_FAILED")
                                .put("verificationRequired", dispatched)
                                .put("message", if (dispatched) "‘$value’ উপাদানে action পাঠানো হয়েছে। ফল নিশ্চিত করতে নতুন স্ক্রিন পর্যবেক্ষণ করতে হবে।" else "‘$value’ উপাদানে action পাঠানো যায়নি।")
                        }
                    }
                }
                "long_press" -> {
                    val parts = value.split(",").map { it.trim().toFloatOrNull() }
                    if (parts.size != 2 || parts.any { it == null }) {
                        JSONObject().put("ok", false).put("message", "Long press-এর জন্য x,y coordinate দরকার।")
                    } else {
                        val ok = gesture(listOf(parts[0]!! to parts[1]!!), 900L)
                        JSONObject().put("ok", ok).put("verificationRequired", ok).put("message", if (ok) "নির্দিষ্ট অবস্থানে long-press gesture পাঠানো হয়েছে; স্ক্রিন দেখে ফল যাচাই করো।" else "Long press gesture পাঠানো যায়নি।")
                    }
                }
                "tap" -> {
                    val parts = value.split(",").map { it.trim().toFloatOrNull() }
                    if (parts.size != 2 || parts.any { it == null }) {
                        JSONObject().put("ok", false).put("message", "Tap-এর জন্য x,y coordinate দরকার।")
                    } else {
                        val ok = gesture(listOf(parts[0]!! to parts[1]!!))
                        JSONObject().put("ok", ok).put("verificationRequired", ok).put("message", if (ok) "নির্দিষ্ট অবস্থানে tap gesture পাঠানো হয়েছে; স্ক্রিন দেখে ফল যাচাই করো।" else "অবস্থানভিত্তিক tap পাঠানো যায়নি।")
                    }
                }
                "swipe" -> {
                    val parts = value.split(",").map { it.trim().toFloatOrNull() }
                    if (parts.size != 4 || parts.any { it == null }) {
                        JSONObject().put("ok", false).put("message", "Swipe-এর জন্য x1,y1,x2,y2 coordinate দরকার।")
                    } else {
                        val points = listOf(parts[0]!! to parts[1]!!, parts[2]!! to parts[3]!!)
                        val ok = gesture(points, 500L)
                        JSONObject().put("ok", ok).put("verificationRequired", ok).put("message", if (ok) "Swipe gesture পাঠানো হয়েছে; স্ক্রিন দেখে ফল যাচাই করো।" else "Swipe gesture পাঠানো যায়নি।")
                    }
                }
                "type_text" -> {
                    val root = rootInActiveWindow
                    val editable = mutableListOf<AccessibilityNodeInfo>()
                    fun collectEditable(node: AccessibilityNodeInfo?, depth: Int) {
                        if (node == null || depth > 22) return
                        if (node.isVisibleToUser && node.isEnabled && node.isEditable) editable.add(node)
                        for (i in 0 until node.childCount) collectEditable(node.getChild(i), depth + 1)
                    }
                    collectEditable(root, 0)
                    val selectedIndex = RuminTextInputPolicy.selectEditableIndex(editable.map { it.isFocused })
                    val field = selectedIndex?.let { editable.getOrNull(it) }
                    if (field == null) {
                        val ambiguous = editable.size > 1
                        JSONObject().put("ok", false).put("verified", false)
                            .put("status", if (ambiguous) "AMBIGUOUS" else "NOT_FOUND")
                            .put("message", if (ambiguous) "একাধিক লেখার ঘর আছে; সঠিক ঘর নিশ্চিত না হওয়ায় লেখা বসাইনি। আগে নির্দিষ্ট Message/Search ঘর নির্বাচন করুন।" else "সক্রিয় অ্যাপে কোনো দৃশ্যমান editable লেখার ঘর পাওয়া যায়নি; লেখা প্রবেশ করানো হয়নি।")
                    } else if (RuminTextInputPolicy.isSensitiveField(
                            field.isPassword,
                            listOf(field.hintText?.toString(), field.contentDescription?.toString(),
                                field.viewIdResourceName, field.className?.toString(), field.text?.toString())
                                .filterNotNull().joinToString(" ")
                        )) {
                        JSONObject().put("ok", false).put("verified", false)
                            .put("status", "SENSITIVE_FIELD_BLOCKED")
                            .put("message", "এটি PIN/পাসওয়ার্ডের মতো সংবেদনশীল ঘর। নিরাপত্তার জন্য Rumin এখানে নিজে লেখা দেবে না; বস নিজে লিখুন।")
                    } else {
                        val bounds = Rect()
                        field.getBoundsInScreen(bounds)
                        if (!field.isFocused) {
                            field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                            if (!field.isFocused && bounds.width() > 0 && bounds.height() > 0) {
                                gesture(listOf(bounds.centerX().toFloat() to bounds.centerY().toFloat()))
                            }
                        }
                        val freshRoot = rootInActiveWindow
                        // Focus can move between the initial field scan and the write.
                        // Reacquire only the same package + screen bounds; never fall back
                        // to a stale node or silently type into a different focused editor.
                        val target = walk(freshRoot) { candidate ->
                            if (!candidate.isEditable || !candidate.isVisibleToUser ||
                                !candidate.isEnabled || !candidate.isFocused ||
                                candidate.packageName != field.packageName) {
                                false
                            } else {
                                val candidateBounds = Rect().also { candidate.getBoundsInScreen(it) }
                                candidateBounds == bounds
                            }
                        } ?: return JSONObject().put("ok", false).put("verified", false)
                            .put("status", "EDITOR_FOCUS_CHANGED")
                            .put("message", "লেখা দেওয়ার আগে নির্বাচিত ইনপুট ঘরের focus বদলে গেছে। নিরাপত্তার জন্য লেখা বসানো হয়নি; সঠিক ঘর আবার নির্বাচন করুন।")
                        val targetMetadata = listOf(
                            target.hintText?.toString(), target.contentDescription?.toString(),
                            target.viewIdResourceName, target.className?.toString(),
                            target.text?.toString()
                        ).filterNotNull().joinToString(" ")
                        if (RuminTextInputPolicy.isSensitiveField(target.isPassword, targetMetadata)) {
                            return JSONObject().put("ok", false).put("verified", false)
                                .put("status", "SENSITIVE_FIELD_BLOCKED")
                                .put("message", "নির্বাচিত ইনপুট ঘরটি সংবেদনশীল হিসেবে শনাক্ত হয়েছে। নিরাপত্তার জন্য লেখা বসানো হয়নি।")
                        }
                        val args = Bundle().apply {
                            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                        }
                        val setTextAccepted = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                        // ACTION_SET_TEXT is not supported consistently by third-party editors.
                        // Verify it first; if it did not put the exact text, try a clipboard
                        // paste into the same explicitly focused, non-sensitive field.
                        val expectedPackage = target.packageName?.toString().orEmpty()
                        val expectedBounds = Rect().also { target.getBoundsInScreen(it) }
                        fun matchesOriginalEditor(candidate: AccessibilityNodeInfo?): Boolean {
                            if (candidate == null || !candidate.isEditable || !candidate.isVisibleToUser ||
                                candidate.packageName?.toString() != expectedPackage) return false
                            val candidateBounds = Rect().also { candidate.getBoundsInScreen(it) }
                            if (candidateBounds != expectedBounds) return false
                            val metadata = listOf(
                                candidate.hintText?.toString(),
                                candidate.contentDescription?.toString(),
                                candidate.viewIdResourceName,
                                candidate.className?.toString(),
                                candidate.text?.toString()
                            ).filterNotNull().joinToString(" ")
                            return !RuminTextInputPolicy.isSensitiveField(candidate.isPassword, metadata)
                        }
                        fun exactField(): AccessibilityNodeInfo? {
                            val verifyRoot = rootInActiveWindow
                            return walk(verifyRoot) { matchesOriginalEditor(it) && it.isFocused }
                                ?: walk(verifyRoot) { matchesOriginalEditor(it) && it.text?.toString() == value }
                        }
                        fun fieldHasExactText(candidate: AccessibilityNodeInfo?): Boolean {
                            // exactField() reacquires a fresh node from the active window.
                            // Do not require AccessibilityNodeInfo.refresh(): some custom/OEM
                            // editors return false for refresh even while exposing valid text.
                            return matchesOriginalEditor(candidate) && candidate?.text?.toString() == value
                        }
                        var verifyField = exactField()
                        var verified = setTextAccepted && fieldHasExactText(verifyField)
                        var inputConnectionAccepted = false
                        var pasteAccepted = false
                        // Android 13+ fallback: write through the focused app editor's
                        // own InputConnection. This handles custom chat composers that
                        // expose an editable node but reject ACTION_SET_TEXT.
                        if (!verified && Build.VERSION.SDK_INT >= 33) {
                            try {
                                val inputConnection = getInputMethod()?.currentInputConnection
                                // Re-read the focused editor immediately before replacing text.
                                // Never issue a broad deleteSurroundingText() against an unknown
                                // cursor/selection: that can erase unrelated draft content.
                                val liveTarget = exactField()
                                val liveMetadata = listOf(
                                    liveTarget?.hintText?.toString(),
                                    liveTarget?.contentDescription?.toString(),
                                    liveTarget?.viewIdResourceName,
                                    liveTarget?.className?.toString(),
                                    liveTarget?.text?.toString()
                                ).filterNotNull().joinToString(" ")
                                val sameEditor = liveTarget != null &&
                                    liveTarget.packageName == target.packageName &&
                                    liveTarget.isEditable && liveTarget.isVisibleToUser &&
                                    liveTarget.isFocused &&
                                    !RuminTextInputPolicy.isSensitiveField(liveTarget.isPassword, liveMetadata)
                                val existingText = liveTarget?.text?.toString()
                                val selectionAccepted: Boolean = if (inputConnection != null && sameEditor && existingText != null) {
                                    try {
                                        // setSelection return types vary across platform stubs; the
                                        // subsequent exact-text readback is the actual verification.
                                        inputConnection.setSelection(0, existingText.length)
                                        true
                                    } catch (_: Exception) { false }
                                } else false
                                if (inputConnection != null &&
                                    RuminTextInputPolicy.canReplaceViaInputConnection(existingText, selectionAccepted)
                                ) {
                                    inputConnection.commitText(value, 1, null)
                                    verifyField = exactField()
                                    // The InputConnection call itself is only a dispatch attempt;
                                    // the freshly read editor contents are the success criterion.
                                    verified = fieldHasExactText(verifyField)
                                    inputConnectionAccepted = verified
                                }
                            } catch (_: Exception) {
                                inputConnectionAccepted = false
                            }
                        }
                        if (!verified) {
                            pasteAccepted = pasteTextIntoField(target, value)
                            verifyField = exactField()
                            verified = pasteAccepted && fieldHasExactText(verifyField)
                        }
                        val method = when {
                            verified && inputConnectionAccepted -> "INPUT_CONNECTION"
                            verified && pasteAccepted -> "CLIPBOARD_PASTE"
                            verified -> "ACTION_SET_TEXT"
                            else -> "NONE"
                        }
                        JSONObject().put("ok", verified).put("verified", verified)
                            .put("method", method)
                            .put("status", when {
                                verified && inputConnectionAccepted -> "TEXT_INPUT_CONNECTION_VERIFIED"
                                verified && pasteAccepted -> "TEXT_PASTE_VERIFIED"
                                verified -> "TEXT_SET_VERIFIED"
                                !setTextAccepted && !inputConnectionAccepted && !pasteAccepted -> "ACTION_FAILED"
                                else -> "TEXT_NOT_VERIFIED"
                            })
                            .put("message", when {
                                verified && inputConnectionAccepted -> "অ্যাপের নিজস্ব InputConnection দিয়ে লেখা বসেছে এবং হুবহু মিলিয়ে যাচাই করা হয়েছে।"
                                verified && pasteAccepted -> "লেখাটি Paste করে ইনপুট ঘরে বসেছে এবং হুবহু মিলিয়ে যাচাই করা হয়েছে।"
                                verified -> "লেখাটি ইনপুট ঘরে বসেছে এবং হুবহু মিলিয়ে যাচাই করা হয়েছে।"
                                !setTextAccepted && !inputConnectionAccepted && !pasteAccepted -> "Text, InputConnection ও Paste—কোনো পদ্ধতিতেই লেখা বসেনি। কাজটি সফল বলা হচ্ছে না।"
                                else -> "Android লেখার অনুরোধ গ্রহণ করেছে, কিন্তু ঘরে হুবহু লেখা পাওয়া যায়নি। কাজটি সফল বলা হচ্ছে না।"
                            })
                    }
                }
                "scroll_down", "scroll_up" -> {
                    val root = rootInActiveWindow
                    val target = visibleNodes(root)
                        .filter { it.isScrollable }
                        .filterNot {
                            val c = it.className?.toString().orEmpty()
                            c.contains("HorizontalScrollView") || c.contains("ViewPager")
                        }
                        .maxByOrNull {
                            val r = Rect()
                            it.getBoundsInScreen(r)
                            r.width().toLong() * r.height()
                        }
                    val action = if (name == "scroll_down") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                    var ok = target?.performAction(action) == true
                    if (!ok) {
                        val bounds = Rect()
                        (target ?: root)?.getBoundsInScreen(bounds)
                        if (bounds.width() > 0 && bounds.height() > 0) {
                            val x = bounds.centerX().toFloat()
                            val startY = if (name == "scroll_down") bounds.bottom - 100f else bounds.top + 100f
                            val endY = if (name == "scroll_down") bounds.top + 100f else bounds.bottom - 100f
                            ok = gesture(listOf(x to startY, x to endY), 500L)
                        }
                    }
                    JSONObject().put("ok", ok).put("verificationRequired", ok).put("message", if (ok) "স্ক্রল করার চেষ্টা করা হয়েছে।" else "এই স্ক্রিনে স্ক্রল করা যায়নি।")
                }
                "back", "home", "recents", "notifications", "quicksettings", "power" -> {
                    val ok = runGlobalAction(name)
                    JSONObject().put("ok", ok).put("verificationRequired", ok).put("message", if (ok) "ফোনের কমান্ড চালানো হয়েছে।" else "ফোনের কমান্ড চালানো যায়নি।")
                }
                else -> JSONObject().put("ok", false).put("message", "এই Native Action সমর্থিত নয়।")
            }
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("message", "Action চালাতে গিয়ে ত্রুটি: ${e.message ?: "অজানা"}")
        }
    }

    /** Capture a local PNG and attach its metadata to the same action report. */
    private fun captureActionReportScreenshot(report: JSONObject, callback: (JSONObject) -> Unit) {
        if (Build.VERSION.SDK_INT < 30 || hasSensitiveEditableField()) {
            report.put("screenshotCaptured", false).put("screenshotError", if (Build.VERSION.SDK_INT < 30) "Android 11 বা নতুন সংস্করণে স্ক্রিনশট API প্রয়োজন।" else "PIN/পাসওয়ার্ড/OTP field খোলা থাকায় গোপনীয়তার জন্য স্ক্রিনশট বাদ দেওয়া হয়েছে।")
            callback(report); return
        }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    var buffer: HardwareBuffer? = null
                    var bitmap: Bitmap? = null
                    try {
                        buffer = screenshot.hardwareBuffer
                        bitmap = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                        buffer.close(); buffer = null
                        val image = bitmap ?: throw IllegalStateException("স্ক্রিনশট Bitmap তৈরি করা যায়নি")
                        val directory = File(filesDir, "action_reports")
                        if (!directory.exists() && !directory.mkdirs()) throw IllegalStateException("রিপোর্ট ফোল্ডার তৈরি করা যায়নি")
                        val name = "rumin-action-" + System.currentTimeMillis() + "-" + java.util.UUID.randomUUID().toString().take(8) + ".png"
                        val file = File(directory, name)
                        FileOutputStream(file).use { out -> if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw IllegalStateException("PNG সংরক্ষণ ব্যর্থ") }
                        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it.toInt() and 255) }
                        val uri = FileProvider.getUriForFile(this@RuminAccessibilityService, "$packageName.fileprovider", file)
                        report.put("screenshotCaptured", true).put("screenshotError", "").put("screenshot", JSONObject().put("fileName", name).put("contentUri", uri.toString()).put("bytes", file.length()).put("sha256", hash).put("storage", "app-private/action_reports"))
                    } catch (e: Exception) { report.put("screenshotCaptured", false).put("screenshotError", e.message ?: "স্ক্রিনশট সংরক্ষণ ব্যর্থ") }
                    finally { try { buffer?.close() } catch (_: Exception) {}; try { bitmap?.recycle() } catch (_: Exception) {}; callback(report) }
                }
                override fun onFailure(errorCode: Int) { report.put("screenshotCaptured", false).put("screenshotError", "Android স্ক্রিনশট নিতে পারেনি (কোড $errorCode)।"); callback(report) }
            })
        } catch (e: Exception) { report.put("screenshotCaptured", false).put("screenshotError", e.message ?: "স্ক্রিনশট শুরু করা যায়নি"); callback(report) }
    }
    private fun currentScreenFingerprint(): String? {
        val root = rootInActiveWindow ?: return null
        val snapshot = AccessibilitySnapshotCollector.collect(root)
        snapshotCache.update(snapshot)
        return snapshot.fingerprint
    }

    private fun verifyActionAfterDispatch(beforeFingerprint: String?, callback: (JSONObject) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        var attempts = 0
        var stablePolls = 0
        var lastFingerprint: String? = null
        val poll = object : Runnable {
            override fun run() {
                val afterFingerprint = try { currentScreenFingerprint() } catch (_: Exception) { null }
                val changed = AgentActionVerification.hasMeaningfulChange(beforeFingerprint, afterFingerprint)
                if (changed && !afterFingerprint.isNullOrBlank() && afterFingerprint == lastFingerprint) {
                    stablePolls++
                } else {
                    stablePolls = 0
                }
                lastFingerprint = afterFingerprint
                val settled = changed && stablePolls >= 2
                if (settled || attempts >= 12) {
                    callback(
                        JSONObject()
                            .put("ok", settled)
                            .put("screenVerified", settled)
                            .put("screenChanged", changed)
                            .put("screenSettled", settled)
                            .put("stableSamples", stablePolls + if (settled) 1 else 0)
                            .put("beforeFingerprint", beforeFingerprint.orEmpty())
                            .put("afterFingerprint", afterFingerprint.orEmpty())
                            .put("status", if (settled) "SCREEN_SETTLED" else "SCREEN_CHANGE_NOT_SETTLED")
                            .put("message", if (settled) "অ্যাকশনের পর স্ক্রিন পরিবর্তন হয়েছে এবং পরপর পর্যবেক্ষণে স্থিতিশীল আছে; এখন লক্ষ্য ফল আলাদাভাবে যাচাই করতে হবে।"
                                else "৩ সেকেন্ড পর্যবেক্ষণেও স্ক্রিন স্থিতিশীল পরিবর্তন নিশ্চিত হয়নি। স্ক্রিন পরিবর্তন হওয়া নিজে কাজ সম্পন্ন হওয়ার প্রমাণ নয়; কাজ সফল বলা হচ্ছে না।")
                    )
                } else {
                    attempts++
                    handler.postDelayed(this, 250L)
                }
            }
        }
        handler.postDelayed(poll, 250L)
    }

    companion object {
        @Volatile private var instance: RuminAccessibilityService? = null
        internal fun latestSnapshot(): UiSnapshot? = instance?.snapshotCache?.current()
        fun invalidateSnapshot() { instance?.snapshotCache?.invalidate() }
        fun perform(name: String): Boolean = instance?.runGlobalAction(name) ?: false
        fun sendWhatsAppTextIfVerified(expectedPackage: String, expectedRecipient: String, expectedMessage: String): JSONObject =
            instance?.sendWhatsAppTextIfVerified(expectedPackage, expectedRecipient, expectedMessage)
                ?: JSONObject().put("ok", false).put("status", "ACCESSIBILITY_UNAVAILABLE")
                    .put("message", "Accessibility Service চালু নেই; WhatsApp-এ বার্তা পাঠানো হয়নি।")
        fun verifyWhatsAppTextSent(
            expectedPackage: String,
            expectedRecipient: String,
            expectedMessage: String,
            previousMatchingMessageCount: Int = 0
        ): JSONObject =
            instance?.verifyWhatsAppTextSent(
                expectedPackage, expectedRecipient, expectedMessage, previousMatchingMessageCount
            ) ?: JSONObject().put("ok", false).put("status", "ACCESSIBILITY_UNAVAILABLE")
                .put("message", "Accessibility Service বন্ধ; WhatsApp বার্তা যাচাই করা যায়নি.")
        fun captureActionReportScreenshot(report: JSONObject, callback: (JSONObject) -> Unit) {
            val service = instance
            if (service == null) { report.put("screenshotCaptured", false).put("screenshotError", "Accessibility Service বন্ধ; স্ক্রিনশট নেওয়া যায়নি।"); callback(report) }
            else service.captureActionReportScreenshot(report, callback)
        }
        fun currentScreenFingerprint(): String? = instance?.currentScreenFingerprint()
        fun verifyActionAfterDispatch(beforeFingerprint: String?, callback: (JSONObject) -> Unit) {
            val service = instance
            if (service == null) callback(JSONObject().put("ok", false).put("screenVerified", false)
                .put("status", "ACCESSIBILITY_UNAVAILABLE").put("message", "Accessibility Service বন্ধ; স্ক্রিন যাচাই করা যায়নি।"))
            else service.verifyActionAfterDispatch(beforeFingerprint, callback)
        }
        fun sensitiveTargetAt(value: String): String = instance?.sensitiveTargetAt(value).orEmpty()
        fun hasSensitiveEditableField(): Boolean = instance?.hasSensitiveEditableField() ?: false
        fun nativeAction(name: String, value: String): JSONObject =
            instance?.runNativeAction(name, value)
                ?: JSONObject().put("ok", false).put("message", "RUMIN AI Accessibility Service চালু নেই।")
        fun inspectWithOcr(callback: (JSONObject) -> Unit) {
            val service = instance
            if (service == null) callback(JSONObject().put("ok", false).put("message", "RUMIN AI Accessibility Service চালু নেই।"))
            else service.inspectScreenWithOcr(callback)
        }
        fun inspectSmart(callback: (JSONObject) -> Unit) {
            val service = instance
            if (service == null) callback(JSONObject().put("ok", false).put("message", "RUMIN AI Accessibility Service চালু নেই।"))
            else service.inspectScreenSmart(callback)
        }
    }
}

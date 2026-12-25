/*
 সেটআপ:
 ১) নিচের package লাইনটা MainActivity.kt-এর মতো করুন।
 ২) app/src/main/res/xml/rumin_agent.xml :
 <accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
     android:accessibilityEventTypes="typeWindowStateChanged"
     android:accessibilityFeedbackType="feedbackGeneric"
     android:accessibilityFlags="flagRetrieveInteractiveWindows|flagReportViewIds"
     android:canRetrieveWindowContent="true"
     android:canPerformGestures="true" />
 ৩) AndroidManifest.xml, <manifest>-এর ভিতরে:
 <queries><intent>
     <action android:name="android.intent.action.MAIN" />
     <category android:name="android.intent.category.LAUNCHER" />
 </intent></queries>
 <application>-এর ভিতরে:
 <service android:name=".RuminAgentService" android:exported="true"
     android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
     <intent-filter>
         <action android:name="android.accessibilityservice.AccessibilityService" />
     </intent-filter>
     <meta-data android:name="android.accessibilityservice"
         android:resource="@xml/rumin_agent" />
 </service>
 ৪) MainActivity-তে loadUrl-এর আগে:
 webView.settings.javaScriptEnabled = true
 webView.addJavascriptInterface(RuminBridge(webView), "RuminAgent")
 ৫) rumin_agent.html রাখুন app/src/main/assets/ ফোল্ডারে।
*/
package com.ruminai.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.os.Build
import java.text.Normalizer
import java.util.concurrent.Executors
import org.json.JSONObject

class RuminAgentService : AccessibilityService() {
    companion object { @Volatile var instance: RuminAgentService? = null }

    override fun onServiceConnected() { instance = this }
    private var lastApp: String? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val p = event?.packageName?.toString() ?: return
        if (p != packageName && packageManager.getLaunchIntentForPackage(p) != null) lastApp = p
    }

    // Rumin সামনে থাকলে আগের অ্যাপটি সামনে আনে
    fun front() {
        val now = rootInActiveWindow?.packageName?.toString()
        if (now != packageName) return
        val i = packageManager.getLaunchIntentForPackage(lastApp ?: return) ?: return
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Thread.sleep(1200)
    }
    override fun onInterrupt() {}
    override fun onDestroy() { instance = null; super.onDestroy() }

    private fun nodes(): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null || out.size > 400) return
            if (n.isVisibleToUser) out.add(n)
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(rootInActiveWindow)
        return out
    }

    private fun label(n: AccessibilityNodeInfo) =
        nfc((n.text ?: n.contentDescription)?.toString()?.trim().orEmpty())

    private fun nfc(t: String) = Normalizer.normalize(t, Normalizer.Form.NFC)

    // লেখা স্ক্রিনে আসা পর্যন্ত অপেক্ষা (সর্বোচ্চ ৬ সেকেন্ড)
    private fun waitFor(match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        repeat(30) {
            nodes().firstOrNull(match)?.let { return it }
            Thread.sleep(200)
        }
        return null
    }

    private fun tap(node: AccessibilityNodeInfo?): Boolean {
        var n = node
        while (n != null && !n.isClickable) n = n.parent
        return n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun tapAny(vararg names: String) = tap(waitFor { n ->
        !n.isEditable && names.any { label(n).equals(nfc(it), true) }
    } ?: nodes().firstOrNull { n ->
        !n.isEditable && names.any { label(n).contains(nfc(it), true) }
    })

    @Volatile private var pending: (() -> String)? = null

    fun confirm(): String {
        val p = pending ?: return "অপেক্ষায় কোনো কাজ নেই"
        pending = null
        front()
        return p()
    }

    fun cancel(): String { pending = null; return "বাতিল করেছি" }

    // কোনো অ্যাপের ভিতরের সার্চে নাম লিখে খোঁজা
    fun search(query: String): String {
        val hasBox = nodes().any { it.isEditable }
        if (!hasBox && !tapAny("Search", "সার্চ", "খুঁজুন", "Ask Meta AI or Search"))
            return "সার্চ বাটন পাইনি"
        waitFor { it.isEditable } ?: return "সার্চ ঘর পাইনি"
        val r = type(query)
        if (Build.VERSION.SDK_INT >= 30) {
            rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.performAction(
                AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return r
    }

    private fun openChat(name: String): Boolean {
        Thread.sleep(1500)
        if (search(name) != "লিখেছি") return false
        val hit = waitFor { !it.isEditable && label(it).contains(nfc(name), true) }
        return tap(hit)
    }

    fun message(name: String, text: String): String {
        if (!openChat(name)) return "$name-এর চ্যাট পাইনি"
        Thread.sleep(1000)
        val box = waitFor { it.isEditable } ?: return "মেসেজের ঘর পাইনি"
        box.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (type(text) != "লিখেছি") return "মেসেজ লিখতে পারিনি"
        val app = rootInActiveWindow?.packageName
        pending = {
            if (rootInActiveWindow?.packageName == app &&
                nodes().any { label(it).contains(nfc(name), true) } &&
                tapAny("Send", "পাঠান")) "পাঠিয়েছি" else "পাঠাতে পারিনি, স্ক্রিন দেখুন"
        }
        return "CONFIRM: $name-কে \"$text\" পাঠাব?"
    }

    fun call(name: String): String {
        if (!openChat(name)) return "$name-কে পাইনি"
        Thread.sleep(1000)
        val app = rootInActiveWindow?.packageName
        pending = {
            if (rootInActiveWindow?.packageName == app &&
                nodes().any { label(it).contains(nfc(name), true) } &&
                tapAny("Voice call", "Audio call", "ভয়েস কল", "অডিও কল"))
                "কল দিচ্ছি" else "কল বাটন পাইনি"
        }
        return "CONFIRM: $name-কে কল দেব?"
    }

    fun playFirst(): String {
        val v = waitFor {
            val l = label(it)
            l.contains("play video", true) || l.contains(nfc("ভিডিও চালান"), true)
        } ?: return "ফলাফল দেখাচ্ছে, ভিডিওতে নিজে চাপ দিন"
        return if (tap(v)) "চালাচ্ছি" else "চালাতে পারিনি"
    }

    // পাসওয়ার্ড ঘর পড়া হয় না
    fun readScreen(): String = nodes().filter { !it.isPassword }
        .map { label(it) }.filter { it.isNotEmpty() }
        .distinct().joinToString("\n").ifEmpty { "স্ক্রিনে পড়ার মতো লেখা পাইনি" }

    fun click(text: String, confirmed: Boolean): String {
        val text = nfc(text)
        if (text.isBlank()) return "কোনটায় চাপব বলুন"
        val all = nodes()
        val target = all.firstOrNull { label(it).equals(text, true) }
            ?: all.firstOrNull { label(it).contains(text, true) }
            ?: return "\"$text\" খুঁজে পাইনি"
        val risky = listOf("send", "পাঠা", "delete", "মুছ", "pay", "পেমেন্ট",
            "buy", "কিনুন", "post", "পোস্ট", "confirm", "নিশ্চিত", "call", "কল").map { nfc(it) }
        if (!confirmed && risky.any { label(target).contains(it, true) }) {
            val name = label(target)
            pending = { click(name, true) }
            return "CONFIRM: \"$name\" চাপব?"
        }
        var n: AccessibilityNodeInfo? = target
        while (n != null && !n.isClickable) n = n.parent
        return if (n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
            "চাপ দিয়েছি" else "চাপ দিতে পারিনি"
    }

    fun type(text: String): String {
        val box = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: nodes().firstOrNull { it.isEditable }
            ?: return "লেখার ঘর পাইনি"
        if (box.isPassword) return "পাসওয়ার্ড নিজে লিখুন"
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return if (box.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
            "লিখেছি" else "লিখতে পারিনি"
    }

    fun scroll(dir: String): String {
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        val low = m.heightPixels * 0.75f
        val high = m.heightPixels * 0.30f
        val path = Path().apply {
            moveTo(x, if (dir == "up") high else low)
            lineTo(x, if (dir == "up") low else high)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 350)).build()
        return if (dispatchGesture(g, null, null)) "স্ক্রল করছি" else "স্ক্রল হয়নি"
    }
}

class RuminBridge(private val web: WebView) {
    private val app: Context = web.context.applicationContext
    private val worker = Executors.newSingleThreadExecutor()

    // কাজ আলাদা থ্রেডে হয়, ফল যায় window.onRumin()-এ
    @JavascriptInterface
    fun run(json: String) {
        worker.execute {
            val result = try {
                val o = JSONObject(json)
                execute(o.getString("action"), o.optString("value"),
                    o.optString("number"), o.optString("app"))
            } catch (e: Exception) {
                "কাজটি হয়নি: ${e.message}"
            }
            web.post {
                web.evaluateJavascript("window.onRumin(${JSONObject.quote(result)})", null)
            }
        }
    }

    private fun execute(action: String, value: String, number: String, target: String): String {
        val s = RuminAgentService.instance
        fun need(block: (RuminAgentService) -> String) =
            s?.let(block) ?: run {
                start(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                "আগে Accessibility চালু করুন"
            }
        fun global(code: Int) = need {
            if (it.performGlobalAction(code)) "হয়েছে" else "হয়নি"
        }
        return when (action) {
            "open_app" -> openApp(value)
            "read_screen" -> need { it.front(); it.readScreen() }
            "click" -> need { it.front(); it.click(value, false) }
            "confirm" -> need { it.confirm() }
            "cancel" -> need { it.cancel() }
            "search" -> need { it.front(); it.search(value) }
            "message" -> need {
                val opened = openApp(target)
                if (opened == "খুলছি") it.message(number, value) else opened
            }
            "call" -> need {
                val opened = openApp(target)
                if (opened == "খুলছি") it.call(number) else opened
            }
            "type" -> need { it.front(); it.type(value) }
            "scroll" -> need { it.front(); it.scroll(value) }
            "back" -> need {
                it.front()
                if (it.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) "হয়েছে" else "হয়নি"
            }
            "home" -> global(AccessibilityService.GLOBAL_ACTION_HOME)
            "recents" -> global(AccessibilityService.GLOBAL_ACTION_RECENTS)
            "notifications" -> global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            "youtube" -> need {
                start(Intent(Intent.ACTION_VIEW, Uri.parse(
                    "https://www.youtube.com/results?search_query=" + Uri.encode(value)))
                    .setPackage("com.google.android.youtube"))
                Thread.sleep(1500)
                it.playFirst()
            }
            "url" -> view(value)
            "dial" -> start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
            "sms" -> start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)))
                .putExtra("sms_body", value))
            "whatsapp" -> view("https://wa.me/$number?text=" + Uri.encode(value))
            "camera" -> start(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            "settings" -> start(Intent(Settings.ACTION_SETTINGS))
            "torch" -> torch(value != "off")
            "volume" -> {
                val a = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                a.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                    if (value == "down") AudioManager.ADJUST_LOWER else AudioManager.ADJUST_RAISE,
                    AudioManager.FLAG_SHOW_UI)
                "হয়েছে"
            }
            else -> "এই কাজটি এখনো যোগ করা হয়নি: $action"
        }
    }

    private fun start(i: Intent): String {
        val c: Context = RuminAgentService.instance ?: app
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "খুলছি"
    }

    private fun view(url: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun openApp(name: String): String {
        if (name.isBlank()) return "অ্যাপের নাম বলুন"
        val bn = mapOf("ইউটিউব" to "YouTube", "ফেসবুক" to "Facebook",
            "হোয়াটসঅ্যাপ" to "WhatsApp", "ইনস্টাগ্রাম" to "Instagram",
            "মেসেঞ্জার" to "Messenger", "ক্রোম" to "Chrome", "ক্যামেরা" to "Camera",
            "গ্যালারি" to "Gallery", "সেটিংস" to "Settings", "জিমেইল" to "Gmail",
            "ম্যাপ" to "Maps", "প্লে স্টোর" to "Play Store")
            .mapKeys { Normalizer.normalize(it.key, Normalizer.Form.NFC) }
        val name = Normalizer.normalize(name.trim(), Normalizer.Form.NFC)
            .let { bn[it] ?: it }
        val pm = app.packageManager
        val apps = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        val hit = apps.firstOrNull { it.loadLabel(pm).toString().equals(name, true) }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().contains(name, true) }
            ?: return "\"$name\" অ্যাপ পাইনি"
        val i = pm.getLaunchIntentForPackage(hit.activityInfo.packageName)
            ?: return "খোলা যাচ্ছে না"
        return start(i)
    }

    private fun torch(on: Boolean): String {
        val c = app.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = c.cameraIdList.firstOrNull {
            c.getCameraCharacteristics(it)
                .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "ফ্ল্যাশ নেই"
        c.setTorchMode(id, on)
        return "হয়েছে"
    }
}
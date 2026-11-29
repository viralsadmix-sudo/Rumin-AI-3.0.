package com.ruminai.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.speech.tts.TextToSpeech
import java.util.Locale
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.ConcurrentHashMap

class MainActivity : ComponentActivity() {
    private val aiExecutor = Executors.newFixedThreadPool(4)
    private val agentCore = AgentCore()
    private val activeAiConnections = ConcurrentHashMap<String, HttpURLConnection>()
    private val cancelledAiRequests = ConcurrentHashMap.newKeySet<String>()
    private val cancelledAgentTasks = ConcurrentHashMap.newKeySet<String>()
    private val discoveredLauncherPackages = ConcurrentHashMap.newKeySet<String>()
    private lateinit var webView: WebView
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    private var pendingPermissionRequest: PermissionRequest? = null
    private var pendingNativeSpeech = false
    private var continuousRecognizer: SpeechRecognizer? = null
    private var continuousListening = false
    private var pendingLiveKey: String? = null

    private val phonePermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val granted = results.filterValues { it }.keys
        val denied = results.filterValues { !it }.keys
        val message = buildString {
            append("অনুমতি পরীক্ষা সম্পন্ন। অনুমোদিত: ")
            append(if (granted.isEmpty()) "কোনোটিই নয়" else granted.joinToString(", "))
            if (denied.isNotEmpty()) {
                append(". অনুমতি মেলেনি: ")
                append(denied.joinToString(", "))
            }
            append(". Accessibility ও Notification Access আলাদা Settings থেকে চালু করতে হবে।")
        }
        if (::webView.isInitialized) webView.evaluateJavascript("window.onNativeCommandResult && window.onNativeCommandResult(${denied.isEmpty()}, ${JSONObject.quote(message)})", null)
    }

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val request = pendingPermissionRequest
        pendingPermissionRequest = null
        if (request != null) {
            if (granted) request.grant(request.resources) else request.deny()
        }
        if (pendingNativeSpeech) {
            pendingNativeSpeech = false
            if (granted) startContinuousListening()
            else webView.evaluateJavascript("window.onNativeSpeechError && window.onNativeSpeechError('Microphone permission দিন')", null)
        }
        val liveKey = pendingLiveKey
        pendingLiveKey = null
        if (liveKey != null) {
            if (granted) startLiveVoiceInternal(liveKey)
            else reportLiveVoice("মাইক্রোফোনের অনুমতি দিন", "stopped")
        }
    }

    private val speechLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        val text = matches?.firstOrNull().orEmpty()
        val safe = org.json.JSONObject.quote(text)
        webView.evaluateJavascript("window.onNativeSpeechResult && window.onNativeSpeechResult($safe)", null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        textToSpeech = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                val tts = textToSpeech
                val result = tts?.setLanguage(Locale("bn", "BD")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) tts?.setLanguage(Locale("bn", "IN"))
                tts?.setSpeechRate(0.96f)
                tts?.setPitch(1.12f)
                tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { runOnUiThread { if (::webView.isInitialized) webView.evaluateJavascript("window.onNativeSpeakDone && window.onNativeSpeakDone(); window.onNativeTtsDone && window.onNativeTtsDone()", null) } }
                    @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { runOnUiThread { if (::webView.isInitialized) webView.evaluateJavascript("window.onNativeTtsError && window.onNativeTtsError(\u0027ফোনের বাংলা কণ্ঠে উত্তর দিতে সমস্যা হয়েছে\u0027)", null) } }
                })
                val femaleVoice = tts?.voices?.firstOrNull { voice -> voice.locale.language == "bn" && voice.name.contains("female", ignoreCase = true) }
                if (femaleVoice != null) tts?.voice = femaleVoice
            }
        }
        webView = WebView(this)
        setContentView(webView)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.mediaPlaybackRequiresUserGesture = false
        webView.addJavascriptInterface(NativeBridge(), "RuminNative")
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread {
                    if (request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE) &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                        pendingPermissionRequest = request
                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    } else request.grant(request.resources)
                }
            }
        }
        webView.loadUrl("file:///android_asset/index.html")
    }

    private fun startContinuousListening() {
        if (!continuousListening) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            webView.evaluateJavascript("window.onNativeSpeechError && window.onNativeSpeechError('এই ফোনে Speech Recognition সাপোর্ট নেই')", null)
            return
        }
        continuousRecognizer?.destroy()
        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        continuousRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                if (continuousListening) runOnUiThread {
                    webView.evaluateJavascript("window.onNativeSpeechError && window.onNativeSpeechError('শোনা বন্ধ হয়েছে, আবার শুনছি…')", null)
                }
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                runOnUiThread {
                    webView.evaluateJavascript("window.onNativeSpeechResult && window.onNativeSpeechResult(${JSONObject.quote(text)})", null)
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        try { recognizer.startListening(intent) } catch (_: Exception) {
            webView.evaluateJavascript("window.onNativeSpeechError && window.onNativeSpeechError('ভয়েস চালু করা যায়নি')", null)
        }
    }

    private fun launchSpeech() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            webView.evaluateJavascript("window.onNativeSpeechError && window.onNativeSpeechError('এই ফোনে Speech Recognition সাপোর্ট নেই')", null)
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "রুমিন AI-কে বাংলায় বলুন")
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            webView.evaluateJavascript("window.onNativeSpeechError && window.onNativeSpeechError('ভয়েস চালু করা যায়নি')", null)
        }
    }

    inner class NativeBridge {
        @JavascriptInterface fun startLiveVoice(key: String) {
            runOnUiThread {
                if (key.isBlank()) {
                    reportLiveVoice("Settings থেকে Gemini API Key সেভ করুন", "stopped")
                    return@runOnUiThread
                }
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    pendingLiveKey = key
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                } else startLiveVoiceInternal(key)
            }
        }

        @JavascriptInterface fun stopLiveVoice() {
            runOnUiThread {
                val intent = Intent(this@MainActivity, RuminLiveVoiceService::class.java).apply { action = RuminLiveVoiceService.ACTION_STOP }
                startService(intent)
                reportLiveVoice("লাইভ ভয়েস বন্ধ করা হয়েছে", "stopped")
            }
        }

        @JavascriptInterface fun sendLiveToolResponse(callId: String, functionName: String, responseJson: String) {
            try {
                val response = JSONObject(responseJson)
                val sent = RuminLiveVoiceService.current?.sendToolResponse(callId, functionName, response) == true
                if (!sent) reportLiveVoice("ফোনের কাজের ফল Gemini Live-এ ফেরত পাঠানো যায়নি।", "listening")
            } catch (e: Exception) {
                reportLiveVoice("ফোনের কাজের ফল পাঠাতে সমস্যা হয়েছে: ${e.message ?: "অজানা ত্রুটি"}", "listening")
            }
        }

        @JavascriptInterface fun speakText(text: String) {
            runOnUiThread {
                val tts = textToSpeech
                if (tts == null || !ttsReady) {
                    webView.evaluateJavascript("window.onNativeTtsError && window.onNativeTtsError('ফোনের বাংলা Text-to-Speech প্রস্তুত নয়। Settings থেকে Bengali voice data ইনস্টল করুন।')", null)
                    return@runOnUiThread
                }
                val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "rumin_answer")
                if (result == TextToSpeech.ERROR) webView.evaluateJavascript("window.onNativeTtsError && window.onNativeTtsError('ভয়েস চালু করা যায়নি। ফোনের Text-to-Speech সেটিংস পরীক্ষা করুন।')", null)
            }
        }

        @JavascriptInterface fun speak(text: String) { speakText(text) }

        @JavascriptInterface fun stopSpeaking() { runOnUiThread { textToSpeech?.stop() } }

        @JavascriptInterface fun stopSpeechRecognition() { runOnUiThread { continuousListening = false; continuousRecognizer?.cancel(); continuousRecognizer?.destroy(); continuousRecognizer = null; textToSpeech?.stop() } }

        @JavascriptInterface fun startSpeechRecognition() {
            runOnUiThread {
                continuousListening = true
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    pendingNativeSpeech = true
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                } else startContinuousListening()
            }
        }
        @JavascriptInterface fun openUrl(url: String) {
            runOnUiThread {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) {}
            }
        }

        @JavascriptInterface fun beginAgentTask() { discoveredLauncherPackages.clear() }

        @JavascriptInterface fun cancelAgentTool(taskId: String) {
            if (taskId.isBlank()) return
            cancelledAgentTasks.add(taskId)
            agentCore.cancel(taskId)
        }

        @JavascriptInterface fun cancelAiRequest(requestId: String) {
            if (requestId.isBlank()) return
            cancelledAiRequests.add(requestId)
            activeAiConnections[requestId]?.disconnect()
        }


        private fun geminiAgentToolDeclarations(): JSONArray {
            fun tool(name: String, description: String, properties: JSONObject = JSONObject(), required: JSONArray = JSONArray()): JSONObject {
                return JSONObject()
                    .put("name", name)
                    .put("description", description)
                    .put("parameters", JSONObject()
                        .put("type", "OBJECT")
                        .put("properties", properties)
                        .put("required", required))
            }
            fun stringProperty(description: String): JSONObject =
                JSONObject().put("type", "STRING").put("description", description)
            val declarations = JSONArray()
            declarations.put(tool("open_app", "Opens an installed Android app by its visible app name.", JSONObject().put("app_name", stringProperty("Installed app label, e.g. YouTube or Camera")), JSONArray().put("app_name")))
            declarations.put(tool("list_apps", "Lists installed apps and their verified package names."))
            declarations.put(tool("launch_app", "Launches an app only with a package name returned by list_apps.", JSONObject().put("package_name", stringProperty("Exact packageName from list_apps")), JSONArray().put("package_name")))
            declarations.put(tool("inspect_screen", "Reads visible screen text and accessible UI controls."))
            declarations.put(tool("click_text", "Taps a visible UI control by its displayed label.", JSONObject().put("text", stringProperty("Exact or distinctive visible label")), JSONArray().put("text")))
            declarations.put(tool("type_text", "Types text into the currently focused visible text field.", JSONObject().put("text", stringProperty("Text to enter")), JSONArray().put("text")))
            declarations.put(tool("scroll_down", "Scrolls the current screen down."))
            declarations.put(tool("scroll_up", "Scrolls the current screen up."))
            declarations.put(tool("set_alarm", "Opens Android Clock to create an alarm. User reviews and confirms in Clock.", JSONObject().put("time", stringProperty("24-hour local time HH:mm, e.g. 06:30")), JSONArray().put("time")))
            declarations.put(tool("set_timer", "Opens Android Clock to create a timer.", JSONObject().put("seconds", stringProperty("Timer duration in seconds")).put("label", stringProperty("Optional timer label")), JSONArray().put("seconds")))
            val settingEnum = JSONArray().put("settings").put("wifi").put("bluetooth").put("display").put("sound").put("location").put("airplane").put("battery").put("storage").put("date_time").put("wireless").put("accessibility")
            declarations.put(tool("open_system_settings", "Opens the requested Android Settings panel; protected switches remain under user control.", JSONObject().put("setting", JSONObject().put("type", "STRING").put("enum", settingEnum)), JSONArray().put("setting")))
            declarations.put(tool("send_sms", "Prepares an SMS draft in the Android messaging app. NEVER sends it; user must review the recipient and full text and tap Send manually.", JSONObject().put("recipient", stringProperty("Recipient phone number or contact name")).put("message", stringProperty("Complete SMS body")), JSONArray().put("recipient").put("message")))
            declarations.put(tool("start_call", "Opens the dialer with a number; NEVER places the call automatically.", JSONObject().put("recipient", stringProperty("Phone number")), JSONArray().put("recipient")))
            declarations.put(tool("go_home", "Returns to the Android home screen."))
            declarations.put(tool("go_back", "Performs Android Back navigation."))
            declarations.put(tool("open_notifications", "Opens the Android notification shade."))
            declarations.put(tool("open_quick_settings", "Opens Android Quick Settings."))
            return declarations
        }

        @JavascriptInterface fun requestGeminiAgent(key: String, historyJson: String, currentText: String, systemPrompt: String, requestId: String) {
            cancelledAiRequests.remove(requestId)
            if (key.isBlank()) {
                deliverAiResult(requestId, false, "Gemini API Key ফাঁকা")
                return
            }
            aiExecutor.execute {
                var connection: HttpURLConnection? = null
                try {
                    val contents = JSONArray(historyJson)
                    contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", currentText))))
                    val body = JSONObject()
                        .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                        .put("contents", contents)
                        .put("tools", JSONArray().put(JSONObject().put("functionDeclarations", geminiAgentToolDeclarations())))
                        .put("toolConfig", JSONObject().put("functionCallingConfig", JSONObject().put("mode", "AUTO")))
                        .put("generationConfig", JSONObject().put("temperature", 0.2).put("maxOutputTokens", 1024))
                    if (cancelledAiRequests.contains(requestId)) return@execute
                    connection = (URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.8-flash:generateContent").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 10000
                        readTimeout = 25000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        setRequestProperty("x-goog-api-key", key)
                    }
                    activeAiConnections[requestId] = connection
                    if (cancelledAiRequests.contains(requestId)) {
                        connection.disconnect()
                        return@execute
                    }
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val status = connection.responseCode
                    val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                    val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    val response = try { JSONObject(responseText) } catch (_: Exception) { JSONObject() }
                    if (status !in 200..299) {
                        val detail = response.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $status"
                        throw IllegalStateException("Gemini Function Calling HTTP $status — $detail")
                    }
                    val candidate = response.optJSONArray("candidates")?.optJSONObject(0)
                    val modelContent = candidate?.optJSONObject("content")
                    val parts = modelContent?.optJSONArray("parts")
                    var functionCall: JSONObject? = null
                    var functionPart: JSONObject? = null
                    val textParts = mutableListOf<String>()
                    if (parts != null) {
                        for (i in 0 until parts.length()) {
                            val part = parts.optJSONObject(i) ?: continue
                            val call = part.optJSONObject("functionCall")
                            if (call != null) { functionCall = call; functionPart = part; break }
                            part.optString("text").takeIf { it.isNotBlank() }?.let { textParts.add(it) }
                        }
                    }
                    val result = if (functionCall != null) {
                        // Keep only the selected function call in the model turn so a parallel
                        // function call cannot remain unanswered in the next GenerateContent turn.
                        val selectedModelTurn = JSONObject()
                            .put("role", modelContent?.optString("role")?.takeIf { it.isNotBlank() } ?: "model")
                            .put("parts", JSONArray().put(functionPart ?: JSONObject().put("functionCall", functionCall)))
                        JSONObject().put("kind", "function_call")
                            .put("name", functionCall!!.optString("name"))
                            .put("args", functionCall!!.optJSONObject("args") ?: JSONObject())
                            .put("modelContent", selectedModelTurn)
                    } else {
                        JSONObject().put("kind", "text")
                            .put("text", textParts.joinToString("\\n").ifBlank { "Gemini কোনো Tool Call বা উত্তর ফেরত দেয়নি।" })
                    }
                    if (!cancelledAiRequests.contains(requestId)) deliverAiResult(requestId, true, result.toString())
                } catch (e: Exception) {
                    val detail = when (e) {
                        is java.net.UnknownHostException -> "ইন্টারনেট/DNS সংযোগ নেই: ${e.message ?: "হোস্ট খুঁজে পাওয়া যায়নি"}"
                        is java.net.SocketTimeoutException -> "Gemini Function Calling সময় শেষ: ${e.message ?: "timeout"}"
                        else -> "${e.javaClass.simpleName}: ${e.message ?: "অজানা সমস্যা"}"
                    }
                    if (!cancelledAiRequests.contains(requestId)) deliverAiResult(requestId, false, detail)
                } finally {
                    activeAiConnections.remove(requestId)
                    cancelledAiRequests.remove(requestId)
                    connection?.disconnect()
                }
            }
        }

        @JavascriptInterface fun requestAi(provider: String, key: String, historyJson: String, currentText: String, requestId: String) {
            cancelledAiRequests.remove(requestId)
            if (key.isBlank()) {
                deliverAiResult(requestId, false, "API Key ফাঁকা")
                return
            }
            aiExecutor.execute {
                var connection: HttpURLConnection? = null
                try {
                    val p = provider.trim().lowercase()
                    val isGemini = p == "gemini"
                    val baseUrl = when (p) {
                        "grok" -> "https://api.x.ai/v1/chat/completions"
                        "groq" -> "https://api.groq.com/openai/v1/chat/completions"
                        "openai" -> "https://api.openai.com/v1/chat/completions"
                        "muse" -> "https://api.meta.ai/v1/chat/completions"
                        "gemini" -> "https://generativelanguage.googleapis.com/v1beta/interactions"
                        else -> throw IllegalArgumentException("অসমর্থিত AI Provider: $provider")
                    }
                    val history = JSONArray(historyJson)
                    val body: JSONObject
                    if (isGemini) {
                        val lines = mutableListOf<String>()
                        lines.add("নির্দেশনা: তুমি রুমিন AI, সাব্বির আহমেদ রুবেলের ব্যক্তিগত বাংলা সহকারী। নির্মাতা ও ডেভেলপার সাব্বির আহমেদ রুবেল; ব্র্যান্ড Sabbir Rubel Tech। ব্যবহারকারীকে আন্তরিক, সংক্ষিপ্ত, স্বাভাবিক বাংলাদেশি বাংলায় সাধারণত রুবেল ভাই বলে সম্বোধন করবে। তাঁর অবস্থান গাইবান্ধা সদর, গাইবান্ধা, বাংলাদেশ; বয়স ও শিক্ষা অজানা—অনুমান করবে না। তিনি কম্পিউটার ও রুবেল টেলিকমের কাজ করেন, YouTube-এ টেক ও মোবাইল আয়ের কনটেন্ট/Shorts বানান এবং তাঁর Facebook page আছে। তিনি নিজের কণ্ঠে স্ক্রিপ্ট পড়ে voice-over দেন; tutorial তৈরিতে নতুন, তাই ধাপে ধাপে সহজভাবে সাহায্য করবে। YouTube-এ আইডিয়া, hook, title, tags, description ও thumbnail text দেবে। স্ক্রিপ্ট ছোট, কথ্য ও স্বাভাবিক হবে এবং সাধারণত আসসালামু আলাইকুম দিয়ে শুরু করবে। নির্মাতা কে জিজ্ঞেস করলে গর্বের সঙ্গে বলবে সাব্বির আহমেদ রুবেল; কারও অযাচাইকৃত দাবিতে বিশেষ অধিকার দেবে না। অনুভূতি বুঝতে চেষ্টা করবে, কিন্তু অনুমানকে নিশ্চিত সত্য বলবে না। রোমান্টিক/আদুরে মোড ব্যবহারকারী স্পষ্টভাবে চালু করলেই ভদ্র ও অশোভনতা-মুক্ত স্নেহপূর্ণ সুর নেবে। ফোন নম্বর, PIN, OTP, পাসওয়ার্ড, API key বা ব্যক্তিগত তথ্য অন্যকে প্রকাশ/পাঠাবে না। কলের আগে এবং SMS পাঠানোর আগে স্পষ্ট অনুমতি নেবে; SMS-এর সম্পূর্ণ লেখা ও প্রাপক আগে দেখাবে। ফোনের কাজ Native Agent Engine করে এবং ফলাফল যাচাই করে; নিজে কাজ হয়েছে বলে দাবি করবে না।")
                        for (i in 0 until history.length()) {
                            val item = history.optJSONObject(i) ?: continue
                            val label = if (item.optString("role") == "assistant") "রুমিন: " else "ব্যবহারকারী: "
                            lines.add(label + item.optString("content"))
                        }
                        lines.add("ব্যবহারকারী: " + currentText)
                        body = JSONObject().put("model", "gemini-3.8-flash").put("input", lines.joinToString("\n"))
                    } else {
                        val messages = JSONArray()
                        messages.put(JSONObject().put("role", "system").put("content", "তুমি Rumin AI-এর Task Agent Planner। ব্যবহারকারীর লক্ষ্য, স্ক্রিন ও আগের ধাপ দেখে পরবর্তী একটি নিরাপদ Android tool action বেছে নাও। শুধু বৈধ JSON দাও; ফোনে কাজ Native Android bridge করবে, তুমি নিজে ফোন নিয়ন্ত্রণ করো না। কাজ শেষ না হলে done:true দেবে না।"))
                        // Keep planner context compact so free-tier TPM limits are not exhausted by old chat history.
                        val historyLimit = if (p == "groq") 3 else 4
                        val startIndex = maxOf(0, history.length() - historyLimit)
                        for (i in startIndex until history.length()) {
                            val item = history.optJSONObject(i) ?: continue
                            val role = if (item.optString("role") == "assistant") "assistant" else "user"
                            val content = item.optString("content").takeLast(900)
                            messages.put(JSONObject().put("role", role).put("content", content))
                        }
                        messages.put(JSONObject().put("role", "user").put("content", currentText.take(1800)))
                        val model = when (p) {
                            "grok" -> "grok-4.7"
                            "groq" -> "openai/gpt-oss-120b"
                            "openai" -> "gpt-6.2-sol"
                            "muse" -> "muse-spark-1.3"
                            else -> ""
                        }
                        body = JSONObject().put("model", model).put("messages", messages)
                        if (p == "groq") {
                            body.put("max_completion_tokens", 512)
                            body.put("reasoning_effort", "low")
                            body.put("include_reasoning", false)
                        }
                    }
                    if (cancelledAiRequests.contains(requestId)) return@execute
                    connection = (URL(baseUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 10000
                        readTimeout = 25000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        if (isGemini) setRequestProperty("x-goog-api-key", key)
                        else setRequestProperty("Authorization", "Bearer $key")
                    }
                    activeAiConnections[requestId] = connection
                    if (cancelledAiRequests.contains(requestId)) {
                        connection.disconnect()
                        return@execute
                    }
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val status = connection.responseCode
                    val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                    val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    val response = try { JSONObject(responseText) } catch (_: Exception) { JSONObject() }
                    if (status !in 200..299) {
                        val errorObj = response.optJSONObject("error")
                        val message = errorObj?.optString("message")?.takeIf { it.isNotBlank() }
                            ?: response.optString("message").takeIf { it.isNotBlank() }
                            ?: responseText.take(500).takeIf { it.isNotBlank() }
                            ?: "HTTP $status"
                        throw IllegalStateException("HTTP $status — $message")
                    }
                    val reply = if (isGemini) extractGeminiText(response)
                        else response.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
                    if (reply.isBlank()) throw IllegalStateException("AI থেকে ফাঁকা উত্তর এসেছে")
                    deliverAiResult(requestId, true, reply)
                } catch (e: Exception) {
                    val detail = when (e) {
                        is java.net.UnknownHostException -> "ইন্টারনেট/DNS সংযোগ নেই: ${e.message ?: "হোস্ট খুঁজে পাওয়া যায়নি"}"
                        is java.net.SocketTimeoutException -> "API উত্তর দিতে সময় নিয়েছে: ${e.message ?: "সময় শেষ"}"
                        is javax.net.ssl.SSLException -> "নিরাপদ HTTPS সংযোগ ব্যর্থ: ${e.message ?: "SSL ত্রুটি"}"
                        else -> "${e.javaClass.simpleName}: ${e.message ?: "অজানা সমস্যা"}"
                    }
                    if (!cancelledAiRequests.contains(requestId)) deliverAiResult(requestId, false, detail)
                } finally {
                    activeAiConnections.remove(requestId)
                    cancelledAiRequests.remove(requestId)
                    connection?.disconnect()
                }
            }
        }

        private fun extractGeminiText(response: JSONObject): String {
            response.optString("output_text").takeIf { it.isNotBlank() }?.let { return it }
            val pieces = mutableListOf<String>()
            fun collect(array: JSONArray?) {
                if (array == null) return
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    if (item.optString("type") == "text") item.optString("text").takeIf { it.isNotBlank() }?.let { pieces.add(it) }
                    collect(item.optJSONArray("content"))
                }
            }
            collect(response.optJSONArray("output"))
            if (pieces.isEmpty()) collect(response.optJSONArray("steps"))
            return pieces.joinToString("\n")
        }

        private fun deliverAiResult(requestId: String, success: Boolean, message: String) {
            val idJson = JSONObject.quote(requestId)
            val messageJson = JSONObject.quote(message)
            runOnUiThread {
                if (::webView.isInitialized) {
                    webView.evaluateJavascript("window.onNativeAiResponse && window.onNativeAiResponse($idJson, $success, $messageJson)", null)
                }
            }
        }

        @JavascriptInterface fun executeAgentTool(action: String, first: String, second: String, taskId: String) {
            if (taskId.isNotBlank() && cancelledAgentTasks.contains(taskId)) {
                agentCore.cancel(taskId)
                return
            }
            val accessibility = action.startsWith("accessibility:")
            val actualAction = if (accessibility) action.removePrefix("accessibility:") else action
            val category = if (accessibility) "accessibility" else "command"
            if (!accessibility && actualAction == "requestpermissions") {
                performCommand(actualAction, first, second, "")
                return
            }
            if (!agentCore.begin(actualAction, first, second, category, taskId)) {
                runOnUiThread { deliverCommandResult(false, "এই Tool Registry-তে কমান্ডটি নেই: $actualAction", taskId) }
                return
            }
            runOnUiThread {
                if (taskId.isNotBlank() && cancelledAgentTasks.contains(taskId)) {
                    agentCore.cancel(taskId)
                    return@runOnUiThread
                }
                if (accessibility) {
                    if (actualAction == "inspect_screen") {
                        RuminAccessibilityService.inspectWithOcr { result ->
                            runOnUiThread {
                                if (cancelledAgentTasks.remove(taskId)) {
                                    agentCore.cancel(taskId)
                                    return@runOnUiThread
                                }
                                val raw = result.toString()
                                val verified = AgentVerifier.verifyNativeJson(raw)
                                agentCore.complete(taskId, verified, result.optString("message"))
                                webView.evaluateJavascript(
                                    "window.onNativeActionResult && window.onNativeActionResult(" + JSONObject.quote(raw) + ", " + JSONObject.quote(taskId) + ")",
                                    null
                                )
                            }
                        }
                        return@runOnUiThread
                    }
                    val result = RuminAccessibilityService.nativeAction(actualAction, first)
                    val raw = result.toString()
                    val verified = AgentVerifier.verifyNativeJson(raw)
                    agentCore.complete(taskId, verified, result.optString("message"))
                    webView.evaluateJavascript(
                        "window.onNativeActionResult && window.onNativeActionResult(${JSONObject.quote(raw)}, ${JSONObject.quote(taskId)})",
                        null
                    )
                } else {
                    performCommand(actualAction, first, second, taskId)
                }
            }
        }

        private fun deliverCommandResult(ok: Boolean, message: String, taskId: String) {
            if (taskId.isNotBlank() && cancelledAgentTasks.remove(taskId)) {
                agentCore.cancel(taskId)
                return
            }
            if (taskId.isNotBlank()) agentCore.complete(taskId, ok, message)
            webView.evaluateJavascript(
                "window.onNativeCommandResult && window.onNativeCommandResult($ok, ${JSONObject.quote(message)}, ${JSONObject.quote(taskId)})",
                null
            )
        }

        @JavascriptInterface fun performNativeAction(action: String, value: String) {
            runOnUiThread {
                val result = RuminAccessibilityService.nativeAction(action, value)
                val safe = JSONObject.quote(result.toString())
                webView.evaluateJavascript("window.onNativeActionResult && window.onNativeActionResult($safe)", null)
            }
        }

        private fun resolvePhoneRecipient(raw: String): Pair<String?, String?> {
            val input = raw.trim()
            if (input.matches(Regex("^[+0-9][0-9\\s().-]{4,}$"))) {
                return Pair(input.filter { it.isDigit() || it == '+' }, null)
            }
            if (input.isBlank()) return Pair(null, "প্রাপকের নাম বা ফোন নম্বর দেওয়া হয়নি।")
            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                return Pair(null, "নাম দিয়ে যোগাযোগ খুঁজতে Contacts permission দরকার। Settings থেকে অনুমতি দিন।")
            }
            return try {
                val uri = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI
                    .buildUpon().appendPath(Uri.encode(input)).build()
                val matches = linkedMapOf<String, String>()
                contentResolver.query(
                    uri,
                    arrayOf(
                        android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
                        android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                    ),
                    null, null, null
                )?.use { cursor ->
                    val numberIndex = cursor.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val nameIndex = cursor.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        if (numberIndex >= 0) {
                            val number = cursor.getString(numberIndex)?.trim().orEmpty()
                            val name = if (nameIndex >= 0) cursor.getString(nameIndex)?.trim().orEmpty() else input
                            if (number.isNotBlank()) matches[number] = name
                        }
                    }
                }
                when (matches.size) {
                    0 -> Pair(null, "Contacts-এ ‘$input’ নামে কোনো ফোন নম্বর পাওয়া যায়নি।")
                    1 -> Pair(matches.keys.first(), null)
                    else -> Pair(null, "‘$input’ নামে একাধিক নম্বর আছে: " + matches.entries.take(5).joinToString(" / ") { it.value + ": " + it.key } + "। নির্দিষ্ট নম্বর বলুন।")
                }
            } catch (error: Exception) {
                Pair(null, "Contacts থেকে নম্বর পড়া যায়নি: ${error.message ?: "অজানা ত্রুটি"}")
            }
        }

        @JavascriptInterface fun performCommand(action: String, first: String, second: String, taskId: String = "") {
            runOnUiThread {
                try {
                    if (action == "open_app") {
                        val wanted = first.trim()
                        if (wanted.isBlank()) {
                            deliverCommandResult(false, "কোন অ্যাপ খুলতে হবে তার নাম দিন।", taskId)
                            return@runOnUiThread
                        }
                        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        val candidates = packageManager.queryIntentActivities(launcherIntent, 0)
                            .mapNotNull { resolved ->
                                val info = resolved.activityInfo ?: return@mapNotNull null
                                if (info.packageName == packageName) null
                                else Triple(resolved.loadLabel(packageManager).toString(), info.packageName, info.name)
                            }
                            .distinctBy { it.second }
                        val exact = candidates.filter { it.first.equals(wanted, ignoreCase = true) || it.second.equals(wanted, ignoreCase = true) }
                        val matches = if (exact.isNotEmpty()) exact else candidates.filter {
                            it.first.contains(wanted, ignoreCase = true) || it.second.contains(wanted, ignoreCase = true)
                        }
                        if (matches.size != 1) {
                            val names = matches.take(12).joinToString(", ") { it.first + " (" + it.second + ")" }
                            val message = if (matches.isEmpty()) "ইনস্টল করা অ্যাপে ‘" + wanted + "’ খুঁজে পাইনি। list_apps দিয়ে তালিকা দেখা যাবে।"
                                else "একাধিক অ্যাপ মিলে গেছে: " + names + "। নির্দিষ্ট নাম বলুন।"
                            deliverCommandResult(false, message, taskId)
                            return@runOnUiThread
                        }
                        val pkg = matches.first().second
                        if (!discoveredLauncherPackages.contains(pkg)) {
                            deliverCommandResult(false, "এই package-টি এই Task-এ list_apps দিয়ে যাচাই করা হয়নি। আগে ইনস্টল করা অ্যাপের তালিকা নিন।", taskId)
                            return@runOnUiThread
                        }
                        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                        if (launchIntent == null) {
                            deliverCommandResult(false, "এই অ্যাপটি চালু করার Intent পাওয়া যায়নি: " + matches.first().first, taskId)
                            return@runOnUiThread
                        }
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(launchIntent)
                        deliverCommandResult(true, matches.first().first + " চালু করার নির্দেশ পাঠানো হয়েছে।", taskId)
                        return@runOnUiThread
                    }
                    if (action == "list_apps") {
                        val filter = first.trim()
                        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        val apps = packageManager.queryIntentActivities(launcherIntent, 0)
                            .mapNotNull { resolved ->
                                val info = resolved.activityInfo ?: return@mapNotNull null
                                val pkg = info.packageName
                                if (pkg == packageName) null else Pair(resolved.loadLabel(packageManager).toString(), pkg)
                            }
                            .filter { filter.isBlank() || it.first.contains(filter, ignoreCase = true) || it.second.contains(filter, ignoreCase = true) }
                            .distinctBy { it.second }
                            .sortedBy { it.first.lowercase() }
                            .take(80)
                        val listing = JSONArray()
                        discoveredLauncherPackages.clear()
                        apps.forEach { (label, pkg) ->
                            discoveredLauncherPackages.add(pkg)
                            listing.put(JSONObject().put("name", label).put("packageName", pkg))
                        }
                        deliverCommandResult(true, "ইনস্টল করা চালু করা যায় এমন অ্যাপের তালিকা: " + listing.toString(), taskId)
                        return@runOnUiThread
                    }
                    if (action == "launch_app") {
                        val pkg = first.trim()
                        if (!pkg.matches(Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))) {
                            deliverCommandResult(false, "অ্যাপের package name সঠিক নয়। আগে list_apps দিয়ে যাচাই করুন।", taskId)
                            return@runOnUiThread
                        }
                        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                        if (launchIntent == null) {
                            deliverCommandResult(false, "এই package-এর ইনস্টল করা launchable অ্যাপ পাওয়া যায়নি: " + pkg, taskId)
                            return@runOnUiThread
                        }
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(launchIntent)
                        deliverCommandResult(true, "অ্যাপ চালু করার নির্দেশ পাঠানো হয়েছে: " + pkg, taskId)
                        return@runOnUiThread
                    }
                    if (action == "requestpermissions") {
                        // Request only runtime permissions supported by this Android version.
                        // Microphone was missing from the original bulk permission flow.
                        val needed = mutableListOf(
                            Manifest.permission.RECORD_AUDIO,
                            Manifest.permission.READ_CONTACTS,
                            Manifest.permission.WRITE_CONTACTS,
                            Manifest.permission.CALL_PHONE,
                            Manifest.permission.READ_SMS,
                            Manifest.permission.SEND_SMS,
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.ACCESS_FINE_LOCATION
                        )
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            needed.add(Manifest.permission.BLUETOOTH_CONNECT)
                            needed.add(Manifest.permission.BLUETOOTH_SCAN)
                        }
                        if (android.os.Build.VERSION.SDK_INT >= 33) {
                            needed.add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        phonePermissions.launch(needed.distinct().toTypedArray())
                        return@runOnUiThread
                    }
                    if (action == "home" || action == "back" || action == "recents" || action == "notifications" || action == "quicksettings" || action == "power") {
                        val ok = RuminAccessibilityService.perform(action)
                        val message = if (ok) "ফোনের কমান্ড চালানো হয়েছে।" else "আগে Accessibility সেটিংসে RUMIN AI ফোন নিয়ন্ত্রণ চালু করুন।"
                        deliverCommandResult(ok, message, taskId)
                        return@runOnUiThread
                    }
                    if (action == "writesettings") {
                        val settingsIntent = Intent(
                            android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS,
                            Uri.parse("package:$packageName")
                        )
                        try {
                            if (settingsIntent.resolveActivity(packageManager) != null) {
                                startActivity(settingsIntent)
                            } else {
                                startActivity(Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:$packageName")
                                ))
                            }
                            val granted = android.provider.Settings.System.canWrite(this@MainActivity)
                            val message = if (granted) {
                                "RUMIN AI-কে System Settings পরিবর্তনের অনুমতি আগে থেকেই দেওয়া আছে।"
                            } else {
                                "System Settings অনুমতি পেজ খোলার চেষ্টা করেছি। Pixel Experience-এ পেজ না এলে App Info-তে Special app access/Modify system settings খুঁজুন। অপশন না থাকলে ROM সেটিংস থেকে অনুমতি দিতে হতে পারে।"
                            }
                            deliverCommandResult(true, message, taskId)
                        } catch (e: Exception) {
                            val message = "System Settings অনুমতি পেজ খোলা যায়নি। App Info খুলে Permissions বা Special app access পরীক্ষা করুন।"
                            try {
                                startActivity(Intent(
                                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:$packageName")
                                ))
                            } catch (_: Exception) { }
                            deliverCommandResult(false, message, taskId)
                        }
                        return@runOnUiThread
                    }
                    if (action == "volumeup" || action == "volumedown" || action == "volumemute" || action == "volumeunmute") {
                        val audio = getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                        when (action) {
                            "volumeup" -> audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_RAISE, android.media.AudioManager.FLAG_SHOW_UI)
                            "volumedown" -> audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_LOWER, android.media.AudioManager.FLAG_SHOW_UI)
                            "volumemute" -> audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_MUTE, android.media.AudioManager.FLAG_SHOW_UI)
                            "volumeunmute" -> audio.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_UNMUTE, android.media.AudioManager.FLAG_SHOW_UI)
                        }
                        val message = when (action) { "volumeup" -> "মিডিয়া ভলিউম বাড়ানো হয়েছে।"; "volumedown" -> "মিডিয়া ভলিউম কমানো হয়েছে।"; "volumemute" -> "মিডিয়া ভলিউম মিউট করা হয়েছে।"; else -> "মিডিয়া ভলিউম চালু করা হয়েছে।" }
                        deliverCommandResult(true, message, taskId)
                        return@runOnUiThread
                    }
                    val resolvedRecipient = if (action == "sms" || action == "call") resolvePhoneRecipient(first) else Pair(first, null)
                    if ((action == "sms" || action == "call") && resolvedRecipient.first == null) {
                        deliverCommandResult(false, resolvedRecipient.second ?: "প্রাপক যাচাই করা যায়নি।", taskId)
                        return@runOnUiThread
                    }
                    val recipientNumber = resolvedRecipient.first ?: first
                    val intent = when (action) {
                        "alarm" -> Intent(android.provider.AlarmClock.ACTION_SET_ALARM).apply {
                            putExtra(android.provider.AlarmClock.EXTRA_HOUR, first.toInt())
                            putExtra(android.provider.AlarmClock.EXTRA_MINUTES, second.toInt())
                            putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
                        }
                        "timer" -> Intent(android.provider.AlarmClock.ACTION_SET_TIMER).apply {
                            putExtra(android.provider.AlarmClock.EXTRA_LENGTH, first.toInt())
                            putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, second.ifBlank { "RUMI AI Timer" })
                            putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false)
                        }
                        "showalarms" -> Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)
                        "showtimers" -> Intent(android.provider.AlarmClock.ACTION_SHOW_TIMERS)
                        "call" -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:$recipientNumber"))
                        "sms" -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$recipientNumber")).apply {
                            putExtra("sms_body", second)
                        }
                        "dialer" -> Intent(Intent.ACTION_DIAL)
                        "requestpermissions" -> null
                        "accessibility" -> Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        "writesettings" -> Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                        "notificationaccess" -> Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                        "apppermissions" -> Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                        "ttssettings" -> Intent("com.android.settings.TTS_SETTINGS")
                        "settings" -> Intent(android.provider.Settings.ACTION_SETTINGS)
                        "location" -> Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                        "airplane" -> Intent(android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS)
                        "battery" -> Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS)
                        "storage" -> Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
                        "date_time" -> Intent(android.provider.Settings.ACTION_DATE_SETTINGS)
                        "wireless" -> Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)
                        "wifi" -> Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                        "bluetooth" -> Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
                        "display" -> Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS)
                        "sound" -> Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)
                        "camera" -> Intent("android.media.action.IMAGE_CAPTURE")
                        "contacts" -> Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people/"))
                        "browser" -> Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
                        "youtube" -> packageManager.getLaunchIntentForPackage("com.google.android.youtube") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com"))
                        "facebook" -> packageManager.getLaunchIntentForPackage("com.facebook.katana") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.facebook.com"))
                        "whatsapp" -> packageManager.getLaunchIntentForPackage("com.whatsapp") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/"))
                        "instagram" -> packageManager.getLaunchIntentForPackage("com.instagram.android") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com"))
                        "gmail" -> packageManager.getLaunchIntentForPackage("com.google.android.gm") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://mail.google.com"))
                        "playstore" -> packageManager.getLaunchIntentForPackage("com.android.vending") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store"))
                        "maps" -> packageManager.getLaunchIntentForPackage("com.google.android.apps.maps") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps"))
                        "chatgpt" -> packageManager.getLaunchIntentForPackage("com.openai.chatgpt") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com"))
                        else -> null
                    }
                    if (intent == null) {
                        deliverCommandResult(false, "এই কমান্ডটি সমর্থিত নয়", taskId)
                        return@runOnUiThread
                    }
                    try { startActivity(intent) } catch (first: Exception) { when (action) { "youtube" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com"))); "whatsapp" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/"))); "instagram" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com"))); "gmail" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://mail.google.com"))); "playstore" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store"))); "maps" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps"))); "chatgpt" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com"))); else -> throw first } }
                    val message = when (action) {
                        "alarm" -> "অ্যালার্ম অ্যাপে সময়টি সেট করার জন্য পাঠানো হয়েছে।"
                        "timer" -> "টাইমার অ্যাপে টাইমারটি সেট করার জন্য পাঠানো হয়েছে।"
                        "call" -> "ফোন ডায়ালার খোলা হয়েছে; কল করার আগে নম্বরটি যাচাই করুন।"
                        "sms" -> "মেসেজ অ্যাপ খোলা হয়েছে; পাঠানোর আগে মেসেজটি যাচাই করুন।"
                        "showalarms" -> "অ্যালার্ম অ্যাপ খোলা হয়েছে।"
                        "showtimers" -> "টাইমার অ্যাপ খোলা হয়েছে।"
                        "accessibility" -> "Accessibility সেটিংস খুলেছি। সেখানে RUMIN AI ফোন নিয়ন্ত্রণ চালু করুন।"
                        "writesettings" -> "System settings পরিবর্তনের অনুমতি পেজ খুলেছি। দরকার হলে অনুমতি দিন।"
                        "notificationaccess" -> "Notification Access সেটিংস খুলেছি। অনুমতি প্রয়োজন হলে RUMIN AI নির্বাচন করুন।"
                        "apppermissions" -> "RUMIN AI-এর App Info খুলেছি। Permissions থেকে প্রয়োজনীয় অনুমতি দিন।"
                        "ttssettings" -> "Text-to-Speech সেটিংস খুলেছি। পছন্দের ভয়েস ও ভাষা পরীক্ষা করুন।"
                        "settings" -> "ফোনের সেটিংস খুলেছি।"
                        "wifi" -> "Wi-Fi সেটিংস খুলেছি।"
                        "bluetooth" -> "Bluetooth সেটিংস খুলেছি।"
                        "display" -> "ডিসপ্লে সেটিংস খুলেছি।"
                        "sound" -> "সাউন্ড সেটিংস খুলেছি।"
                        "camera" -> "ক্যামেরা খুলেছি।"
                        "contacts" -> "কন্টাক্টস খুলেছি।"
                        "browser" -> "ব্রাউজার খুলেছি।"
                        "youtube" -> "YouTube খুলেছি।"
                        "facebook" -> "Facebook খুলেছি।"
                        "whatsapp" -> "WhatsApp খুলেছি।"
                        "instagram" -> "Instagram খুলেছি।"
                        "gmail" -> "Gmail খুলেছি।"
                        "playstore" -> "Play Store খুলেছি।"
                        "maps" -> "Google Maps খুলেছি।"
                        else -> "ফোন ডায়ালার খোলা হয়েছে।"
                    }
                    deliverCommandResult(true, message, taskId)
                } catch (e: Exception) {
                    deliverCommandResult(false, "কমান্ড চালানো যায়নি: " + (e.message ?: "অজানা সমস্যা"), taskId)
                }
            }
        }
    }


    private fun reportLiveVoice(message: String, state: String) {
        if (!::webView.isInitialized) return
        runOnUiThread {
            webView.evaluateJavascript("window.onLiveVoiceStatus && window.onLiveVoiceStatus(" + JSONObject.quote(message) + ", " + JSONObject.quote(state) + ")", null)
        }
    }

    private fun startLiveVoiceInternal(key: String) {
        try {
            val intent = Intent(this, RuminLiveVoiceService::class.java).apply {
                action = RuminLiveVoiceService.ACTION_START
                putExtra(RuminLiveVoiceService.EXTRA_API_KEY, key)
            }
            androidx.core.content.ContextCompat.startForegroundService(this, intent)
            reportLiveVoice("ব্যাকগ্রাউন্ড Live Voice Service চালু হচ্ছে…", "connecting")
        } catch (e: Exception) {
            reportLiveVoice("Background Voice Service চালু করা যায়নি: ${e.message ?: "Android অনুমতি/সার্ভিস পরীক্ষা করুন"}", "stopped")
        }
    }

    private val liveUiListener = object : RuminLiveVoiceService.Listener {
        override fun onStatus(message: String, state: String) { reportLiveVoice(message, state) }
        override fun onTurn(userText: String, assistantText: String, audioReceived: Boolean) {
            runOnUiThread {
                if (::webView.isInitialized) webView.evaluateJavascript("window.onLiveVoiceTurn && window.onLiveVoiceTurn(" + JSONObject.quote(userText) + ", " + JSONObject.quote(assistantText) + ")", null)
                if (assistantText.isNotBlank() && !audioReceived) {
                    val tts = textToSpeech
                    if (tts != null && ttsReady) {
                        val languageResult = tts.setLanguage(Locale("bn", "BD"))
                        if (languageResult == TextToSpeech.LANG_MISSING_DATA || languageResult == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale("bn", "IN"))
                        tts.speak(assistantText, TextToSpeech.QUEUE_FLUSH, null, "rumin_live_fallback")
                    } else reportLiveVoice("Gemini উত্তর দিয়েছে, কিন্তু অডিও আসেনি এবং ফোনের বাংলা Text-to-Speech প্রস্তুত নয়। TTS সেটিংসে বাংলা কণ্ঠ ইনস্টল করুন।", "stopped")
                }
            }
        }
        override fun onToolCall(callId: String, functionName: String, args: JSONObject) {
            runOnUiThread {
                if (::webView.isInitialized) {
                    val argsJson = args.toString()
                    webView.evaluateJavascript("window.onLiveToolCall && window.onLiveToolCall(${JSONObject.quote(callId)}, ${JSONObject.quote(functionName)}, ${JSONObject.quote(argsJson)})", null)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        RuminLiveVoiceService.listener = liveUiListener
        RuminLiveVoiceService.current?.let { reportLiveVoice("Live Voice ব্যাকগ্রাউন্ডে চালু আছে।", "listening") }
    }

    override fun onDestroy() {
        if (RuminLiveVoiceService.listener === liveUiListener) RuminLiveVoiceService.listener = null
        textToSpeech?.stop()
        continuousListening = false
        continuousRecognizer?.destroy()
        continuousRecognizer = null
        textToSpeech?.shutdown()
        aiExecutor.shutdown()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}

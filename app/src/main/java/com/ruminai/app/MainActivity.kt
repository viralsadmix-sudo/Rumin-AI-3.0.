package com.ruminai.app

import android.Manifest
import android.app.role.RoleManager
import android.os.Build
import android.provider.Settings
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.hardware.camera2.CameraManager
import android.view.KeyEvent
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
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import com.ruminai.app.core.FastIntentRouter
import com.ruminai.app.agent.AgentJobManager
import com.ruminai.app.safety.SafeCommunicationDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val aiExecutor = Executors.newFixedThreadPool(3)
    private val activeAiConnections = ConcurrentHashMap<String, HttpURLConnection>()
    private val cancelledAiRequests = ConcurrentHashMap.newKeySet<String>()
    private val agentCore by lazy { AgentCore(applicationContext).also { it.markInterruptedTasks() } }
    private val fastIntentRouter by lazy { FastIntentRouter(applicationContext) }
    private val projectWorkspace by lazy { ProjectWorkspace(applicationContext) }
    private val safeCommunicationDispatcher by lazy { SafeCommunicationDispatcher(applicationContext) }
    private lateinit var webView: WebView
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady = false
    @Volatile private var ttsGeneration = 0
    private var pendingPermissionRequest: PermissionRequest? = null
    private var pendingNativeSpeech = false
    private var continuousRecognizer: SpeechRecognizer? = null
    private var continuousListening = false
    private var pendingLiveKey: String? = null
    @Volatile private var liveVoiceEnabled = false
    private var pendingFlashlightEnabled: Boolean? = null
    private var pendingFlashlightTaskId: String = ""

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
        if (liveKey != null && liveVoiceEnabled) {
            if (granted) startLiveVoiceInternal(liveKey)
            else { liveVoiceEnabled = false; reportLiveVoice("মাইক্রোফোনের অনুমতি দিন", "stopped") }
        }
    }

    private val homeRoleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val isDefault = isRuminDefaultLauncher()
        if (::webView.isInitialized) {
            webView.evaluateJavascript("window.onRuminLauncherStatus && window.onRuminLauncherStatus($isDefault)", null)
            if (!isDefault) {
                webView.evaluateJavascript("window.onRuminLauncherError && window.onRuminLauncherError('Android-এর Default Home নির্বাচন সম্পন্ন হয়নি। তালিকা থেকে Rumin AI নির্বাচন করে Always/সর্বদা চাপুন।')", null)
            }
        }
    }

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val enabled = pendingFlashlightEnabled
        val taskId = pendingFlashlightTaskId
        pendingFlashlightEnabled = null
        pendingFlashlightTaskId = ""
        if (enabled != null) {
            if (granted) applyFlashlight(enabled, taskId)
            else deliverJsCommandResult(false, "ফ্ল্যাশলাইট ব্যবহারের জন্য Camera permission দিতে হবে।", taskId)
        }
    }

    // Opens Android's system document picker only after an explicit user tap.
    // Rumin reads metadata for the selected item; it does not upload or retain the URI.
    private var pendingMediaCategory = "files"
    private val mediaPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            if (::webView.isInitialized) webView.evaluateJavascript("window.onRuminMediaPickCancelled && window.onRuminMediaPickCancelled()", null)
        } else {
            var displayName = "নাম পাওয়া যায়নি"
            var sizeBytes = -1L
            try {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (nameIndex >= 0) displayName = cursor.getString(nameIndex) ?: displayName
                        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) sizeBytes = cursor.getLong(sizeIndex)
                    }
                }
            } catch (_: Exception) {}
            val payload = JSONObject()
                .put("category", pendingMediaCategory)
                .put("name", displayName)
                .put("mime", contentResolver.getType(uri).orEmpty())
                .put("size", sizeBytes)
            if (::webView.isInitialized) {
                webView.evaluateJavascript("window.onRuminMediaPicked && window.onRuminMediaPicked(${JSONObject.quote(payload.toString())})", null)
            }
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
                val bengaliVoices = tts?.voices.orEmpty().filter { it.locale.language.equals("bn", ignoreCase = true) }
                // Prefer an explicitly female Bengali voice when the installed TTS engine exposes one.
                val femaleVoice = bengaliVoices.firstOrNull { voice ->
                    val id = voice.name.lowercase()
                    id.contains("female") || id.contains("fem") || id.contains("bnf") || id.contains("woman")
                }
                val chosenVoice = femaleVoice ?: bengaliVoices.firstOrNull { it.locale.country.equals("BD", true) }
                    ?: bengaliVoices.firstOrNull { it.locale.country.equals("IN", true) }
                if (chosenVoice != null) {
                    tts?.voice = chosenVoice
                    tts?.setLanguage(chosenVoice.locale)
                } else {
                    val result = tts?.setLanguage(Locale("bn", "BD")) ?: TextToSpeech.LANG_NOT_SUPPORTED
                    if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) tts?.setLanguage(Locale("bn", "IN"))
                }
                tts?.setSpeechRate(0.94f)
                tts?.setPitch(1.08f)
                tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { runOnUiThread { if (::webView.isInitialized) webView.evaluateJavascript("window.setAvatarSpeaking && window.setAvatarSpeaking(true)", null) } }
                    override fun onDone(utteranceId: String?) { runOnUiThread { if (::webView.isInitialized) webView.evaluateJavascript("window.setAvatarSpeaking && window.setAvatarSpeaking(false); window.onNativeSpeakDone && window.onNativeSpeakDone(); window.onNativeTtsDone && window.onNativeTtsDone()", null) } }
                    @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { runOnUiThread { if (::webView.isInitialized) webView.evaluateJavascript("window.setAvatarSpeaking && window.setAvatarSpeaking(false); window.onNativeTtsError && window.onNativeTtsError(\u0027ফোনের বাংলা কণ্ঠে উত্তর দিতে সমস্যা হয়েছে\u0027)", null) } }
                })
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

    private fun ruminApiKeySecret(): SecretKey {
        val alias = "rumin_api_keys_aes_v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun storeRuminApiKey(provider: String, value: String) {
        require(provider in setOf("gemini", "grok", "groqcloud", "openai", "muse", "github"))
        val prefs = getSharedPreferences("rumin_secure_api_keys", MODE_PRIVATE)
        if (value.isBlank()) {
            prefs.edit().remove(provider).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, ruminApiKeySecret())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        prefs.edit().putString(provider, Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }

    private fun readRuminApiKey(provider: String): String {
        require(provider in setOf("gemini", "grok", "groqcloud", "openai", "muse", "github"))
        val encoded = getSharedPreferences("rumin_secure_api_keys", MODE_PRIVATE).getString(provider, null) ?: return ""
        return try {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            if (packed.size <= 12) return ""
            val iv = packed.copyOfRange(0, 12)
            val encrypted = packed.copyOfRange(12, packed.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, ruminApiKeySecret(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) { "" }
    }

    private fun showDeveloperPreview(html: String, taskId: String) {
        if (!::webView.isInitialized) {
            deliverJsCommandResult(false, "Preview WebView প্রস্তুত নয়।", taskId)
            return
        }
        runOnUiThread {
            webView.evaluateJavascript(
                "window.showDeveloperPreview && window.showDeveloperPreview(${JSONObject.quote(html)})"
            ) {
                deliverJsCommandResult(true, "তৈরি করা Web Page-এর Preview দেখানো হয়েছে।", taskId)
            }
        }
    }

    private fun performProjectWorkspaceAction(action: String, argsJson: String, taskId: String) {
        aiExecutor.execute {
            val result = try {
                projectWorkspace.execute(action, JSONObject(argsJson.ifBlank { "{}" }))
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("message", e.message ?: "Project Workspace ব্যর্থ হয়েছে।")
            }
            val ok = result.optBoolean("ok", false)
            if (!ok) {
                runOnUiThread { deliverJsCommandResult(false, result.optString("message", "Project Workspace ব্যর্থ হয়েছে।"), taskId) }
                return@execute
            }
            if (action == "project_preview") {
                val html = result.optString("html")
                runOnUiThread { showDeveloperPreview(html, taskId) }
            } else {
                val payload = JSONObject(result.toString())
                runOnUiThread {
                    webView.evaluateJavascript(
                        "window.onNativeProjectWorkspaceResult && window.onNativeProjectWorkspaceResult(${JSONObject.quote(payload.toString())}, ${JSONObject.quote(taskId)})",
                        null
                    )
                }
            }
        }
    }

    private fun deliverJsCommandResult(ok: Boolean, message: String, taskId: String) {
        if (!::webView.isInitialized) return
        runOnUiThread {
            webView.evaluateJavascript(
                "window.onNativeCommandResult && window.onNativeCommandResult($ok, ${JSONObject.quote(message)}, ${JSONObject.quote(taskId)})",
                null
            )
        }
    }

    private fun requestFlashlight(enabled: Boolean, taskId: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            applyFlashlight(enabled, taskId)
        } else {
            pendingFlashlightEnabled = enabled
            pendingFlashlightTaskId = taskId
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun applyFlashlight(enabled: Boolean, taskId: String) {
        try {
            val manager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraId == null) {
                deliverJsCommandResult(false, "এই ফোনে LED ফ্ল্যাশলাইট পাওয়া যায়নি।", taskId)
                return
            }
            manager.setTorchMode(cameraId, enabled)
            deliverJsCommandResult(true, if (enabled) "ফ্ল্যাশলাইট চালু করেছি।" else "ফ্ল্যাশলাইট বন্ধ করেছি।", taskId)
        } catch (e: Exception) {
            deliverJsCommandResult(false, "ফ্ল্যাশলাইট নিয়ন্ত্রণ করা যায়নি: ${e.message ?: "Android অনুমতি পরীক্ষা করুন"}", taskId)
        }
    }

    private fun batterySummary(): String {
        val battery = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return "ব্যাটারির তথ্য পাওয়া যায়নি।"
        val level = battery.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = battery.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val percent = if (level >= 0) (level * 100 / scale) else -1
        val status = battery.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
        val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
            status == android.os.BatteryManager.BATTERY_STATUS_FULL
        val health = when (battery.getIntExtra(android.os.BatteryManager.EXTRA_HEALTH, -1)) {
            android.os.BatteryManager.BATTERY_HEALTH_OVERHEAT -> "অতিরিক্ত গরম"
            android.os.BatteryManager.BATTERY_HEALTH_DEAD -> "ব্যাটারি ত্রুটি"
            else -> "স্বাভাবিক"
        }
        return if (percent >= 0) "ব্যাটারি ${percent}%। ${if (charging) "চার্জ হচ্ছে" else "চার্জ হচ্ছে না"}। অবস্থা: $health।"
            else "ব্যাটারির শতাংশ পড়া যায়নি।"
    }

    private fun recentNotificationsSummary(): String {
        if (!RuminNotificationListenerService.hasAccess(this)) {
            return "Notification Access চালু নেই। Settings-এর Notification Access থেকে RUMIN AI-কে অনুমতি দিন।"
        }
        val items = RuminNotificationListenerService.snapshot(10)
        if (items.length() == 0) return "সাম্প্রতিক কোনো নোটিফিকেশন পাওয়া যায়নি।"
        val lines = mutableListOf<String>()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val packageName = item.optString("app")
            val appName = try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
            } catch (_: Exception) { packageName }
            val title = item.optString("title").ifBlank { appName }
            val body = item.optString("text")
            lines.add("$appName — $title${if (body.isNotBlank()) ": $body" else ""}")
        }
        return "সাম্প্রতিক নোটিফিকেশন (শুধু এই ডিভাইসের অস্থায়ী মেমোরি থেকে):\n" + lines.joinToString("\n")
    }

    private fun dispatchMediaCommand(action: String): Boolean {
        val keyCode = when (action) {
            "media_play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "media_next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "media_previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return false
        }
        val audio = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return true
    }

    private fun isRuminDefaultLauncher(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_HOME) == true
            } else {
                val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo?.packageName == packageName
            }
        } catch (_: Exception) { false }
    }

    inner class NativeBridge {
        @JavascriptInterface fun isDefaultLauncher(): Boolean = isRuminDefaultLauncher()

        @JavascriptInterface fun saveAgentTaskSnapshot(
            taskId: String,
            goal: String,
            state: String,
            planJson: String,
            stepsJson: String,
            result: String
        ): Boolean = agentCore.saveTaskSnapshot(taskId, goal, state, planJson, stepsJson, result)

        @JavascriptInterface fun getRecoverableAgentTasks(): String =
            agentCore.recoverableTasks()

        @JavascriptInterface fun getAgentTaskHistory(): String =
            agentCore.taskHistory()

        @JavascriptInterface fun requestDefaultLauncher() {
            runOnUiThread {
                try {
                    if (isRuminDefaultLauncher()) {
                        webView.evaluateJavascript("window.onRuminLauncherStatus && window.onRuminLauncherStatus(true)", null)
                        return@runOnUiThread
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val roleManager = getSystemService(RoleManager::class.java)
                        if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_HOME)) {
                            homeRoleRequest.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME))
                        } else {
                            openHomeRoleSettings()
                        }
                    } else {
                        openHomeRoleSettings()
                    }
                } catch (error: Exception) {
                    val message = JSONObject.quote(error.message ?: "Default Launcher নির্বাচন করা যায়নি")
                    webView.evaluateJavascript("window.onRuminLauncherError && window.onRuminLauncherError($message)", null)
                }
            }
        }

        private fun openHomeRoleSettings() {
            val homeSettings = Intent(Settings.ACTION_HOME_SETTINGS)
            if (homeSettings.resolveActivity(packageManager) != null) {
                startActivity(homeSettings)
                return
            }
            val defaultAppsSettings = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
            if (defaultAppsSettings.resolveActivity(packageManager) != null) {
                startActivity(defaultAppsSettings)
                return
            }
            throw IllegalStateException("এই Android সংস্করণে Default Home সেটিংস খুঁজে পাওয়া যায়নি")
        }

        @JavascriptInterface fun listInstalledApps(): String {
            return try {
                val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val apps = packageManager.queryIntentActivities(launcherIntent, 0)
                    .mapNotNull { info ->
                        val activity = info.activityInfo ?: return@mapNotNull null
                        val appPackage = activity.packageName
                        if (appPackage == packageName) return@mapNotNull null
                        JSONObject()
                            .put("label", info.loadLabel(packageManager).toString())
                            .put("packageName", appPackage)
                    }
                    .distinctBy { it.optString("packageName") }
                    .sortedBy { it.optString("label").lowercase(Locale.ROOT) }
                JSONArray(apps).toString()
            } catch (_: Exception) { "[]" }
        }

        @JavascriptInterface fun launchInstalledApp(packageName: String): Boolean {
            val target = packageName.trim()
            if (target.isBlank() || target.length > 200) return false
            val launchIntent = try { packageManager.getLaunchIntentForPackage(target) } catch (_: Exception) { null }
                ?: return false
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runOnUiThread {
                try { startActivity(launchIntent) } catch (_: Exception) { }
            }
            return true
        }

        @JavascriptInterface fun routeFastIntent(rawInput: String): String {
            return try {
                when (val result = fastIntentRouter.evaluate(rawInput)) {
                    is FastIntentRouter.RouteResult.ExecutedLocally ->
                        JSONObject().put("route", "local").put("ok", result.success).put("message", result.message).toString()
                    FastIntentRouter.RouteResult.ForwardToCloudAI ->
                        JSONObject().put("route", "cloud").toString()
                }
            } catch (e: Exception) {
                JSONObject().put("route", "cloud").put("reason", e.message ?: "local route unavailable").toString()
            }
        }

        @JavascriptInterface fun saveApiKey(provider: String, value: String): Boolean {
            return try { storeRuminApiKey(provider, value); true } catch (_: Exception) { false }
        }

        @JavascriptInterface fun getApiKey(provider: String): String {
            return try { readRuminApiKey(provider) } catch (_: Exception) { "" }
        }


        @JavascriptInterface fun saveGithubToken(value: String): Boolean {
            return try {
                if (value.isBlank() || value.length > 500) return false
                storeRuminApiKey("github", value.trim())
                true
            } catch (_: Exception) { false }
        }

        @JavascriptInterface fun githubConnected(): Boolean = readRuminApiKey("github").isNotBlank()

        private fun performGithubAction(action: String, argsJson: String, taskId: String) {
            aiExecutor.execute {
                val result = try {
                    val args = JSONObject(argsJson.ifBlank { "{}" })
                    if (action == "preview_html") {
                        val html = args.optString("html")
                        if (html.isBlank()) throw IllegalArgumentException("Preview HTML খালি।")
                        showDeveloperPreview(html, taskId)
                        return@execute
                    }
                    RuminGithubDeveloperEngine().execute(action, args, readRuminApiKey("github"))
                } catch (e: Exception) {
                    JSONObject().put("ok", false).put("message", e.message ?: "GitHub action ব্যর্থ হয়েছে")
                }
                val ok = result.optBoolean("ok", result.optInt("_http_status", 0) in 200..299)
                val message = if (ok) "GitHub $action সফল: " + result.toString().take(3500)
                              else "GitHub $action ব্যর্থ: " + result.optString("message", result.toString()).take(1200)
                deliverJsCommandResult(ok, message, taskId)
            }
        }

        @JavascriptInterface fun clearApiKeys() {
            getSharedPreferences("rumin_secure_api_keys", MODE_PRIVATE).edit().clear().apply()
        }

        @JavascriptInterface fun startLiveVoice(key: String) {
            runOnUiThread {
                val secureKey = readRuminApiKey("gemini").ifBlank { key }
                if (secureKey.isBlank()) {
                    reportLiveVoice("Settings থেকে Gemini API Key সেভ করুন", "stopped")
                    return@runOnUiThread
                }
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    pendingLiveKey = secureKey
                    micPermission.launch(Manifest.permission.RECORD_AUDIO)
                } else startLiveVoiceInternal(secureKey)
            }
        }

        @JavascriptInterface fun stopLiveVoice() {
            runOnUiThread {
                liveVoiceEnabled = false
                pendingLiveKey = null
                ttsGeneration++
                textToSpeech?.stop()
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
                val generation = ++ttsGeneration
                val result = tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "rumin_answer_$generation")
                if (result == TextToSpeech.ERROR) webView.evaluateJavascript("window.onNativeTtsError && window.onNativeTtsError('ভয়েস চালু করা যায়নি। ফোনের Text-to-Speech সেটিংস পরীক্ষা করুন।')", null)
            }
        }

        @JavascriptInterface fun speak(text: String) { speakText(text) }

        @JavascriptInterface fun stopSpeaking() { runOnUiThread { ttsGeneration++; textToSpeech?.stop() } }

        @JavascriptInterface fun stopSpeechRecognition() { runOnUiThread { continuousListening = false; continuousRecognizer?.cancel(); continuousRecognizer?.destroy(); continuousRecognizer = null; ttsGeneration++; textToSpeech?.stop() } }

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

        @JavascriptInterface fun openMediaPicker(category: String) {
            val safeCategory = category.trim().lowercase().take(24)
            val mimeTypes = when (safeCategory) {
                "images" -> arrayOf("image/*")
                "videos" -> arrayOf("video/*")
                "audio" -> arrayOf("audio/*")
                "documents" -> arrayOf(
                    "application/pdf", "text/plain", "application/msword",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                    "application/vnd.ms-excel",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/vnd.ms-powerpoint",
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                )
                else -> arrayOf("*/*")
            }
            runOnUiThread {
                try {
                    pendingMediaCategory = safeCategory
                    mediaPicker.launch(mimeTypes)
                } catch (error: Exception) {
                    val message = JSONObject.quote(error.message ?: "ফাইল পিকার খোলা যায়নি।")
                    webView.evaluateJavascript("window.onRuminMediaPickerError && window.onRuminMediaPickerError($message)", null)
                }
            }
        }

        @JavascriptInterface fun cancelAgentExecution() {
            AgentJobManager.stopCurrentTask()
        }

        @JavascriptInterface fun cancelAiRequest(requestId: String) {
            if (requestId.isBlank()) return
            cancelledAiRequests.add(requestId)
            activeAiConnections.remove(requestId)?.let { connection ->
                try { connection.disconnect() } catch (_: Exception) { }
            }
        }

        @JavascriptInterface fun requestAi(provider: String, key: String, historyJson: String, currentText: String, requestId: String) {
            val providerId = when (provider.trim().lowercase()) { "groq", "muse" -> "groqcloud"; else -> provider.trim().lowercase() }
            val effectiveKey = readRuminApiKey(providerId).ifBlank { key }
            if (effectiveKey.isBlank()) {
                deliverAiResult(requestId, false, "API Key ফাঁকা")
                return
            }
            cancelledAiRequests.remove(requestId)
            aiExecutor.execute {
                var connection: HttpURLConnection? = null
                try {
                    if (cancelledAiRequests.contains(requestId)) return@execute
                    val p = provider.trim().lowercase()
                    val isGemini = p == "gemini"
                    val baseUrl = when (p) {
                        "grok" -> "https://api.x.ai/v1/chat/completions"
                        "groq" -> "https://api.groq.com/openai/v1/chat/completions"
                        "openai" -> "https://api.openai.com/v1/chat/completions"
                        // Muse Spark is exposed here as a Groq-hosted model; it uses the user's Groq API key.
                        "muse" -> "https://api.groq.com/openai/v1/chat/completions"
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
                        val historyLimit = if (p == "groq" || p == "muse") 3 else 4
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
                            "muse" -> "meta-models/muse-spark-open"
                            else -> ""
                        }
                        body = JSONObject().put("model", model).put("messages", messages)
                        if (p == "groq" || p == "muse") {
                            body.put("max_completion_tokens", 512)
                        }
                        if (p == "groq") {
                            body.put("reasoning_effort", "low")
                            body.put("include_reasoning", false)
                        }
                    }
                    val activeConnection = (URL(baseUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 12000
                        readTimeout = 35000
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                        if (isGemini) setRequestProperty("x-goog-api-key", effectiveKey)
                        else setRequestProperty("Authorization", "Bearer $effectiveKey")
                    }
                    connection = activeConnection
                    activeAiConnections[requestId] = activeConnection
                    if (cancelledAiRequests.contains(requestId)) {
                        activeConnection.disconnect()
                        return@execute
                    }
                    activeConnection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    if (cancelledAiRequests.contains(requestId)) return@execute
                    val status = activeConnection.responseCode
                    val stream = if (status in 200..299) activeConnection.inputStream else activeConnection.errorStream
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
                    if (!cancelledAiRequests.contains(requestId)) deliverAiResult(requestId, true, reply)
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
                    val type = item.optString("type").lowercase()
                    val text = item.optString("text").takeIf { it.isNotBlank() }
                    if (text != null && (type.contains("text") || type == "message" || type == "output")) pieces.add(text)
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
            val accessibility = action.startsWith("accessibility:")
            val actualAction = if (accessibility) action.removePrefix("accessibility:") else action
            val category = if (accessibility) "accessibility" else "command"
            if (!accessibility && actualAction == "requestpermissions") {
                performCommand(actualAction, first, second, "")
                return
            }
            if (actualAction == "github") {
                performGithubAction(first, second, taskId)
                return
            }
            if (actualAction.startsWith("project_")) {
                performProjectWorkspaceAction(actualAction, first, taskId)
                return
            }
            if (!agentCore.begin(actualAction, first, second, category, taskId)) {
                runOnUiThread { deliverCommandResult(false, "এই Tool Registry-তে কমান্ডটি নেই: $actualAction", taskId) }
                return
            }
            if (accessibility) {
                val job = AgentJobManager.startNewTask(taskId) {
                    withContext(Dispatchers.Main.immediate) {
                        if (!AgentJobManager.isTaskAlive()) return@withContext
                        val result = RuminAccessibilityService.nativeAction(actualAction, first, taskAware = true)
                        val raw = result.toString()
                        val verified = AgentVerifier.verifyNativeJson(raw)
                        agentCore.complete(taskId, verified, result.optString("message"))
                        webView.evaluateJavascript(
                            "window.onNativeActionResult && window.onNativeActionResult(${JSONObject.quote(raw)}, ${JSONObject.quote(taskId)})",
                            null
                        )
                    }
                }
                // A cancelled coroutine may never enter its action block; always close
                // the matching AgentCore record so cancelled tasks cannot leak as running.
                job.invokeOnCompletion { cause ->
                    if (cause is java.util.concurrent.CancellationException) {
                        agentCore.complete(taskId, false, "Agent task cancelled")
                    }
                }
            } else {
                runOnUiThread { performCommand(actualAction, first, second, taskId) }
            }
        }

        private fun deliverCommandResult(ok: Boolean, message: String, taskId: String) {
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

        @JavascriptInterface fun performCommand(action: String, first: String, second: String, taskId: String = "") {
            runOnUiThread {
                try {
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
                    if (action == "flashlighton" || action == "flashlightoff") {
                        requestFlashlight(action == "flashlighton", taskId)
                        return@runOnUiThread
                    }
                    if (action == "battery" || action == "readnotifications" || action == "briefing") {
                        val accessMissing = action != "battery" && !RuminNotificationListenerService.hasAccess(this@MainActivity)
                        if (accessMissing) {
                            try { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (_: Exception) { }
                            deliverCommandResult(false, "নোটিফিকেশন পড়তে Settings-এর Notification Access-এ RUMIN AI চালু করুন। অনুমতি দেওয়ার পর আবার বলুন।", taskId)
                            return@runOnUiThread
                        }
                        val message = when (action) {
                            "battery" -> batterySummary()
                            "readnotifications" -> recentNotificationsSummary()
                            else -> batterySummary() + "\n" + recentNotificationsSummary()
                        }
                        deliverCommandResult(true, message, taskId)
                        return@runOnUiThread
                    }
                    if (action == "media_play_pause" || action == "media_next" || action == "media_previous") {
                        val ok = dispatchMediaCommand(action)
                        val message = if (ok) when (action) {
                            "media_play_pause" -> "গান চালু বা বিরতি দেওয়ার নির্দেশ পাঠিয়েছি।"
                            "media_next" -> "পরের গান চালানোর নির্দেশ পাঠিয়েছি।"
                            else -> "আগের গান চালানোর নির্দেশ পাঠিয়েছি।"
                        } else "কোনো সক্রিয় Media Session পাওয়া যায়নি। আগে একটি গান চালু করুন।"
                        deliverCommandResult(ok, message, taskId)
                        return@runOnUiThread
                    }
                    if (action == "call") {
                        // Native confirmation is independent of the JavaScript planner.
                        // Even a direct bridge invocation must show the target number before opening the dialer.
                        android.app.AlertDialog.Builder(this@MainActivity)
                            .setTitle("কল করার আগে নিশ্চিত করুন")
                            .setMessage("এই নম্বরে ডায়ালার খুলব?\n\n$first\n\nRumin নিজে কল করবে না; ডায়ালারে আপনি নম্বর যাচাই করে Call চাপবেন।")
                            .setNegativeButton("বাতিল") { _, _ ->
                                deliverCommandResult(false, "কলের অনুরোধ বাতিল করা হয়েছে।", taskId)
                            }
                            .setPositiveButton("ডায়ালার খুলুন") { _, _ ->
                                val opened = safeCommunicationDispatcher.openDialerSafely(first)
                                deliverCommandResult(opened, if (opened) "ডায়ালার খুলেছি। নম্বর যাচাই করে আপনি নিজে কল করুন।" else "নম্বরটি সঠিক নয় অথবা ডায়ালার খোলা যায়নি।", taskId)
                            }
                            .setOnCancelListener { deliverCommandResult(false, "কলের অনুরোধ বাতিল করা হয়েছে।", taskId) }
                            .show()
                        return@runOnUiThread
                    }
                    if (action == "sms") {
                        // Show the complete recipient and message natively before creating a draft.
                        android.app.AlertDialog.Builder(this@MainActivity)
                            .setTitle("SMS পাঠানোর আগে যাচাই করুন")
                            .setMessage("প্রাপক: $first\n\nমেসেজ:\n$second\n\nRumin শুধু Draft খুলবে। Send আপনাকেই চাপতে হবে।")
                            .setNegativeButton("বাতিল") { _, _ ->
                                deliverCommandResult(false, "SMS-এর অনুরোধ বাতিল করা হয়েছে।", taskId)
                            }
                            .setPositiveButton("Draft খুলুন") { _, _ ->
                                val opened = safeCommunicationDispatcher.prepareSmsSafely(first, second)
                                deliverCommandResult(opened, if (opened) "মেসেজের Draft তৈরি করেছি। দেখে নিয়ে আপনি নিজে Send চাপুন।" else "নম্বর বা মেসেজ সঠিক নয়, অথবা মেসেজ অ্যাপ খোলা যায়নি।", taskId)
                            }
                            .setOnCancelListener { deliverCommandResult(false, "SMS-এর অনুরোধ বাতিল করা হয়েছে।", taskId) }
                            .show()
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
                        "call" -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:$first"))
                        "sms" -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$first")).apply {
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
                        "wifi" -> Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                        "bluetooth" -> Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
                        "display" -> Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS)
                        "sound" -> Intent(android.provider.Settings.ACTION_SOUND_SETTINGS)
                        "music" -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
                        "open_app" -> {
                            val requested = first.trim()
                            if (requested.isBlank()) null else {
                                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                                val candidates = packageManager.queryIntentActivities(launcher, 0)
                                val normalized = requested.lowercase(Locale.ROOT).replace(Regex("\\s+"), "")
                                val match = candidates.firstOrNull {
                                    it.loadLabel(packageManager).toString().lowercase(Locale.ROOT)
                                        .replace(Regex("\\s+"), "").contains(normalized)
                                } ?: candidates.firstOrNull {
                                    val label = it.loadLabel(packageManager).toString().lowercase(Locale.ROOT)
                                        .replace(Regex("\\s+"), "")
                                    normalized.contains(label) && label.length >= 3
                                }
                                match?.let { packageManager.getLaunchIntentForPackage(it.activityInfo.packageName) }
                            }
                        }
                        "chrome" -> {
                            val url = if (first.isBlank()) "https://www.google.com"
                                else "https://www.google.com/search?q=" + Uri.encode(first)
                            Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.android.chrome")
                        }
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
                        val reason = if (action == "open_app") "এই নামে কোনো ইনস্টল করা অ্যাপ খুঁজে পাইনি: $first" else "এই কমান্ডটি সমর্থিত নয়"
                        deliverCommandResult(false, reason, taskId)
                        return@runOnUiThread
                    }
                    try { startActivity(intent) } catch (error: Exception) { when (action) { "chrome" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(if (first.isBlank()) "https://www.google.com" else "https://www.google.com/search?q=" + Uri.encode(first)))); "youtube" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com"))); "whatsapp" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/"))); "instagram" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com"))); "gmail" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://mail.google.com"))); "playstore" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store"))); "maps" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps"))); "chatgpt" -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com"))); else -> throw error } }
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
                        "music" -> "মিউজিক অ্যাপ খোলার চেষ্টা করেছি।"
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
            webView.evaluateJavascript("window.setAvatarSpeaking && window.setAvatarSpeaking(" + (state == "speaking") + "); window.onLiveVoiceStatus && window.onLiveVoiceStatus(" + JSONObject.quote(message) + ", " + JSONObject.quote(state) + ")", null)
        }
    }

    private fun startLiveVoiceInternal(key: String) {
        liveVoiceEnabled = true
        try {
            val intent = Intent(this, RuminLiveVoiceService::class.java).apply {
                action = RuminLiveVoiceService.ACTION_START
                putExtra(RuminLiveVoiceService.EXTRA_API_KEY, key)
            }
            androidx.core.content.ContextCompat.startForegroundService(this, intent)
            reportLiveVoice("ব্যাকগ্রাউন্ড Live Voice Service চালু হচ্ছে…", "connecting")
        } catch (e: Exception) {
            liveVoiceEnabled = false
            reportLiveVoice("Background Voice Service চালু করা যায়নি: ${e.message ?: "Android অনুমতি/সার্ভিস পরীক্ষা করুন"}", "stopped")
        }
    }

    private val liveUiListener = object : RuminLiveVoiceService.Listener {
        override fun onStatus(message: String, state: String) {
            if (state == "stopped" || state == "error") liveVoiceEnabled = false
            reportLiveVoice(message, state)
        }
        override fun onTurn(userText: String, assistantText: String, audioReceived: Boolean) {
            runOnUiThread {
                if (::webView.isInitialized) webView.evaluateJavascript("window.onLiveVoiceTurn && window.onLiveVoiceTurn(" + JSONObject.quote(userText) + ", " + JSONObject.quote(assistantText) + ")", null)
                // A delayed Gemini callback must never restart speech after the user disables Live Voice.
                if (liveVoiceEnabled && assistantText.isNotBlank() && !audioReceived) {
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
        if (::webView.isInitialized) {
            val isDefaultHome = isRuminDefaultLauncher()
            webView.evaluateJavascript("window.onRuminLauncherStatus && window.onRuminLauncherStatus($isDefaultHome)", null)
        }
        RuminLiveVoiceService.listener = liveUiListener
        RuminLiveVoiceService.current?.let {
            liveVoiceEnabled = true
            reportLiveVoice("Live Voice ব্যাকগ্রাউন্ডে চালু আছে।", "listening")
        }
    }

    override fun onDestroy() {
        // Do not leave an Agent task targeting a WebView that is being destroyed.
        AgentJobManager.stopCurrentTask()
        liveVoiceEnabled = false
        pendingLiveKey = null
        if (RuminLiveVoiceService.listener === liveUiListener) RuminLiveVoiceService.listener = null
        textToSpeech?.stop()
        continuousListening = false
        continuousRecognizer?.destroy()
        continuousRecognizer = null
        textToSpeech?.shutdown()
        cancelledAiRequests.addAll(activeAiConnections.keys)
        activeAiConnections.values.forEach { try { it.disconnect() } catch (_: Exception) { } }
        activeAiConnections.clear()
        aiExecutor.shutdownNow()
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}

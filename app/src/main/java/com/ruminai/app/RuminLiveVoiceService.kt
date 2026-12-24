package com.ruminai.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import androidx.core.app.NotificationCompat
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import org.json.JSONObject

internal object LiveVoiceOutputPolicy {
    /** Device TTS/ElevenLabs must stay silent while Gemini Live owns the audio session. */
    fun shouldSuppressDeviceSpeech(liveSessionActive: Boolean): Boolean = liveSessionActive
}

class RuminLiveVoiceService : Service() {
    interface Listener {
        fun onStatus(message: String, state: String)
        fun onTurn(userText: String, assistantText: String, audioReceived: Boolean)
        fun onToolCall(callId: String, functionName: String, args: JSONObject)
    }

    companion object {
        const val ACTION_START = "com.ruminai.app.action.START_LIVE"
        const val ACTION_STOP = "com.ruminai.app.action.STOP_LIVE"
        const val EXTRA_API_KEY = "gemini_api_key"
        const val EXTRA_CONVERSATION_HISTORY = "conversation_history"
        const val EXTRA_MODE_INSTRUCTION = "conversation_mode_instruction"
        private const val CHANNEL_ID = "rumin_live_voice"
        private const val NOTIFICATION_ID = 7301

        @Volatile var listener: Listener? = null
        @Volatile var current: RuminLiveVoiceService? = null
            private set
    }

    @Volatile private var liveSession: GeminiLiveVoice? = null
    private val reconnectHandler = Handler(Looper.getMainLooper())
    @Volatile private var sessionGeneration = 0
    @Volatile private var reconnectAttempt = 0
    @Volatile private var requestedStop = false
    @Volatile private var activeApiKey = ""
    @Volatile private var conversationHistory = "[]"
    @Volatile private var conversationModeInstruction = "বর্তমান মোড: ডিফল্ট সম্মানসূচক; ব্যবহারকারীকে আপনি/আপনার বলবে।"

    override fun onCreate() {
        super.onCreate()
        current = this
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                requestedStop = true
                reconnectHandler.removeCallbacksAndMessages(null)
                sessionGeneration++
                stopLiveSession()
                stopForeground(true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                requestedStop = false
                promoteForegroundForActiveTypes()
                val key = intent.getStringExtra(EXTRA_API_KEY).orEmpty()
                if (key.isBlank()) {
                    listener?.onStatus("Gemini API Key পাওয়া যায়নি।", "stopped")
                    stopSelf()
                    return START_NOT_STICKY
                }
                activeApiKey = key
                conversationHistory = intent.getStringExtra(EXTRA_CONVERSATION_HISTORY).orEmpty().ifBlank { "[]" }
                conversationModeInstruction = intent.getStringExtra(EXTRA_MODE_INSTRUCTION).orEmpty().ifBlank { "বর্তমান মোড: ডিফল্ট সম্মানসূচক; ব্যবহারকারীকে আপনি/আপনার বলবে।" }
                reconnectAttempt = 0
                reconnectHandler.removeCallbacksAndMessages(null)
                startLiveSession(key)
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun promoteForegroundForActiveTypes() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startLiveSession(key: String) {
        stopLiveSession()
        val generation = ++sessionGeneration
        val session = GeminiLiveVoice(
            applicationContext,
            { message, state ->
                listener?.onStatus(message, state)
                if (state == "listening" && message.startsWith("লাইভ ভয়েস চালু")) {
                    reconnectHandler.postDelayed({
                        if (generation == sessionGeneration && !requestedStop) reconnectAttempt = 0
                    }, 30_000L)
                }
            },
            { userText, assistantText, audioReceived -> listener?.onTurn(userText, assistantText, audioReceived) },
            { callId, functionName, args -> listener?.onToolCall(callId, functionName, args) },
            { scheduleReconnect(key, generation) },
            conversationHistory,
            conversationModeInstruction
        )
        liveSession = session
        session.start(key)
    }

    private fun scheduleReconnect(key: String, failedGeneration: Int) {
        reconnectHandler.post {
            if (requestedStop || failedGeneration != sessionGeneration || key != activeApiKey) return@post
            if (reconnectAttempt >= 3) {
                listener?.onStatus("Live Voice সংযোগ তিনবার চেষ্টা করেও ফেরেনি। নেটওয়ার্ক/API পরীক্ষা করে আবার চালু করুন।", "stopped")
                return@post
            }
            val delays = longArrayOf(1_000L, 3_000L, 6_000L)
            val delay = delays[reconnectAttempt.coerceIn(0, delays.lastIndex)]
            reconnectAttempt++
            listener?.onStatus("Live Voice সংযোগ বিচ্ছিন্ন হয়েছে; ${delay / 1000} সেকেন্ড পর স্বয়ংক্রিয়ভাবে আবার যুক্ত হওয়ার চেষ্টা হবে…", "connecting")
            reconnectHandler.postDelayed({
                if (!requestedStop && failedGeneration == sessionGeneration && key == activeApiKey) {
                    startLiveSession(key)
                }
            }, delay)
        }
    }

    fun isLiveVoiceActive(): Boolean = !requestedStop && liveSession != null

    /** Camera frames remain supported; Screen Share is disabled. */
    fun isLiveVoiceReady(): Boolean = liveSession?.isReady() == true

    fun sendCameraFrame(jpeg: ByteArray): Boolean =
        liveSession?.sendVisualFrame(jpeg) == true

    fun sendContextText(text: String): Boolean =
        liveSession?.sendContextText(text) == true

    fun sendToolResponse(callId: String, functionName: String, response: JSONObject): Boolean =
        liveSession?.sendToolResponse(callId, functionName, response) == true

    private fun stopLiveSession() {
        liveSession?.stop()
        liveSession = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(CHANNEL_ID, "Rumin Live Voice", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Rumin AI-এর চলমান Live Voice সংযোগ"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val pendingIntent = launchIntent?.let {
            android.app.PendingIntent.getActivity(
                this, 7302, it,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) android.app.PendingIntent.FLAG_IMMUTABLE else 0)
            )
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("Rumin AI 3.0 — Live Voice চালু")
            .setContentText("অ্যাপের বাইরে গেলেও Rumin-এর Live Voice চালু থাকবে")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        requestedStop = true
        reconnectHandler.removeCallbacksAndMessages(null)
        sessionGeneration++
        stopLiveSession()
        if (current === this) current = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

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

class RuminLiveVoiceService : Service() {
    interface Listener {
        fun onStatus(message: String, state: String)
        fun onTurn(userText: String, assistantText: String, audioReceived: Boolean)
        fun onToolCall(callId: String, functionName: String, args: JSONObject)
    }

    companion object {
        const val ACTION_START = "com.ruminai.app.action.START_LIVE"
        const val ACTION_STOP = "com.ruminai.app.action.STOP_LIVE"
        const val ACTION_START_SCREEN_SHARE = "com.ruminai.app.action.START_SCREEN_SHARE"
        const val ACTION_STOP_SCREEN_SHARE = "com.ruminai.app.action.STOP_SCREEN_SHARE"
        const val EXTRA_API_KEY = "gemini_api_key"
        const val EXTRA_CONVERSATION_HISTORY = "conversation_history"
        const val EXTRA_MODE_INSTRUCTION = "conversation_mode_instruction"
        const val EXTRA_SCREEN_SHARE_RESULT_CODE = "screen_share_result_code"
        const val EXTRA_SCREEN_SHARE_RESULT_DATA = "screen_share_result_data"
        private const val CHANNEL_ID = "rumin_live_voice"
        private const val NOTIFICATION_ID = 7301

        @Volatile var listener: Listener? = null
        @Volatile var current: RuminLiveVoiceService? = null
            private set
    }

    @Volatile private var liveSession: GeminiLiveVoice? = null
    @Volatile private var screenCapture: RuminScreenShareCapture? = null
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
                stopScreenShare("Live Voice বন্ধ হওয়ায় Screen Share-ও বন্ধ হয়েছে।")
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
            ACTION_START_SCREEN_SHARE -> {
                // The MediaProjection consent token is one-use; never redeliver it after process death.
                startScreenShare(intent)
                return START_NOT_STICKY
            }
            ACTION_STOP_SCREEN_SHARE -> {
                stopScreenShare("Screen Share বন্ধ করা হয়েছে।")
                return START_NOT_STICKY
            }
        }
        return START_REDELIVER_INTENT
    }

    private fun promoteForegroundForActiveTypes() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (screenCapture != null) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            startForeground(NOTIFICATION_ID, notification, types)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startScreenShare(intent: Intent) {
        if (requestedStop || liveSession?.isReady() != true) {
            listener?.onStatus("Live Voice এখনো সংযুক্ত হয়নি। সংযোগ সম্পন্ন হলে Screen Share চালু করুন।", "stopped")
            return
        }
        if (screenCapture != null) {
            listener?.onStatus("Screen Share ইতিমধ্যে চালু আছে।", "listening")
            return
        }
        @Suppress("DEPRECATION")
        val resultData = intent.getParcelableExtra<Intent>(EXTRA_SCREEN_SHARE_RESULT_DATA)
        val resultCode = intent.getIntExtra(EXTRA_SCREEN_SHARE_RESULT_CODE, 0)
        if (resultCode != android.app.Activity.RESULT_OK || resultData == null) {
            listener?.onStatus("Android Screen Share অনুমতি পাওয়া যায়নি।", "stopped")
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, buildNotification())
            }
            val capture = RuminScreenShareCapture(
                applicationContext,
                { frame -> sendCameraFrame(frame) },
                { message -> stopScreenShare(message) }
            )
            screenCapture = capture
            capture.start(resultCode, resultData)
            listener?.onStatus("Screen Share অনুমোদিত হয়েছে; কম রেজোলিউশনের স্ক্রিন ফ্রেম Live Voice-এ পাঠানো হচ্ছে। বন্ধ করতে বললেই বন্ধ হবে।", "listening")
        } catch (error: Exception) {
            val failedCapture = screenCapture
            screenCapture = null
            failedCapture?.stop()
            restoreMicrophoneForegroundType()
            listener?.onStatus("Screen Share চালু করা যায়নি: ${error.message ?: error.javaClass.simpleName}", "stopped")
        }
    }

    private fun stopScreenShare(message: String) {
        val capture = screenCapture
        screenCapture = null
        capture?.stop()
        if (capture != null) {
            restoreMicrophoneForegroundType()
            listener?.onStatus(message, "listening")
        }
    }

    private fun restoreMicrophoneForegroundType() {
        if (!requestedStop && liveSession != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } catch (_: Exception) {}
        }
    }

    fun isScreenShareActive(): Boolean = screenCapture != null

    fun isLiveVoiceReady(): Boolean = liveSession?.isReady() == true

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

    fun sendCameraFrame(jpeg: ByteArray): Boolean =
        liveSession?.sendVisualFrame(jpeg) == true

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
                description = "Rumin AI-এর চলমান Live Voice ও অনুমোদিত Screen Share সংযোগ"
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
            .setContentText("অ্যাপের বাইরে গেলেও Rumin কথা শুনবে; Screen Share শুধু অনুমতি দিলে চলবে")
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
        stopScreenShare("Rumin Live Voice বন্ধ হয়েছে; Screen Share-ও বন্ধ হয়েছে।")
        stopLiveSession()
        if (current === this) current = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

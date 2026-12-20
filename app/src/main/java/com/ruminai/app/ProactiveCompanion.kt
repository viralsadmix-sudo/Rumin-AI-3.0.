package com.ruminai.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground-only, explicitly enabled proactive visual companion.
 *
 * Camera starts only after the user enables this mode and grants CAMERA.
 * A single temporary image is sent to the user's configured Gemini endpoint;
 * it is deleted immediately after reading. This mode is paused whenever
 * Gemini Live is running to avoid competing microphone/audio conversations.
 */
internal class ProactiveCompanion(
    private val activity: ComponentActivity,
    private val previewView: PreviewView,
    private val apiKeyProvider: () -> String?,
    private val isBusy: () -> Boolean,
    private val speak: (String) -> Unit
) {
    @Volatile var enabled: Boolean = false
        private set
    var idleThresholdMs: Long = 90_000L
    var cooldownMs: Long = 5 * 60_000L
    var maxCheckinsPerSession: Int = 5
    var useFrontCamera: Boolean = true
    var onCameraStateChanged: ((Boolean) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val executor: ExecutorService = Executors.newSingleThreadExecutor()
    private val active = AtomicBoolean(false)
    private var provider: ProcessCameraProvider? = null
    @Volatile private var lastActivity = System.currentTimeMillis()
    private var lastCheckin = 0L
    private var checkins = 0
    private var stopped = false
    private val delayedCapture = Runnable { captureRequestedFrame() }
    @Volatile private var pendingCapture: ImageCapture? = null
    @Volatile private var pendingApiKey: String? = null
    @Volatile private var pendingIdleSeconds: Long = 0L

    init {
        activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                stopCamera()
            }
            override fun onDestroy(owner: LifecycleOwner) {
                shutdown()
            }
        })
    }

    private val tick = object : Runnable {
        override fun run() {
            if (stopped || !enabled) return
            maybeCheckIn()
            main.postDelayed(this, 5_000L)
        }
    }

    fun start() {
        if (stopped || enabled) return
        enabled = true
        lastActivity = System.currentTimeMillis()
        checkins = 0
        main.removeCallbacks(tick)
        main.postDelayed(tick, 5_000L)
    }

    fun stop() {
        enabled = false
        main.removeCallbacks(tick)
        stopCamera()
    }

    fun shutdown() {
        stopped = true
        stop()
        executor.shutdownNow()
    }

    fun onActivity() {
        lastActivity = System.currentTimeMillis()
    }

    fun checkInNow() {
        main.post {
            if (enabled && !stopped) doCheckIn()
        }
    }

    private fun maybeCheckIn() {
        if (!enabled || stopped || active.get()) return
        if (!activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        if (isBusy()) {
            lastActivity = System.currentTimeMillis()
            return
        }
        val now = System.currentTimeMillis()
        if (checkins >= maxCheckinsPerSession || now - lastActivity < idleThresholdMs) return
        if (now - lastCheckin < cooldownMs) return
        doCheckIn()
    }

    private fun doCheckIn() {
        if (!enabled || stopped || active.get()) return
        if (!activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            speak("ক্যামেরার অনুমতি নেই। সঙ্গী মোড চালাতে Camera permission দিন।")
            stop()
            return
        }
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() } ?: run {
            speak("Gemini API Key সেট করা নেই। Settings-এ Key যোগ করুন।")
            stop()
            return
        }
        val idleSeconds = ((System.currentTimeMillis() - lastActivity) / 1000L).coerceAtLeast(1L)
        lastCheckin = System.currentTimeMillis()
        checkins++
        captureOneFrame(key, idleSeconds)
    }

    private fun captureOneFrame(apiKey: String, idleSeconds: Long) {
        if (!active.compareAndSet(false, true)) return
        pendingApiKey = apiKey
        pendingIdleSeconds = idleSeconds
        previewView.visibility = View.VISIBLE
        onCameraStateChanged?.invoke(true)
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            try {
                if (stopped || !enabled || activity.isFinishing || activity.isDestroyed) {
                    stopCamera()
                    return@addListener
                }
                val cameraProvider = future.get()
                provider = cameraProvider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setJpegQuality(72)
                    .build()
                val selector = if (useFrontCamera) CameraSelector.DEFAULT_FRONT_CAMERA
                    else CameraSelector.DEFAULT_BACK_CAMERA
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(activity, selector, preview, capture)
                pendingCapture = capture
                main.removeCallbacks(delayedCapture)
                main.postDelayed(delayedCapture, 1_500L)
            } catch (_: Exception) {
                stopCamera()
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    private fun captureRequestedFrame() {
        val capture = pendingCapture
        val apiKey = pendingApiKey
        val idleSeconds = pendingIdleSeconds
        if (!active.get() || stopped || !enabled || capture == null || apiKey.isNullOrBlank()) {
            stopCamera()
            return
        }
        val file = File(activity.cacheDir, "rumin-companion-${System.currentTimeMillis()}.jpg")
        val options = ImageCapture.OutputFileOptions.Builder(file).build()
        capture.takePicture(options, ContextCompat.getMainExecutor(activity),
            object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                stopCamera()
                                executor.execute {
                                    try {
                                        val bytes = file.readBytes()
                                        require(bytes.isNotEmpty() && bytes.size <= 4_000_000) {
                                            "ক্যামেরার ছবির আকার গ্রহণযোগ্য নয়।"
                                        }
                                        val prompt = "তুমি Rumin, ব্যবহারকারীর বাংলা AI সহকারী। ব্যবহারকারী প্রায় $idleSeconds সেকেন্ড নিষ্ক্রিয়। ছবিতে দৃশ্যমান তথ্যের বাইরে অনুমান কোরো না; ব্যক্তির পরিচয় বা সংবেদনশীল বৈশিষ্ট্য অনুমান কোরো না। ১-২টি ছোট, স্বাভাবিক কথ্য বাংলার বাক্যে প্রাসঙ্গিকভাবে আলাপ শুরু করো। ছবিতে কেউ না থাকলে শুধু বলো দৃশ্যে কাউকে দেখা যাচ্ছে না।"
                                        val answer = GeminiImageAnalyzer.analyze(apiKey, bytes, "image/jpeg", prompt)
                                        main.post {
                                            if (enabled && !stopped && !isBusy() && answer.isNotBlank()) {
                                                speak(answer.take(500))
                                            }
                                            lastActivity = System.currentTimeMillis()
                                        }
                                    } catch (_: Exception) {
                                        main.post { lastActivity = System.currentTimeMillis() }
                                    } finally {
                                        try { file.delete() } catch (_: Exception) {}
                                    }
                                }
                            }

                            override fun onError(exception: ImageCaptureException) {
                                stopCamera()
                                try { file.delete() } catch (_: Exception) {}
                            }
            })
    }

    private fun stopCamera() {
        main.removeCallbacks(delayedCapture)
        pendingCapture = null
        pendingApiKey = null
        pendingIdleSeconds = 0L
        try { provider?.unbindAll() } catch (_: Exception) {}
        provider = null
        previewView.visibility = View.GONE
        if (active.getAndSet(false)) onCameraStateChanged?.invoke(false)
    }
}

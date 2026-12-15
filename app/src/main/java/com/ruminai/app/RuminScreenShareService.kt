package com.ruminai.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/** Consent-based screen capture. Frames are sent only to the active Gemini Live session. */
class RuminScreenShareService : Service() {
    companion object {
        const val ACTION_START = "com.ruminai.app.action.START_SCREEN_SHARE"
        const val ACTION_STOP = "com.ruminai.app.action.STOP_SCREEN_SHARE"
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_RESULT_DATA = "projection_result_data"
        private const val CHANNEL_ID = "rumin_screen_share"
        private const val NOTIFICATION_ID = 7303
        @Volatile var active = false
            private set
        @Volatile var firstFrameSubmitted = false
            private set
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val stopping = AtomicBoolean(false)
    private var lastFrameAt = 0L
    private var framesSent = 0L
    private var droppedFrames = 0L

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) {
            stopSelf()
            return START_NOT_STICKY
        }

        firstFrameSubmitted = false
        startAsForeground()
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode == 0 || data == null) {
            stopWithError("স্ক্রিন শেয়ারের অনুমতি পাওয়া যায়নি।")
            return START_NOT_STICKY
        }
        try {
            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, data)
            if (projection == null) {
                stopWithError("Android স্ক্রিন ক্যাপচার সেশন তৈরি করতে পারেনি।")
                return START_NOT_STICKY
            }
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopCapture()
                    stopSelf()
                }
            }, Handler(mainLooper))
            startCapture()
            active = true
            RuminLiveVoiceService.listener?.onStatus(
                "লাইভ স্ক্রিন শেয়ার চালু। স্ক্রিনের দৃশ্য Gemini Live-এ যাচ্ছে; বন্ধ করতে Screen Share বন্ধ চাপুন।",
                "listening"
            )
        } catch (e: Exception) {
            stopWithError("স্ক্রিন শেয়ার শুরু করা যায়নি: ${e.message ?: "অজানা সমস্যা"}")
        }
        return START_NOT_STICKY
    }

    private fun startCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val scale = minOf(1f, 720f / metrics.widthPixels.toFloat(), 1280f / metrics.heightPixels.toFloat())
        val width = (metrics.widthPixels * scale).toInt().coerceAtLeast(2).let { it - it % 2 }
        val height = (metrics.heightPixels * scale).toInt().coerceAtLeast(2).let { it - it % 2 }

        worker = HandlerThread("RuminScreenCapture").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3).also { reader ->
            reader.setOnImageAvailableListener({ source -> processFrame(source) }, workerHandler)
        }
        virtualDisplay = projection?.createVirtualDisplay(
            "RuminLiveScreen",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            workerHandler
        )
        check(virtualDisplay != null) { "Android virtual display তৈরি করতে পারেনি" }
    }

    private fun processFrame(reader: ImageReader) {
        if (stopping.get()) return
        // Keep the user-approved MediaProjection alive across temporary Gemini Live
        // reconnects. Frames are discarded while there is no receiver and resume
        // automatically when the next Live session becomes available.
        if (RuminLiveVoiceService.current == null) {
            try { reader.acquireLatestImage()?.close() } catch (_: Exception) {}
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastFrameAt < 1000) {
            try { reader.acquireLatestImage()?.close() } catch (_: Exception) {}
            return
        }
        val image = try { reader.acquireLatestImage() } catch (_: Exception) { null } ?: return
        try {
            val jpeg = imageToJpeg(image) ?: run {
                droppedFrames++
                return
            }
            val sent = RuminLiveVoiceService.current?.sendScreenFrame(jpeg) == true
            if (sent) {
                firstFrameSubmitted = true
                framesSent++
                lastFrameAt = now
                if (framesSent == 1L || framesSent % 30L == 0L) {
                    RuminLiveVoiceService.listener?.onStatus(
                        "স্ক্রিন শেয়ার চলছে — Gemini-তে ${framesSent}টি ফ্রেম পাঠানো হয়েছে।",
                        "listening"
                    )
                }
            } else {
                droppedFrames++
            }
        } catch (_: Exception) {
            droppedFrames++
        } finally {
            image.close()
        }
    }

    private fun imageToJpeg(image: Image): ByteArray? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer: ByteBuffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        val output = ByteArrayOutputStream()
        val ok = cropped.compress(Bitmap.CompressFormat.JPEG, 55, output)
        padded.recycle()
        cropped.recycle()
        if (!ok) return null
        return output.toByteArray().takeIf { it.isNotEmpty() && it.size <= 1_500_000 }
    }

    private fun startAsForeground() {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("Rumin AI — স্ক্রিন শেয়ার চালু")
            .setContentText("আপনার অনুমতিতে স্ক্রিন Gemini Live-এ পাঠানো হচ্ছে")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Rumin Screen Share", NotificationManager.IMPORTANCE_LOW)
            channel.description = "চালু থাকা স্ক্রিন শেয়ারের স্থিতি"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun stopWithError(message: String) {
        RuminLiveVoiceService.listener?.onStatus(message, "stopped")
        stopCapture()
        stopSelf()
    }

    private fun stopCapture() {
        if (!stopping.compareAndSet(false, true)) return
        active = false
        firstFrameSubmitted = false
        try { imageReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        try { worker?.quitSafely() } catch (_: Exception) {}
        worker = null
        workerHandler = null
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        if (framesSent > 0) {
            RuminLiveVoiceService.listener?.onStatus(
                "স্ক্রিন শেয়ার বন্ধ। Gemini-তে ${framesSent}টি ফ্রেম পাঠানো হয়েছে; ${droppedFrames}টি ফ্রেম পাঠানো যায়নি।",
                "listening"
            )
        }
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

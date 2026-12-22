package com.ruminai.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures low-resolution screen frames only after Android's MediaProjection consent result.
 * Frames are streamed to the active Gemini Live session and are never written to disk.
 */
internal class RuminScreenShareCapture(
    private val context: Context,
    private val onFrame: (ByteArray) -> Boolean,
    private val onStopped: (String) -> Unit
) {
    companion object {
        private const val MAX_DIMENSION = 720
        private const val FRAME_INTERVAL_MS = 1_800L
        private const val MAX_FRAME_BYTES = 900_000
    }

    private val stopped = AtomicBoolean(false)
    private val worker = HandlerThread("RuminScreenShareCapture").apply { start() }
    private val handler = Handler(worker.looper)
    @Volatile private var lastFrameAt = 0L
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var display: VirtualDisplay? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            release(fromSystem = true)
            onStopped("Android-এর Screen Share অনুমতি বন্ধ হয়েছে।")
        }
    }

    fun start(resultCode: Int, resultData: Intent) {
        check(!stopped.get()) { "Screen Share capture is already stopped." }
        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mediaProjection = manager.getMediaProjection(resultCode, resultData)
            ?: throw IllegalStateException("Android MediaProjection অনুমতি পাওয়া যায়নি।")
        projection = mediaProjection
        mediaProjection.registerCallback(projectionCallback, handler)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
            .defaultDisplay.getRealMetrics(metrics)
        val dimensions = RuminScreenSharePolicy.scaledDimensions(metrics.widthPixels, metrics.heightPixels, MAX_DIMENSION)
        val width = dimensions.first
        val height = dimensions.second
        val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader = imageReader
        imageReader.setOnImageAvailableListener({ source -> captureLatest(source) }, handler)
        display = mediaProjection.createVirtualDisplay(
            "RuminLiveScreenShare",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface,
            null,
            handler
        ) ?: throw IllegalStateException("Android virtual display তৈরি করা যায়নি।")
    }

    private fun captureLatest(source: ImageReader) {
        if (stopped.get()) return
        val now = SystemClock.elapsedRealtime()
        if (!RuminScreenSharePolicy.shouldSendFrame(now, lastFrameAt, FRAME_INTERVAL_MS)) return
        // Throttle capture attempts too, including frames skipped while Live Voice reconnects.
        lastFrameAt = now
        var image: Image? = null
        var bitmap: Bitmap? = null
        var cropped: Bitmap? = null
        var scaled: Bitmap? = null
        try {
            image = source.acquireLatestImage() ?: return
            val plane = image.planes.firstOrNull() ?: return
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            if (pixelStride <= 0 || rowStride <= 0) return
            val paddedWidth = image.width + (rowStride - pixelStride * image.width) / pixelStride
            bitmap = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(plane.buffer)
            cropped = if (paddedWidth != image.width) {
                Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height)
            } else bitmap
            val dimensions = RuminScreenSharePolicy.scaledDimensions(cropped.width, cropped.height, MAX_DIMENSION)
            scaled = if (dimensions.first != cropped.width || dimensions.second != cropped.height) {
                Bitmap.createScaledBitmap(cropped, dimensions.first, dimensions.second, true)
            } else cropped
            val jpeg = encodeFrame(scaled) ?: return
            if (!stopped.get() && onFrame(jpeg)) lastFrameAt = now
        } catch (_: Exception) {
            // A transient frame conversion failure must not terminate the user's screen-share session.
        } finally {
            image?.close()
            if (scaled != null && scaled !== cropped && scaled !== bitmap) scaled.recycle()
            if (cropped != null && cropped !== bitmap) cropped.recycle()
            bitmap?.recycle()
        }
    }

    private fun encodeFrame(bitmap: Bitmap): ByteArray? {
        for (quality in intArrayOf(68, 54, 42)) {
            val output = ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) return null
            val bytes = output.toByteArray()
            if (bytes.size <= MAX_FRAME_BYTES) return bytes
        }
        return null
    }

    fun stop() = release(fromSystem = false)

    private fun release(fromSystem: Boolean) {
        if (!stopped.compareAndSet(false, true)) return
        try { reader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { display?.release() } catch (_: Exception) {}
        display = null
        try { reader?.close() } catch (_: Exception) {}
        reader = null
        val activeProjection = projection
        projection = null
        if (activeProjection != null) {
            try { activeProjection.unregisterCallback(projectionCallback) } catch (_: Exception) {}
            if (!fromSystem) try { activeProjection.stop() } catch (_: Exception) {}
        }
        handler.removeCallbacksAndMessages(null)
        worker.quitSafely()
    }
}

/** Pure capture limits shared by the Android implementation and JVM regression tests. */
internal object RuminScreenSharePolicy {
    fun scaledDimensions(width: Int, height: Int, maxDimension: Int): Pair<Int, Int> {
        require(width > 0 && height > 0 && maxDimension > 0)
        val scale = minOf(1.0, maxDimension.toDouble() / maxOf(width, height).toDouble())
        return Pair(
            (width * scale).toInt().coerceAtLeast(1),
            (height * scale).toInt().coerceAtLeast(1)
        )
    }

    fun shouldSendFrame(nowMs: Long, lastSentMs: Long, intervalMs: Long): Boolean =
        intervalMs >= 0 && (lastSentMs <= 0 || nowMs - lastSentMs >= intervalMs)
}

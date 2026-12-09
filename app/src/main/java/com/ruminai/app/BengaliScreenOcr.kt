package com.ruminai.app

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Offline Bengali-script OCR for screenshots.
 *
 * The language model is downloaded once from the official Tesseract tessdata_fast
 * repository and stored only in this app's private files directory. Screenshot
 * pixels and recognized text are never uploaded by this class.
 */
internal object BengaliScreenOcr {
    private const val MODEL_NAME = "Bengali"
    private const val MODEL_SHA256 = "d04c2064bd0ffcd18488c4048d40d88ab056185f3462c2337b52f9e6c51158e5"
    private const val MODEL_URL =
        "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/main/script/Bengali.traineddata"
    private const val MIN_MODEL_BYTES = 1_000_000L
    private const val MAX_MODEL_BYTES = 12_000_000L
    private const val CONNECT_TIMEOUT_MS = 12_000
    private const val READ_TIMEOUT_MS = 35_000

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    // All Tesseract access stays on the single OCR executor. Keeping the native
    // engine warm avoids reloading the Bengali model for every screen inspection.
    private var cachedApi: TessBaseAPI? = null
    private var cachedDataRoot: String? = null

    /** Warm the verified Bengali model in the background so the first screen read
     * does not pay the model download and native initialization latency. */
    fun prepareAsync(context: Context) {
        val appContext = context.applicationContext
        executor.execute {
            try { getOrCreateApi(appContext) } catch (_: Exception) {
                // The next explicit OCR request returns the detailed failure to its caller.
            }
        }
    }

    data class Result(val text: String, val available: Boolean, val error: String = "")

    fun recognizeAsync(context: Context, bitmap: Bitmap, callback: (Result) -> Unit) {
        val appContext = context.applicationContext
        executor.execute {
            val result = try {
                Result(recognize(appContext, bitmap).trim().take(8000), true)
            } catch (error: Exception) {
                Result("", false, error.message ?: "বাংলা OCR চালানো যায়নি।")
            }
            mainHandler.post { callback(result) }
        }
    }

    private fun recognize(context: Context, bitmap: Bitmap): String {
        val dataRoot = File(context.filesDir, "rumin-screen-ocr")
        val tessdata = File(dataRoot, "tessdata")
        if (!tessdata.exists() && !tessdata.mkdirs()) {
            throw IllegalStateException("বাংলা OCR-এর ব্যক্তিগত স্টোরেজ তৈরি করা যায়নি।")
        }
        val model = File(tessdata, "$MODEL_NAME.traineddata")
        if (!model.isFile || model.length() !in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
            downloadModel(model)
        }

        val api = getOrCreateApi(context, dataRoot)
        return try {
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api.setImage(bitmap)
            api.getUTF8Text().orEmpty()
        } catch (error: Exception) {
            // A native OCR failure can leave the engine in an unknown state.
            // Recycle it so the next request can initialize a clean instance.
            try { api.recycle() } catch (_: Exception) {}
            cachedApi = null
            cachedDataRoot = null
            throw error
        }
    }

    private fun getOrCreateApi(context: Context, knownDataRoot: File? = null): TessBaseAPI {
        val dataRoot = knownDataRoot ?: File(context.filesDir, "rumin-screen-ocr")
        val tessdata = File(dataRoot, "tessdata")
        if (!tessdata.exists() && !tessdata.mkdirs()) {
            throw IllegalStateException("বাংলা OCR-এর ব্যক্তিগত স্টোরেজ তৈরি করা যায়নি।")
        }
        val model = File(tessdata, "$MODEL_NAME.traineddata")
        if (!model.isFile || model.length() !in MIN_MODEL_BYTES..MAX_MODEL_BYTES) {
            downloadModel(model)
        }
        val root = dataRoot.absolutePath
        cachedApi?.let { if (cachedDataRoot == root) return it }
        try { cachedApi?.recycle() } catch (_: Exception) {}
        val api = TessBaseAPI()
        if (!api.init(root, MODEL_NAME)) {
            api.recycle()
            throw IllegalStateException("বাংলা OCR মডেল চালু করা যায়নি।")
        }
        cachedApi = api
        cachedDataRoot = root
        return api
    }

    private fun downloadModel(destination: File) {
        val temporary = File(destination.parentFile, destination.name + ".part")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "RuminAI-ScreenOCR/1.0")
            }
            val status = connection.responseCode
            if (status !in 200..299) {
                throw IllegalStateException("বাংলা OCR মডেল ডাউনলোড হয়নি (HTTP $status)।")
            }
            val declaredLength = connection.contentLengthLong
            if (declaredLength > MAX_MODEL_BYTES) {
                throw IllegalStateException("বাংলা OCR মডেলের ফাইল-সাইজ গ্রহণযোগ্য সীমার বেশি।")
            }
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_MODEL_BYTES) {
                            throw IllegalStateException("বাংলা OCR মডেল নির্ধারিত সাইজ অতিক্রম করেছে।")
                        }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                    if (total < MIN_MODEL_BYTES) {
                        throw IllegalStateException("বাংলা OCR মডেল অসম্পূর্ণ ডাউনলোড হয়েছে।")
                    }
                }
            }
            if (sha256(temporary) != MODEL_SHA256) {
                throw IllegalStateException("বাংলা OCR মডেলের নিরাপত্তা যাচাই মেলেনি; ফাইলটি ব্যবহার করা হয়নি।")
            }
            if (destination.exists() && !destination.delete()) {
                throw IllegalStateException("পুরোনো বাংলা OCR মডেল প্রতিস্থাপন করা যায়নি।")
            }
            if (!temporary.renameTo(destination)) {
                throw IllegalStateException("বাংলা OCR মডেল সংরক্ষণ করা যায়নি।")
            }
        } finally {
            connection?.disconnect()
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}


/** Deterministic merge used by screenshot OCR and its regression tests. */
internal object ScreenOcrText {
    fun merge(vararg sources: String): String {
        val seen = linkedSetOf<String>()
        sources.flatMap { it.lines() }.forEach { line ->
            val normalized = line.trim().replace(Regex("\\s+"), " ")
            if (normalized.isNotBlank()) seen.add(normalized)
        }
        return seen.joinToString("\n").take(8000)
    }
}

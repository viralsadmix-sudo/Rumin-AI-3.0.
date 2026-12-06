package com.ruminai.app

import android.content.Context
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Offline speaker-embedding engine.
 *
 * The model is downloaded once into app-private storage and accepted only when
 * its SHA-256 matches the upstream release asset. Audio samples are consumed
 * in memory; this class never writes microphone recordings to disk.
 *
 * Note: the upstream CAM++ checkpoint is trained on Chinese + English data.
 * Bengali accuracy must be evaluated on-device before using this as an
 * authentication factor.
 */
internal object VoiceFingerprintModel {
    const val SAMPLE_RATE = 16_000
    private const val MODEL_FILE = "rumin-campplus-zh-en-16k.onnx"
    private const val MODEL_URL =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/speaker-recongition-models/3dspeaker_speech_campplus_sv_zh_en_16k-common_advanced.onnx"
    private const val MODEL_SHA256 =
        "53cab20ba8f2eb2f6e2d89ecc18e88ef3222169b61b4419cbc13666744a4574b"
    private const val MAX_MODEL_BYTES = 64L * 1024L * 1024L
    private const val MIN_SAMPLE_COUNT = SAMPLE_RATE * 3

    @Volatile private var extractor: SpeakerEmbeddingExtractor? = null
    @Volatile var lastError: String? = null
        private set

    @Synchronized
    fun ensureReady(context: Context, onProgress: (Long, Long) -> Unit = { _, _ -> }): Boolean {
        if (extractor != null) return true
        return try {
            val model = File(context.filesDir, MODEL_FILE)
            if (!model.isFile || !hasExpectedDigest(model)) {
                model.delete()
                downloadModel(model, onProgress)
            }
            if (!model.isFile || !hasExpectedDigest(model)) return false
            extractor = SpeakerEmbeddingExtractor(
                config = SpeakerEmbeddingExtractorConfig(
                    model = model.absolutePath,
                    numThreads = 2,
                    debug = false,
                    provider = "cpu"
                )
            )
            true
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            extractor = null
            false
        }
    }

    fun createEmbedding(samples: FloatArray): FloatArray? {
        if (samples.size < MIN_SAMPLE_COUNT || samples.any { !it.isFinite() }) return null
        val engine = extractor ?: return null
        var stream: OnlineStream? = null
        return try {
            stream = engine.createStream()
            stream.acceptWaveform(samples = samples, sampleRate = SAMPLE_RATE)
            stream.inputFinished()
            if (!engine.isReady(stream)) null else engine.compute(stream)
                .takeIf { it.size in 32..4096 && it.all(Float::isFinite) && it.any { v -> v != 0f } }
        } catch (_: Exception) {
            null
        } finally {
            stream?.release()
        }
    }

    @Synchronized
    fun release() {
        try { extractor?.release() } catch (_: Exception) {}
        extractor = null
    }

    private fun downloadModel(destination: File, onProgress: (Long, Long) -> Unit) {
        lastError = null
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 120_000
            instanceFollowRedirects = true
            requestMethod = "GET"
        }
        val temp = File(destination.parentFile, destination.name + ".part")
        try {
            connection.connect()
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("Speaker model download HTTP ${connection.responseCode}")
            }
            val declaredLength = connection.contentLengthLong
            if (declaredLength > MAX_MODEL_BYTES) throw IllegalStateException("Speaker model too large")
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            connection.inputStream.use { input ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        onProgress(total, declaredLength)
                        if (total > MAX_MODEL_BYTES) throw IllegalStateException("Speaker model too large")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != MODEL_SHA256) throw SecurityException("Speaker model checksum mismatch")
            if (!temp.renameTo(destination)) throw IllegalStateException("Cannot finalize speaker model")
        } finally {
            connection.disconnect()
            temp.delete()
        }
    }

    private fun hasExpectedDigest(file: File): Boolean {
        if (!file.isFile || file.length() !in 1..MAX_MODEL_BYTES) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        return actual == MODEL_SHA256
    }
}

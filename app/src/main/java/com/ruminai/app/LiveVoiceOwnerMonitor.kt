package com.ruminai.app

import android.content.Context
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Observes the exact PCM16 microphone stream already sent to Gemini Live.
 * It reuses the enrolled encrypted speaker embedding and never stores raw audio.
 *
 * IMPORTANT: CAM++ is not Bengali-calibrated. This is advisory recognition only;
 * it must never authorize native actions or replace PIN/native confirmation.
 */
internal class LiveVoiceOwnerMonitor(
    context: Context,
    private val onResult: (String, String) -> Unit
) {
    companion object {
        private const val WINDOW_SAMPLES = 16_000 * 5
        private const val MATCH_THRESHOLD_PROVISIONAL = 0.75f
    }

    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Rumin-LiveOwnerVerify").apply { isDaemon = true }
    }
    private val processing = AtomicBoolean(false)
    private val window = FloatArray(WINDOW_SAMPLES)
    private var windowPosition = 0
    @Volatile private var running = true
    @Volatile private var ready = false
    @Volatile private var enrolled: FloatArray? = null
    @Volatile private var lastVerdict: Boolean? = null
    @Volatile private var lastScore: Float? = null

    fun start() {
        executor.execute {
            if (!running) return@execute
            if (!VoiceFingerprintProfileStore.hasEmbedding(appContext)) {
                onResult("Gemini Live চলছে; মালিকের Voice Profile পাওয়া যায়নি—আগে Voice Fingerprint সেটআপ করুন।", "listening")
                return@execute
            }
            onResult("Gemini Live-এর একই মাইক্রোফোন অডিওতে মালিকের কণ্ঠ যাচাইয়ের মডেল প্রস্তুত হচ্ছে…", "connecting")
            if (!VoiceFingerprintModel.ensureReady(appContext)) {
                onResult("Live Voice কণ্ঠ-পরিচয় চালু হয়নি: ${VoiceFingerprintModel.lastError ?: "ভয়েস মডেল প্রস্তুত করা যায়নি"}। Gemini Live স্বাভাবিকভাবে চলবে।", "listening")
                return@execute
            }
            val profile = VoiceFingerprintProfileStore.loadEmbedding(appContext)
            if (profile == null) {
                onResult("সংরক্ষিত Voice Profile পড়া যায়নি। Gemini Live স্বাভাবিকভাবে চলবে; কণ্ঠ যাচাই বন্ধ।", "listening")
                return@execute
            }
            enrolled = profile
            ready = true
            onResult("মালিকের কণ্ঠ শনাক্তকরণ Gemini Live মাইক্রোফোনের সঙ্গে যুক্ত হয়েছে। ফলটি পরীক্ষামূলক, নিরাপত্তা অনুমোদন নয়।", "listening")
        }
    }

    @Synchronized
    fun acceptPcm16(bytes: ByteArray, count: Int) {
        if (!running || !ready || count < 2) return
        var offset = 0
        while (offset + 1 < count) {
            val sample = ((bytes[offset + 1].toInt() shl 8) or (bytes[offset].toInt() and 0xff)).toShort().toInt()
            window[windowPosition++] = sample / 32768.0f
            offset += 2
            if (windowPosition == WINDOW_SAMPLES) {
                val snapshot = window.copyOf()
                windowPosition = 0
                var sumSquares = 0.0
                for (value in snapshot) sumSquares += value.toDouble() * value
                val rms = kotlin.math.sqrt(sumSquares / snapshot.size)
                if (rms >= 0.008 && processing.compareAndSet(false, true)) {
                    try {
                        executor.execute { verify(snapshot) }
                    } catch (_: Exception) {
                        processing.set(false)
                        snapshot.fill(0f)
                    }
                } else {
                    snapshot.fill(0f)
                }
            }
        }
    }

    private fun verify(samples: FloatArray) {
        try {
            if (!running) return
            val reference = enrolled ?: return
            val candidate = VoiceFingerprintModel.createEmbedding(samples) ?: return
            try {
                val score = VoiceFingerprintVerifier.cosineSimilarity(reference, candidate) ?: return
                lastScore = score
                val matched = score >= MATCH_THRESHOLD_PROVISIONAL
                if (lastVerdict != matched) {
                    lastVerdict = matched
                    val result = if (matched) {
                        "Live Voice: সংরক্ষিত Voice Profile-এর সঙ্গে কণ্ঠের প্রাথমিক সাদৃশ্য পাওয়া গেছে (স্কোর ${"%.2f".format(java.util.Locale.US, score)})। এটি পরীক্ষামূলক ফল।"
                    } else {
                        "Live Voice: সংরক্ষিত Voice Profile-এর সঙ্গে কণ্ঠের প্রাথমিক সাদৃশ্য মেলেনি (স্কোর ${"%.2f".format(java.util.Locale.US, score)})।"
                    }
                    onResult(result, "listening")
                }
            } finally {
                candidate.fill(0f)
            }
        } catch (_: Exception) {
            onResult("Live Voice কণ্ঠ যাচাইয়ে সমস্যা হয়েছে; Gemini কথোপকথন চালু আছে।", "listening")
        } finally {
            samples.fill(0f)
            processing.set(false)
        }
    }

    fun statusSnapshot(): JSONObject {
        val currentVerdict = lastVerdict
        val status = when {
            !running -> "stopped"
            !ready -> "not_ready"
            currentVerdict == true -> "provisional_match"
            currentVerdict == false -> "provisional_no_match"
            else -> "awaiting_voice_sample"
        }
        return JSONObject()
            .put("available", ready)
            .put("profile_loaded", enrolled != null)
            .put("status", status)
            .put("similarity_score", lastScore ?: JSONObject.NULL)
            .put("provisional_threshold", MATCH_THRESHOLD_PROVISIONAL)
            .put("provisional_only", true)
            .put("authentication_allowed", false)
    }

    fun stop() {
        running = false
        ready = false
        synchronized(this) {
            window.fill(0f)
            windowPosition = 0
        }
        enrolled?.fill(0f)
        enrolled = null
        executor.shutdownNow()
    }
}

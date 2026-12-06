package com.ruminai.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlin.math.sqrt

internal data class AudioCaptureResult(val samples: FloatArray? = null, val error: String? = null) {
    val success: Boolean get() = samples != null
}

/** Consent-triggered, in-memory 16 kHz mono capture. No raw audio is written to disk. */
internal object VoiceFingerprintAudioRecorder {
    private const val SAMPLE_RATE = 16_000

    fun record(context: Context, seconds: Int, onSecond: (Int) -> Unit = {}): AudioCaptureResult {
        if (seconds !in 3..10) return AudioCaptureResult(error = "রেকর্ডিং সময়সীমা অবৈধ।")
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            return AudioCaptureResult(error = "মাইক্রোফোন অনুমতি নেই। Android App permissions থেকে Microphone অনুমতি দিন।")
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return AudioCaptureResult(error = "ফোনের অডিও সিস্টেম রেকর্ডিং বাফার তৈরি করতে পারেনি (code $minBuffer)।")
        val recorder = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, SAMPLE_RATE * 2))
        } catch (e: SecurityException) {
            return AudioCaptureResult(error = "Android মাইক্রোফোন অ্যাক্সেস আটকে দিয়েছে: ${e.message ?: "SecurityException"}")
        } catch (e: Exception) {
            return AudioCaptureResult(error = "অডিও রেকর্ডার তৈরি হয়নি: ${e.message ?: e.javaClass.simpleName}")
        }
        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED)
                return AudioCaptureResult(error = "AudioRecord initialize হয়নি। অন্য অ্যাপ মাইক্রোফোন ব্যবহার করছে কি না দেখুন।")
            val pcm = ShortArray(SAMPLE_RATE * seconds)
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING)
                return AudioCaptureResult(error = "মাইক্রোফোন রেকর্ডিং শুরু করতে পারেনি।")
            var offset = 0
            var lastSecond = -1
            val started = SystemClock.elapsedRealtime()
            val deadline = started + (seconds + 8L) * 1000L
            while (offset < pcm.size && SystemClock.elapsedRealtime() < deadline) {
                val read = recorder.read(pcm, offset, pcm.size - offset, AudioRecord.READ_BLOCKING)
                if (read < 0) return AudioCaptureResult(error = "মাইক্রোফোন থেকে অডিও পড়তে ব্যর্থ (AudioRecord code $read)।")
                if (read > 0) offset += read
                val elapsed = ((SystemClock.elapsedRealtime() - started) / 1000L).toInt().coerceIn(0, seconds)
                if (elapsed != lastSecond) { lastSecond = elapsed; onSecond(elapsed) }
            }
            if (offset != pcm.size) return AudioCaptureResult(error = "রেকর্ডিং সময়মতো সম্পূর্ণ হয়নি ($offset/${pcm.size} samples)।")
            var energy = 0.0
            val output = FloatArray(pcm.size) { index ->
                val value = pcm[index] / 32768.0f
                energy += value.toDouble() * value
                value
            }
            pcm.fill(0)
            val rms = sqrt(energy / output.size)
            if (!rms.isFinite() || rms < 0.003) {
                output.fill(0f)
                return AudioCaptureResult(error = "মাইক্রোফোনে পর্যাপ্ত কণ্ঠ শোনা যায়নি। মাইক্রোফোনের কাছে স্বাভাবিক স্বরে আবার বলুন।")
            }
            return AudioCaptureResult(samples = output)
        } catch (e: SecurityException) {
            return AudioCaptureResult(error = "রেকর্ডিং চলাকালে মাইক্রোফোন অনুমতি হারিয়েছে: ${e.message ?: "SecurityException"}")
        } catch (e: Exception) {
            return AudioCaptureResult(error = "অডিও রেকর্ডিং ব্যর্থ: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            try { if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop() } catch (_: Exception) {}
            try { recorder.release() } catch (_: Exception) {}
        }
    }
}

package com.ruminai.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlin.math.sqrt

/**
 * Captures short, consent-triggered speech samples in memory only.
 * No audio file is created; callers should zero the returned buffer after use.
 */
internal object VoiceFingerprintAudioRecorder {
    private const val SAMPLE_RATE = 16_000

    fun record(context: Context, seconds: Int): FloatArray? {
        if (seconds !in 3..10) return null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null

        val minBuffer = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuffer <= 0) return null

        val sampleCount = SAMPLE_RATE * seconds
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, SAMPLE_RATE * 2)
            )
        } catch (_: SecurityException) {
            return null
        } catch (_: Exception) {
            return null
        }

        try {
            if (recorder.state != AudioRecord.STATE_INITIALIZED) return null
            val pcm = ShortArray(sampleCount)
            recorder.startRecording()
            if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) return null

            var offset = 0
            val deadline = System.nanoTime() + (seconds + 8L) * 1_000_000_000L
            while (offset < sampleCount && System.nanoTime() < deadline) {
                val read = recorder.read(
                    pcm,
                    offset,
                    sampleCount - offset,
                    AudioRecord.READ_BLOCKING
                )
                if (read < 0) return null
                if (read > 0) offset += read
            }
            if (offset != sampleCount) return null

            var energy = 0.0
            val output = FloatArray(sampleCount) { index ->
                val value = pcm[index] / 32768.0f
                energy += value.toDouble() * value
                value
            }
            pcm.fill(0)
            val rms = sqrt(energy / sampleCount)
            if (!rms.isFinite() || rms < 0.003) {
                output.fill(0f)
                return null
            }
            return output
        } catch (_: SecurityException) {
            return null
        } catch (_: Exception) {
            return null
        } finally {
            try {
                if (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            } catch (_: Exception) {}
            try { recorder.release() } catch (_: Exception) {}
        }
    }
}

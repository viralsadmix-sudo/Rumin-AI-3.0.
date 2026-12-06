package com.ruminai.app

/**
 * Pure Kotlin scoring for speaker embeddings produced by a compatible,
 * validated speaker encoder. This class does not extract embeddings from audio.
 */
internal object VoiceFingerprintVerifier {
    data class MatchResult(val similarity: Float, val matched: Boolean)

    fun cosineSimilarity(first: FloatArray, second: FloatArray): Float? {
        if (first.size != second.size || first.isEmpty()) return null
        var dot = 0.0
        var firstNorm = 0.0
        var secondNorm = 0.0
        for (index in first.indices) {
            val a = first[index].toDouble()
            val b = second[index].toDouble()
            if (!a.isFinite() || !b.isFinite()) return null
            dot += a * b
            firstNorm += a * a
            secondNorm += b * b
        }
        if (firstNorm <= 1e-12 || secondNorm <= 1e-12) return null
        return (dot / (kotlin.math.sqrt(firstNorm) * kotlin.math.sqrt(secondNorm)))
            .coerceIn(-1.0, 1.0).toFloat()
    }

    /**
     * The threshold must come from device/model calibration; no universal
     * threshold is assumed here.
     */
    fun verify(
        enrolledEmbedding: FloatArray,
        candidateEmbedding: FloatArray,
        calibratedThreshold: Float
    ): MatchResult? {
        if (!calibratedThreshold.isFinite() || calibratedThreshold !in -1f..1f) return null
        val score = cosineSimilarity(enrolledEmbedding, candidateEmbedding) ?: return null
        return MatchResult(score, score >= calibratedThreshold)
    }

    fun aggregate(embeddings: List<FloatArray>): FloatArray? {
        if (embeddings.isEmpty()) return null
        val dimensions = embeddings.first().size
        if (dimensions == 0 || embeddings.any { it.size != dimensions }) return null
        val sums = DoubleArray(dimensions)
        for (embedding in embeddings) {
            var normSquared = 0.0
            for (value in embedding) {
                if (!value.isFinite()) return null
                normSquared += value.toDouble() * value
            }
            if (normSquared <= 1e-12) return null
            val norm = kotlin.math.sqrt(normSquared)
            for (i in embedding.indices) sums[i] += embedding[i] / norm
        }
        val mean = FloatArray(dimensions) { (sums[it] / embeddings.size).toFloat() }
        val normSquared = mean.sumOf { it.toDouble() * it }
        if (!normSquared.isFinite() || normSquared <= 1e-12) return null
        val norm = kotlin.math.sqrt(normSquared).toFloat()
        return FloatArray(dimensions) { mean[it] / norm }
    }
}

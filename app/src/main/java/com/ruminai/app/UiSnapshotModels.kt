package com.ruminai.app

import java.security.MessageDigest

/** Safe, bounded representation of one visible Accessibility node. */
internal data class UiNodeSnapshot(
    val index: Int,
    val text: String,
    val description: String,
    val viewId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val focusable: Boolean,
    val focused: Boolean,
    val scrollable: Boolean,
    val enabled: Boolean,
    val visible: Boolean,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val sensitive: Boolean = false
) {
    val label: String get() = listOf(text, description).filter { it.isNotBlank() }.distinct().joinToString(" ")

    fun safeForModel(): UiNodeSnapshot = if (!sensitive) this else copy(
        text = if (text.isBlank()) "" else "[REDACTED]",
        description = if (description.isBlank()) "" else "[REDACTED]"
    )
}

/** Immutable snapshot; fingerprint changes when the observed UI meaningfully changes. */
internal data class UiSnapshot(
    val packageName: String,
    val windowClass: String,
    val capturedAt: Long,
    val nodes: List<UiNodeSnapshot>
) {
    val fingerprint: String by lazy {
        val stable = buildString {
            append(packageName).append('|').append(windowClass)
            nodes.forEach { node ->
                append('|').append(node.index).append(':').append(node.label)
                append(':').append(node.viewId).append(':').append(node.clickable)
                append(':').append(node.editable).append(':').append(node.left).append(',')
                    .append(node.top).append(',').append(node.right).append(',').append(node.bottom)
            }
        }
        MessageDigest.getInstance("SHA-256").digest(stable.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
    }

    fun safeForModel(): UiSnapshot = copy(nodes = nodes.map { it.safeForModel() })
}

/** Bounded in-memory cache. It deliberately does not persist screen contents. */
internal class UiSnapshotCache(private val maxAgeMs: Long = 5_000L) {
    @Volatile private var latest: UiSnapshot? = null

    fun update(snapshot: UiSnapshot) {
        latest = snapshot.safeForModel()
    }

    fun current(now: Long = System.currentTimeMillis()): UiSnapshot? {
        val value = latest ?: return null
        return value.takeIf { now >= it.capturedAt && now - it.capturedAt <= maxAgeMs }
    }

    fun invalidate() { latest = null }
}

internal enum class TargetStatus { FOUND, PARTIAL_MATCH, AMBIGUOUS, NOT_FOUND }

internal data class TargetResolution(
    val status: TargetStatus,
    val node: UiNodeSnapshot? = null,
    val confidence: Double = 0.0,
    val candidateIndices: List<Int> = emptyList(),
    val reason: String
)

/** Conservative selector resolver: exact matches first; never chooses among tied candidates. */
internal object UiTargetResolver {
    fun resolve(snapshot: UiSnapshot, query: String): TargetResolution {
        val wanted = query.trim().lowercase()
        if (wanted.isBlank()) return TargetResolution(TargetStatus.NOT_FOUND, reason = "Empty selector")
        val candidates = snapshot.nodes.filter { it.visible && it.enabled && !it.sensitive }
        val scored = candidates.mapNotNull { node ->
            val label = node.label.lowercase()
            val id = node.viewId.lowercase()
            val score = when {
                label == wanted -> 1.0
                id == wanted -> 0.98
                label.contains(wanted) -> 0.72
                id.contains(wanted) -> 0.68
                else -> 0.0
            }
            if (score == 0.0) null else node to score
        }.sortedByDescending { it.second }

        if (scored.isEmpty()) return TargetResolution(
            TargetStatus.NOT_FOUND, reason = "No visible enabled node matches selector"
        )
        val bestScore = scored.first().second
        val best = scored.filter { it.second == bestScore }
        if (best.size != 1) return TargetResolution(
            TargetStatus.AMBIGUOUS,
            confidence = bestScore,
            candidateIndices = best.map { it.first.index },
            reason = "Multiple nodes have the same best match; no action is safe"
        )
        val (node, score) = best.single()
        if (score < 0.98) return TargetResolution(
            TargetStatus.PARTIAL_MATCH,
            confidence = score,
            candidateIndices = listOf(node.index),
            reason = "Partial selector match; exact label or view ID is required before dispatch"
        )
        return TargetResolution(
            TargetStatus.FOUND, node, score, listOf(node.index), "Exact selector match"
        )
    }
}

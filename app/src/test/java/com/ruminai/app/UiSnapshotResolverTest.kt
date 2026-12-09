package com.ruminai.app

import org.junit.Assert.*
import org.junit.Test

/** Phase 1 regression contract: selectors must be unique and screen data must be redacted. */
class UiSnapshotResolverTest {
    private fun node(index: Int, text: String, viewId: String = "", clickable: Boolean = true) =
        UiNodeSnapshot(index, text, "", viewId, "android.widget.Button", clickable,
            false, true, false, false, true, true, 0, 0, 100, 50)

    @Test fun uniqueExactLabelIsFound() {
        val snapshot = UiSnapshot("com.example", "Main", 1000, listOf(node(0, "Search")))
        val result = UiTargetResolver.resolve(snapshot, "Search")
        assertEquals(TargetStatus.FOUND, result.status)
        assertEquals(1.0, result.confidence, 0.0)
        assertEquals(0, result.node?.index)
    }

    @Test fun partialLabelIsNotSafeToClick() {
        val snapshot = UiSnapshot("com.example", "Main", 1000, listOf(node(0, "Send message")))
        val result = UiTargetResolver.resolve(snapshot, "Send")
        assertEquals(TargetStatus.PARTIAL_MATCH, result.status)
        assertEquals(0.72, result.confidence, 0.0)
        assertNull(result.node)
        assertEquals(listOf(0), result.candidateIndices)
    }

    @Test fun partialViewIdIsNotSafeToClick() {
        val snapshot = UiSnapshot("com.example", "Main", 1000,
            listOf(node(0, "Find results", "com.example:id/search_button")))
        val result = UiTargetResolver.resolve(snapshot, "search")
        assertEquals(TargetStatus.PARTIAL_MATCH, result.status)
        assertEquals(0.68, result.confidence, 0.0)
        assertNull(result.node)
    }

    @Test fun exactViewIdIsFound() {
        val snapshot = UiSnapshot("com.example", "Main", 1000,
            listOf(node(0, "Find results", "com.example:id/search_button")))
        val result = UiTargetResolver.resolve(snapshot, "com.example:id/search_button")
        assertEquals(TargetStatus.FOUND, result.status)
        assertEquals(0.98, result.confidence, 0.0)
    }

    @Test fun repeatedExactLabelsAreAmbiguous() {
        val snapshot = UiSnapshot("com.example", "Main", 1000,
            listOf(node(0, "Search"), node(1, "Search")))
        val result = UiTargetResolver.resolve(snapshot, "Search")
        assertEquals(TargetStatus.AMBIGUOUS, result.status)
        assertEquals(listOf(0, 1), result.candidateIndices)
        assertNull(result.node)
    }

    @Test fun missingSelectorIsNotFound() {
        val result = UiTargetResolver.resolve(
            UiSnapshot("com.example", "Main", 1000, listOf(node(0, "Home"))), "Search"
        )
        assertEquals(TargetStatus.NOT_FOUND, result.status)
    }

    @Test fun sensitiveNodeIsRedactedBeforeModelUse() {
        val secret = node(0, "123456", "password_field").copy(editable = true, sensitive = true)
        val safe = UiSnapshot("com.example", "Login", 1000, listOf(secret)).safeForModel()
        assertEquals("[REDACTED]", safe.nodes.single().text)
        assertTrue(safe.nodes.single().sensitive)
        assertEquals(TargetStatus.NOT_FOUND, UiTargetResolver.resolve(safe, "123456").status)
    }

    @Test fun cacheExpiresAndInvalidates() {
        val cache = UiSnapshotCache(500)
        cache.update(UiSnapshot("com.example", "Main", 1000, listOf(node(0, "Home"))))
        assertNotNull(cache.current(1200))
        assertNull(cache.current(1600))
        cache.invalidate()
        assertNull(cache.current(1200))
    }

    @Test fun fingerprintIsStableForSameSnapshot() {
        val snapshot = UiSnapshot("com.example", "Main", 1000, listOf(node(0, "Home")))
        assertEquals(snapshot.fingerprint, snapshot.fingerprint)
    }
}

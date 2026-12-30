package com.stuteam.secura.flow.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionCleanerTest {

    private class FakeCache(
        override val name: String,
        private val shouldThrow: Boolean = false,
        private val onClear: () -> Unit = {}
    ) : TransientCache {
        var cleared = 0
        override fun clear() {
            cleared++
            onClear()
            if (shouldThrow) throw IllegalStateException("boom-$name")
        }
    }

    @Test
    fun `all caches and references cleared on success`() {
        val a = FakeCache("ocr")
        val b = FakeCache("speech")
        var refsReleased = false

        val report = SessionCleaner(listOf(a, b)) { refsReleased = true }.cleanup()

        assertEquals(listOf("ocr", "speech", SessionCleaner.REFERENCE_TARGET), report.cleared)
        assertTrue(report.isClean)
        assertEquals(1, a.cleared)
        assertEquals(1, b.cleared)
        assertTrue(refsReleased)
    }

    @Test
    fun `one failing cache does not block others or reference release`() {
        val bad = FakeCache("bad", shouldThrow = true)
        val good = FakeCache("good")
        var refsReleased = false

        val report = SessionCleaner(listOf(bad, good)) { refsReleased = true }.cleanup()

        assertFalse(report.isClean)
        assertTrue(report.failures.containsKey("bad"))
        assertTrue(report.cleared.contains("good"))
        assertTrue(report.cleared.contains(SessionCleaner.REFERENCE_TARGET))
        assertEquals(1, good.cleared)
        assertTrue(refsReleased)
    }

    @Test
    fun `reference release failure is recorded but caches already cleared`() {
        val a = FakeCache("ocr")
        val report = SessionCleaner(listOf(a)) { throw RuntimeException("refs") }.cleanup()

        assertEquals(1, a.cleared)
        assertTrue(report.failures.containsKey(SessionCleaner.REFERENCE_TARGET))
    }

    @Test
    fun `cleanup is idempotent`() {
        val a = FakeCache("ocr")
        val cleaner = SessionCleaner(listOf(a))

        cleaner.cleanup()
        cleaner.cleanup()

        assertEquals(2, a.cleared)
    }
}

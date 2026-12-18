package com.stuteam.secura.flow.speak

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChimeGateTest {

    private var now = 0L
    private fun gate() = ChimeGate(clock = { now })

    @Test
    fun `first speak always chimes`() {
        assertTrue(gate().shouldChime())
    }

    @Test
    fun `within five seconds skips chime`() {
        val g = gate()
        now = 10_000L
        assertTrue(g.shouldChime())
        now = 13_000L   // 3 秒后
        assertFalse(g.shouldChime())
        now = 14_999L   // 距上次 1999ms
        assertFalse(g.shouldChime())
    }

    @Test
    fun `beyond five seconds chimes again`() {
        val g = gate()
        now = 0L
        assertTrue(g.shouldChime())
        now = 5_001L
        assertTrue(g.shouldChime())
    }

    @Test
    fun `exactly five seconds still skips`() {
        val g = gate()
        now = 0L
        assertTrue(g.shouldChime())
        now = 5_000L
        assertFalse(g.shouldChime())
    }

    @Test
    fun `reset restores first chime`() {
        val g = gate()
        now = 0L
        assertTrue(g.shouldChime())
        now = 2_000L
        assertFalse(g.shouldChime())
        g.reset()
        now = 2_000L
        assertTrue(g.shouldChime())
    }
}

package com.stuteam.secura.flow

import com.stuteam.secura.recognize.GuideStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StepCompletionTrackerTest {

    private val tracker = StepCompletionTracker()
    private val step = GuideStep(1, "点小叉", intArrayOf(100, 200, 200, 300))

    @Test
    fun `on target completes and resets count`() {
        tracker.recordFailure()
        val v = tracker.evaluate(step, TapPoint(150, 250), guarding = true)
        assertTrue(v is StepVerdict.Completed)
        assertEquals(0, tracker.failures)
        assertFalse(tracker.shouldFallback())
    }

    @Test
    fun `missed target increments failures`() {
        val v = tracker.evaluate(step, TapPoint(240, 250), guarding = true)
        assertTrue(v is StepVerdict.Retry)
        assertEquals(1, tracker.failures)
        assertFalse(tracker.shouldFallback())
    }

    @Test
    fun `two misses trigger fallback`() {
        tracker.evaluate(step, TapPoint(240, 250), guarding = true)
        val second = tracker.evaluate(step, TapPoint(245, 250), guarding = true)
        assertTrue(second is StepVerdict.Retry)
        assertTrue((second as StepVerdict.Retry).fallbackTriggered)
        assertTrue(tracker.shouldFallback())
    }

    @Test
    fun `outside area does not count as failure`() {
        tracker.evaluate(step, TapPoint(800, 900), guarding = true)
        val v = tracker.evaluate(step, TapPoint(801, 901), guarding = true)
        assertTrue(v is StepVerdict.Ignored)
        assertEquals(0, tracker.failures)
    }

    @Test
    fun `null target rect is no target`() {
        val textOnly = GuideStep(1, "只给文字", null)
        val v = tracker.evaluate(textOnly, TapPoint(10, 10), guarding = true)
        assertTrue(v is StepVerdict.NoTarget)
    }

    @Test
    fun `not guarding returns not guarding`() {
        val v = tracker.evaluate(step, TapPoint(150, 250), guarding = false)
        assertEquals(StepVerdict.NotGuarding, v)
    }

    @Test
    fun `reset for next step clears count`() {
        tracker.recordFailure()
        tracker.recordFailure()
        assertTrue(tracker.shouldFallback())
        tracker.resetForNextStep()
        assertEquals(0, tracker.failures)
        assertFalse(tracker.shouldFallback())
    }
}

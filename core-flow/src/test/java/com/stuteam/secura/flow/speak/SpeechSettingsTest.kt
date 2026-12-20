package com.stuteam.secura.flow.speak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechSettingsTest {

    private fun settings(store: InMemorySpeechSettingsStore = InMemorySpeechSettingsStore()) =
        SpeechSettings(store)

    @Test
    fun `default rate and muted`() {
        val s = settings()
        assertEquals(SpeechSpeed.DEFAULT_RATE, s.rate, 0f)
        assertFalse(s.muted)
    }

    @Test
    fun `persisted rate restored on new settings`() {
        val store = InMemorySpeechSettingsStore()
        val first = settings(store)
        first.setRate(0.7f)

        val second = settings(store)
        assertEquals(0.7f, second.rate, 0f)
    }

    @Test
    fun `out of range rate clamps and persists`() {
        val s = settings()
        s.setRate(1.5f)
        assertEquals(SpeechSpeed.MAX_RATE, s.rate, 0f)

        s.setRate(0.1f)
        assertEquals(SpeechSpeed.MIN_RATE, s.rate, 0f)
    }

    @Test
    fun `nan rate falls back to default`() {
        val s = settings()
        s.setRate(Float.NaN)
        assertEquals(SpeechSpeed.DEFAULT_RATE, s.rate, 0f)
    }

    @Test
    fun `muted persisted and restored`() {
        val store = InMemorySpeechSettingsStore()
        settings(store).setMuted(true)
        assertTrue(settings(store).muted)
    }

    @Test
    fun `reset to defaults clears persisted values`() {
        val store = InMemorySpeechSettingsStore()
        val s = settings(store)
        s.setRate(0.6f)
        s.setMuted(true)
        s.resetToDefaults()
        assertEquals(SpeechSpeed.DEFAULT_RATE, s.rate, 0f)
        assertFalse(s.muted)
        assertFalse(settings(store).muted)
    }
}

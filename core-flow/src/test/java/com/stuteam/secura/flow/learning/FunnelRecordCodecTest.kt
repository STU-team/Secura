package com.stuteam.secura.flow.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FunnelRecordCodecTest {

    private fun sample(): GuideFunnelRecord = GuideFunnelRecord(
        guideId = "hospital_register",
        startedAtMs = 1_700_000_000_000L,
        endedAtMs = 1_700_000_060_000L,
        endReason = FunnelEndReason.COMPLETED,
        totalDurationMs = 60_000L,
        stepStats = listOf(
            StepFunnelStat("s1", 12_000L, 1, 2, 0, true),
            StepFunnelStat("s2", 48_000L, 0, 0, 1, true)
        )
    )

    @Test
    fun `encode decode round trip preserves all fields`() {
        val raw = FunnelRecordCodec.encode(sample())
        val decoded = FunnelRecordCodec.decode(raw)

        requireNotNull(decoded)
        assertEquals("hospital_register", decoded.guideId)
        assertEquals(1_700_000_000_000L, decoded.startedAtMs)
        assertEquals(1_700_000_060_000L, decoded.endedAtMs)
        assertEquals(FunnelEndReason.COMPLETED, decoded.endReason)
        assertEquals(60_000L, decoded.totalDurationMs)
        assertEquals(2, decoded.stepStats.size)

        val s1 = decoded.stepStats[0]
        assertEquals("s1", s1.stepId)
        assertEquals(12_000L, s1.dwellMs)
        assertEquals(1, s1.retryCount)
        assertEquals(2, s1.hintCount)
        assertEquals(0, s1.errorCount)
        assertTrue(s1.completed)
        assertEquals(1, decoded.stepStats[1].errorCount)
    }

    @Test
    fun `encodeAll decodeAll handles multiple lines and blank lines`() {
        val text = FunnelRecordCodec.encodeAll(listOf(sample(), sample()))
        val decoded = FunnelRecordCodec.decodeAll("\n$text\n\n")
        assertEquals(2, decoded.size)
    }

    @Test
    fun `corrupt lines are skipped without losing good records`() {
        val good = FunnelRecordCodec.encode(sample())
        val mixed = listOf(
            "garbage-line",
            "v1|only|three",
            "v2|hospital_register|1|2|COMPLETED|3|",
            good,
            "v1|bad-guide|not-a-number|2|COMPLETED|3|"
        ).joinToString("\n")

        val decoded = FunnelRecordCodec.decodeAll(mixed)
        assertEquals(1, decoded.size)
        assertEquals("hospital_register", decoded.single().guideId)
    }

    @Test
    fun `blank input decodes to empty`() {
        assertNull(FunnelRecordCodec.decode(null))
        assertNull(FunnelRecordCodec.decode("   "))
        assertTrue(FunnelRecordCodec.decodeAll(null).isEmpty())
        assertTrue(FunnelRecordCodec.decodeAll("").isEmpty())
    }

    @Test
    fun `unknown end reason and unsafe step id are tolerated`() {
        val raw = FunnelRecordCodec.encode(sample())
        val tampered = raw.replace("COMPLETED", "MYSTERY")
        assertNull(FunnelRecordCodec.decode(tampered))

        val unsafeStep = FunnelRecordCodec.encode(
            sample().copy(stepStats = listOf(StepFunnelStat("微信", 1, 0, 0, 0, false)))
        )
        val decoded = FunnelRecordCodec.decode(unsafeStep)
        requireNotNull(decoded)
        assertEquals("unknown", decoded.stepStats.single().stepId)
    }
}

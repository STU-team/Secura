package com.stuteam.secura.flow.speak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechSpeedTest {

    @Test
    fun `default rate is 0_8`() {
        assertEquals(0.8f, SpeechSpeed.DEFAULT_RATE)
    }

    @Test
    fun `rate below min clamps to min`() {
        assertEquals(SpeechSpeed.MIN_RATE, SpeechSpeed.clamp(0.1f))
    }

    @Test
    fun `rate above max clamps to max`() {
        assertEquals(SpeechSpeed.MAX_RATE, SpeechSpeed.clamp(1.5f))
    }

    @Test
    fun `nan falls back to default`() {
        assertEquals(SpeechSpeed.DEFAULT_RATE, SpeechSpeed.clamp(Float.NaN))
    }

    @Test
    fun `valid rate stays unchanged`() {
        assertEquals(0.7f, SpeechSpeed.clamp(0.7f))
    }
}

class SentenceSplitterTest {

    @Test
    fun `blank text yields empty`() {
        assertTrue(SentenceSplitter.split("  ").isEmpty())
        assertTrue(SentenceSplitter.split(null).isEmpty())
    }

    @Test
    fun `splits by chinese punctuation`() {
        val parts = SentenceSplitter.split("您先别动，这一页是广告，不是您要用的东西。")
        assertEquals(3, parts.size)
        assertTrue(parts.first().startsWith("您先别动"))
    }

    @Test
    fun `long sentence without punctuation is chunked`() {
        val long = "这是一段没有任何标点符号而且字数明显超过二十个上限的长文本需要被兜底切分"
        val parts = SentenceSplitter.split(long)
        assertTrue(parts.size > 1)
        parts.forEach { assertTrue(it.length <= 20) }
    }

    @Test
    fun `short single sentence kept whole`() {
        val parts = SentenceSplitter.split("先停一下。")
        assertEquals(1, parts.size)
        assertEquals("先停一下。", parts.first())
    }
}

class SpeakQueueTest {

    private fun queue() = SpeakQueue()

    @Test
    fun `enqueue splits and pending count matches`() {
        val q = queue()
        val n = q.enqueue("第一句，第二句。")
        assertEquals(2, n)
        assertEquals(SpeakState.PENDING, q.state)
    }

    @Test
    fun `next advances and marks current`() {
        val q = queue()
        q.enqueue("第一句，第二句。")
        val first = q.next()
        assertEquals("第一句，", first?.text)
        assertEquals(SpeakState.SPEAKING, q.state)
        q.onItemDone()
        val second = q.next()
        assertEquals("第二句。", second?.text)
    }

    @Test
    fun `finish when no remaining`() {
        val q = queue()
        q.enqueue("只有一句。")
        q.next()
        q.onItemDone()
        assertEquals(SpeakState.FINISHED, q.state)
        assertNull(q.current)
    }

    @Test
    fun `interrupt clears queue`() {
        val q = queue()
        q.enqueue("第一句，第二句，第三句。")
        q.interrupt()
        assertEquals(SpeakState.INTERRUPTED, q.state)
        assertEquals(0, q.remaining())
        assertNull(q.next())
    }

    @Test
    fun `replay last requeues head`() {
        val q = queue()
        q.enqueue("第一句，第二句。")
        q.next()
        q.onItemDone()
        q.next()
        val ok = q.replayLast()
        assertTrue(ok)
        assertEquals(1, q.remaining())
        val repeat = q.next()
        assertTrue(repeat?.isRepeat == true)
    }

    @Test
    fun `replay without history returns false`() {
        assertFalse(queue().replayLast())
    }

    @Test
    fun `muted suspends but keeps queue`() {
        val q = queue()
        q.enqueue("第一句，第二句。")
        q.setMuted(true)
        assertTrue(q.isMuted())
        assertEquals(SpeakState.MUTED, q.state)
        // 取消静音后回到待播
        q.setMuted(false)
        assertEquals(SpeakState.PENDING, q.state)
    }

    @Test
    fun `reset clears all context`() {
        val q = queue()
        q.enqueue("第一句，第二句。")
        q.next()
        q.reset()
        assertEquals(SpeakState.IDLE, q.state)
        assertEquals(0, q.remaining())
        assertNull(q.current)
    }
}

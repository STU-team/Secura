package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.flow.speak.SpeakQueue
import com.stuteam.secura.flow.speak.SpeakState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import kotlin.concurrent.thread

class RiskSpeechArbitratorTest {

    private sealed interface Event {
        data object Stop : Event
        data class Step(val text: String) : Event
        data class Urgent(val text: String) : Event
    }

    private class RecordingSink : SpeechSink {
        val events: MutableList<Event> = Collections.synchronizedList(mutableListOf())
        override fun stop() { events.add(Event.Stop) }
        override fun speakStep(text: String) { events.add(Event.Step(text)) }
        override fun speakUrgent(text: String) { events.add(Event.Urgent(text)) }
    }

    private lateinit var sink: RecordingSink
    private lateinit var arb: RiskSpeechArbitrator
    private val high = GuideSafetyScriptResolver.highRisk()
    private val sos = GuideSafetyScriptResolver.sosAdvisory("只设置联系人，别真的拨打")

    @Before
    fun setUp() {
        sink = RecordingSink()
        arb = RiskSpeechArbitrator(sink)
    }

    @Test
    fun `normal step speech passes through`() {
        val r = arb.onStepSpeech("第一步提示")
        assertEquals(StepSpeechOutcome.SPOKEN, r.outcome)
        assertEquals(listOf(Event.Step("第一步提示")), sink.events)
    }

    @Test
    fun `blank step speech is ignored without touching sink`() {
        val r = arb.onStepSpeech("   ")
        assertEquals(StepSpeechOutcome.IGNORED_BLANK, r.outcome)
        assertTrue(sink.events.isEmpty())
    }

    @Test
    fun `risk preempts current step and locks later step speech out of queue`() {
        arb.onStepSpeech("正在播的第一步")

        val dispatch = arb.onSafetyStop(high)

        // 顺序铁律：旧步骤 → stop → 风险播报，且 stop 与 urgent 相邻。
        val stopIndex = sink.events.indexOfFirst { it is Event.Stop }
        assertTrue(stopIndex > 0)
        assertEquals(Event.Step("正在播的第一步"), sink.events[stopIndex - 1])
        assertEquals(Event.Stop, sink.events[stopIndex])
        assertTrue(sink.events[stopIndex + 1] is Event.Urgent)

        assertEquals(SafetySpeechKind.HIGH_RISK, dispatch.kind)
        assertTrue(dispatch.withinPreemptSla)
        assertTrue(dispatch.dispatchLatencyMs <= RiskSpeechArbitrator.RISK_PREEMPT_SLA_MS)
        assertTrue(arb.isSafetyLocked)
        assertEquals(1, arb.safetyDispatchCount)

        // 风险后再请求步骤语音：直接丢弃，绝不入队、不连播下一步。
        val after = arb.onStepSpeech("下一步指令")
        assertEquals(StepSpeechOutcome.DROPPED_SAFETY_LOCKED, after.outcome)
        assertEquals(1, arb.droppedStepSpeechCount)
        assertFalse(sink.events.drop(stopIndex + 1).any { it is Event.Step })
    }

    @Test
    fun `slow dispatch beyond 500ms is flagged but still delivered`() {
        var now = 0L
        val slowSink = object : SpeechSink {
            override fun stop() { now += 600L }
            override fun speakStep(text: String) = Unit
            override fun speakUrgent(text: String) = Unit
        }
        val slow = RiskSpeechArbitrator(slowSink) { now }

        val dispatch = slow.onSafetyStop(high)

        assertEquals(600L, dispatch.dispatchLatencyMs)
        assertFalse(dispatch.withinPreemptSla)
    }

    @Test
    fun `reset unlocks and stops so next lesson can speak`() {
        arb.onSafetyStop(high)
        assertTrue(arb.isSafetyLocked)

        arb.onSessionReset()

        assertFalse(arb.isSafetyLocked)
        assertTrue(sink.events.last() is Event.Stop)
        val r = arb.onStepSpeech("新课程第一步")
        assertEquals(StepSpeechOutcome.SPOKEN, r.outcome)
    }

    @Test
    fun `sos advisory preempts but does not lock subsequent steps`() {
        arb.onStepSpeech("进入启用步骤")

        val advisory = arb.onAdvisory(sos)

        assertEquals(SafetySpeechKind.SAFETY_ADVISORY, advisory.kind)
        assertFalse(arb.isSafetyLocked)
        val stopIndex = sink.events.indexOfFirst { it is Event.Stop }
        assertTrue(sink.events[stopIndex + 1] is Event.Urgent)

        val next = arb.onStepSpeech("继续下一步")
        assertEquals(StepSpeechOutcome.SPOKEN, next.outcome)
        assertTrue(sink.events.any { it is Event.Step && it.text == "继续下一步" })
    }

    @Test
    fun `concurrent step and risk calls never interleave step after risk stop`() {
        val workers = (1..8).map { worker ->
            thread {
                repeat(2000) { i -> arb.onStepSpeech("步骤$worker-$i") }
            }
        }
        Thread.sleep(20)
        arb.onSafetyStop(high)
        workers.forEach { it.join() }

        val stopIndex = sink.events.indexOfFirst { it is Event.Stop }
        assertTrue("风险 stop 必须出现", stopIndex >= 0)
        // 互斥不变量：风险 stop 之后不允许再出现任何普通步骤播报。
        assertFalse(
            "风险后出现步骤语音交叉：${sink.events.drop(stopIndex)}",
            sink.events.drop(stopIndex + 1).any { it is Event.Step }
        )
        assertTrue(sink.events[stopIndex + 1] is Event.Urgent)
    }

    @Test
    fun `risk clears real SpeakQueue so queued next sentences do not play`() {
        val queue = SpeakQueue()
        queue.enqueue("第一步的提示内容。第二步的提示内容。")
        queue.next() // 模拟第一句正在朗读，第二句仍在 pending

        val queueSink = object : SpeechSink {
            override fun stop() = queue.interrupt()
            override fun speakStep(text: String) { queue.enqueue(text) }
            override fun speakUrgent(text: String) { queue.enqueue(text) }
        }
        val gate = RiskSpeechArbitrator(queueSink)

        gate.onSafetyStop(high)

        // interrupt 清空旧队列后，风险话术重新入队（PENDING），旧步骤句已不存在。
        // 句数由 SentenceSplitter 按标点决定（含逗号切分），这里只断言确有风险句待播。
        assertEquals(SpeakState.PENDING, queue.state)
        assertTrue(queue.remaining() > 0)
        assertEquals(null, queue.current)

        // 旧步骤的两句都不应再被取出。
        val drained = generateSequence { queue.next()?.text }.toList()
        val all = drained.joinToString("")
        assertTrue(all.contains("密码"))
        assertFalse(all.contains("第一步"))
        assertFalse(all.contains("第二步"))

        // 锁定期的“下一步指令”不会进入队列。
        gate.onStepSpeech("下一步指令")
        assertEquals(0, queue.remaining())
        assertEquals(null, queue.next())
    }
}

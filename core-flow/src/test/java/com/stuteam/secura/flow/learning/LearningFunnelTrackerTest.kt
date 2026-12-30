package com.stuteam.secura.flow.learning

import com.stuteam.secura.flow.usageguide.GuideFixtures
import com.stuteam.secura.flow.usageguide.LessonEngine
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningFunnelTrackerTest {

    private var now = 0L
    private val clock: () -> Long = { now }

    @Test
    fun `dwell retry hints and errors aggregate per step`() {
        val t = LearningFunnelTracker(clock)
        t.start("g1", 0)

        t.enterStep("s1", 1_000)
        t.retryStep()
        t.recordHint()
        t.syncErrorCount("s1", 2)
        t.syncErrorCount("s1", 2) // 绝对值同步：重复快照不累加
        now = 2_500
        t.enterStep("s2", now) // 换步：s1 结算 1500ms 且完成

        val record = t.finish(FunnelEndReason.COMPLETED, 4_000)

        requireNotNull(record)
        assertEquals("g1", record.guideId)
        assertEquals(FunnelEndReason.COMPLETED, record.endReason)
        assertEquals(4_000L, record.totalDurationMs)
        assertEquals(2, record.stepStats.size)

        val s1 = record.stepStats[0]
        assertEquals("s1", s1.stepId)
        assertEquals(1_500L, s1.dwellMs)
        assertEquals(1, s1.retryCount)
        assertEquals(1, s1.hintCount)
        assertEquals(2, s1.errorCount)
        assertTrue(s1.completed)

        // COMPLETED 终态下最后一步视为完成，停留 1500ms。
        val s2 = record.stepStats[1]
        assertEquals("s2", s2.stepId)
        assertEquals(1_500L, s2.dwellMs)
        assertTrue(s2.completed)

        assertEquals(1, record.retryCount)
        assertEquals(1, record.hintCount)
        assertEquals(2, record.errorCount)
        assertEquals(2, record.completedStepCount)
    }

    @Test
    fun `mid session exit leaves current step incomplete and finishes once`() {
        val t = LearningFunnelTracker(clock)
        t.start("g1", 0)
        t.enterStep("s1", 100)
        t.retryStep()
        now = 900

        val first = t.finish(FunnelEndReason.EXITED, now)
        requireNotNull(first)
        assertEquals(FunnelEndReason.EXITED, first.endReason)
        assertFalse(first.stepStats.single().completed)
        assertEquals(800L, first.stepStats.single().dwellMs)

        // 重复结束不产生第二条记录。
        assertNull(t.finish(FunnelEndReason.EXITED, now))
        assertFalse(t.isActive)
    }

    @Test
    fun `start resets previous session`() {
        val t = LearningFunnelTracker(clock)
        t.start("g1", 0)
        t.enterStep("s1", 0)
        t.finish(FunnelEndReason.COMPLETED, 100)

        t.start("g2", 200)
        val r = t.finish(FunnelEndReason.INTERRUPTED, 300)
        requireNotNull(r)
        assertEquals("g2", r.guideId)
        assertTrue(r.stepStats.isEmpty())
    }

    @Test
    fun `unsafe guide id is sanitized before storage`() {
        val t = LearningFunnelTracker(clock)
        t.start("微信视频", 0)
        val r = t.finish(FunnelEndReason.EXITED, 10)
        assertEquals("unknown", requireNotNull(r).guideId)
    }

    @Test
    fun `back navigation accumulates dwell and does not mark left step complete`() {
        val t = LearningFunnelTracker(clock)
        t.start("g1", 0)

        t.enterStep("s1", 0)
        t.enterStep("s2", 1_000)          // 前进：s1 完成，停留 1000
        now = 2_000
        t.enterStep("s1", now, forward = false) // 回退：s2 未完成，停留 1000；s1 再次进入
        now = 3_000
        t.enterStep("s2", now, forward = true)  // 再前进：s1 第二轮停留 1000，累计 2000
        now = 4_000

        val r = t.finish(FunnelEndReason.COMPLETED, now)
        requireNotNull(r)
        val s1 = r.stepStats.first { it.stepId == "s1" }
        val s2 = r.stepStats.first { it.stepId == "s2" }
        assertEquals(2_000L, s1.dwellMs)
        assertTrue(s1.completed)
        assertEquals(2_000L, s2.dwellMs) // 1000 + 1000
        assertTrue(s2.completed)
    }

    @Test
    fun `error count survives step revisit reset as incremental sync`() {
        val t = LearningFunnelTracker(clock)
        t.start("g1", 0)
        t.enterStep("s1", 0)
        t.syncErrorCount("s1", 2)

        t.enterStep("s2", 100)
        t.enterStep("s1", 200, forward = false)
        t.syncErrorCount("s1", 0) // 引擎重进重置为 0，不得把历史 2 覆盖
        t.syncErrorCount("s1", 3) // 新一轮 3 个错误

        val r = t.finish(FunnelEndReason.EXITED, 400)
        requireNotNull(r)
        assertEquals(5, r.stepStats.first { it.stepId == "s1" }.errorCount)
    }

    @Test
    fun `practice stats carry retry and dwell for mastery alignment`() {
        val t = LearningFunnelTracker(clock)
        t.start("g1", 0)
        t.enterStep("s1", 0)
        t.retryStep()
        now = 500
        val r = t.finish(FunnelEndReason.COMPLETED, now)

        val stats = requireNotNull(r).toPracticeStats()
        assertEquals(1, stats.size)
        assertEquals(1, stats.single().retryCount)
        assertEquals(500L, stats.single().dwellMs)
        assertEquals("s1", stats.single().stepId)
    }
}

class FunnelViewStateBridgeTest {

    private var now = 0L
    private val store = InMemoryFunnelStore()
    private val bridge = FunnelViewStateBridge(store = store, clock = { now })

    private fun engine(): LessonEngine = LessonEngine { bridge.onView(it) }

    @Test
    fun `engine snapshots produce completed funnel with retry and dwell`() {
        val e = engine()
        val guide = GuideFixtures.guide(
            id = "g1",
            steps = arrayOf(GuideFixtures.step("s1"), GuideFixtures.step("s2"))
        )
        e.load(guide)
        e.start()

        now = 1_000
        e.beginWaiting()
        bridge.onRetryRequested() // 模拟 Policy.retryCurrentStep 的显式上报
        bridge.onHintSpoken()

        now = 1_500
        e.onOutcome(StepOutcome.COMPLETED) // s1 -> s2
        e.beginWaiting()

        now = 3_500
        e.onOutcome(StepOutcome.COMPLETED) // s2 -> REVIEW

        val record = store.all().single()
        assertEquals(FunnelEndReason.COMPLETED, record.endReason)
        assertEquals(3_500L, record.totalDurationMs)
        assertEquals(2, record.stepStats.size)

        val s1 = record.stepStats[0]
        assertEquals("s1", s1.stepId)
        assertEquals(1_500L, s1.dwellMs)
        assertEquals(1, s1.retryCount)
        assertEquals(1, s1.hintCount)
        assertTrue(s1.completed)

        val s2 = record.stepStats[1]
        assertEquals("s2", s2.stepId)
        assertEquals(2_000L, s2.dwellMs)
        assertTrue(s2.completed)
    }

    @Test
    fun `safety stop records once and later exit does not duplicate`() {
        val e = engine()
        val guide = GuideFixtures.guide(
            id = "g1",
            steps = arrayOf(GuideFixtures.step("s1"))
        )
        e.load(guide)
        e.start()
        e.beginWaiting()
        now = 500

        e.onOutcome(StepOutcome.BLOCKED) // SAFETY_STOPPED
        e.exit() // EXITED + IDLE，不应再产生 EXITED 记录

        val records = store.all()
        assertEquals(1, records.size)
        assertEquals(FunnelEndReason.SAFETY_STOPPED, records.single().endReason)
        assertFalse(records.single().stepStats.single().completed)
    }

    @Test
    fun `finishActive records interrupted when policy stops mid lesson`() {
        val e = engine()
        val guide = GuideFixtures.guide(
            id = "g1",
            steps = arrayOf(GuideFixtures.step("s1"))
        )
        e.load(guide)
        e.start()
        now = 300

        bridge.finishActive()

        val record = store.all().single()
        assertEquals(FunnelEndReason.INTERRUPTED, record.endReason)
        assertEquals(300L, record.totalDurationMs)
    }

    @Test
    fun `go previous maps to backward enter and keeps left step incomplete`() {
        val e = engine()
        val guide = GuideFixtures.guide(
            id = "g1",
            steps = arrayOf(GuideFixtures.step("s1"), GuideFixtures.step("s2"))
        )
        e.load(guide)
        e.start()

        now = 1_000
        e.beginWaiting()
        e.onOutcome(StepOutcome.COMPLETED) // 到 s2
        e.beginWaiting()

        now = 2_000
        e.goPrevious() // 回 s1，s2 尚未完成

        now = 3_000
        bridge.finishActive(FunnelEndReason.INTERRUPTED)

        val record = store.all().single()
        val s1 = record.stepStats.first { it.stepId == "s1" }
        val s2 = record.stepStats.first { it.stepId == "s2" }
        assertTrue(s1.completed)
        assertEquals(2_000L, s1.dwellMs) // 0..1000 + 2000..3000
        assertFalse(s2.completed)
        assertEquals(1_000L, s2.dwellMs)
    }
}

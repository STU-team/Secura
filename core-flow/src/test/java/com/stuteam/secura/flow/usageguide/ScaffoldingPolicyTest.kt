package com.stuteam.secura.flow.usageguide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScaffoldingPolicyTest {

    // ------------------------------------------------------------------
    // 起始级别推荐与手动降低（纯函数）
    // ------------------------------------------------------------------

    @Test
    fun `recommend initial level by completed lesson count`() {
        val c = ScaffoldingConfig()
        assertEquals(ScaffoldLevel.L1, ScaffoldingPolicy.recommendInitialLevel(0, null, c))
        assertEquals(ScaffoldLevel.L2, ScaffoldingPolicy.recommendInitialLevel(1, null, c))
        assertEquals(ScaffoldLevel.L3, ScaffoldingPolicy.recommendInitialLevel(2, null, c))
        assertEquals(ScaffoldLevel.L3, ScaffoldingPolicy.recommendInitialLevel(9, null, c))
    }

    @Test
    fun `user preferred level overrides completion count`() {
        val c = ScaffoldingConfig()
        assertEquals(
            ScaffoldLevel.L3,
            ScaffoldingPolicy.recommendInitialLevel(0, ScaffoldLevel.L3, c)
        )
        assertEquals(
            ScaffoldLevel.L1,
            ScaffoldingPolicy.recommendInitialLevel(5, ScaffoldLevel.L1, c)
        )
    }

    @Test
    fun `manual lower strengthens help one level at a time`() {
        assertEquals(ScaffoldLevel.L2, ScaffoldingPolicy.lowerDifficulty(ScaffoldLevel.L3))
        assertEquals(ScaffoldLevel.L1, ScaffoldingPolicy.lowerDifficulty(ScaffoldLevel.L2))
        assertEquals(ScaffoldLevel.L1, ScaffoldingPolicy.lowerDifficulty(ScaffoldLevel.L1))
    }

    @Test
    fun `hint mode mapping follows level and reveal state`() {
        // L1 始终完整引导
        assertEquals(
            HintMode.FULL_GUIDANCE,
            ScaffoldingPolicy.hintModeFor(ScaffoldLevel.L1, false, false)
        )
        // L2 延迟期短句，揭示后完整
        assertEquals(
            HintMode.SHORT_TEXT,
            ScaffoldingPolicy.hintModeFor(ScaffoldLevel.L2, false, false)
        )
        assertEquals(
            HintMode.FULL_GUIDANCE,
            ScaffoldingPolicy.hintModeFor(ScaffoldLevel.L2, true, false)
        )
        // 失败强制帮助时，即使未揭示也立即完整
        assertEquals(
            HintMode.FULL_GUIDANCE,
            ScaffoldingPolicy.hintModeFor(ScaffoldLevel.L2, false, true)
        )
        // L3 初始只给任务目标
        assertEquals(
            HintMode.TASK_GOAL,
            ScaffoldingPolicy.hintModeFor(ScaffoldLevel.L3, false, false)
        )
        assertEquals(
            HintMode.FULL_GUIDANCE,
            ScaffoldingPolicy.hintModeFor(ScaffoldLevel.L3, false, true)
        )
    }

    // ------------------------------------------------------------------
    // L1 带着做
    // ------------------------------------------------------------------

    @Test
    fun `L1 starts with highlight animation full speech and shield suggestion`() {
        val s = ScaffoldingSession(ScaffoldLevel.L1)
        val d = s.startStep(0L)

        assertEquals(ScaffoldLevel.L1, d.level)
        assertEquals(HintMode.FULL_GUIDANCE, d.hintMode)
        assertTrue(d.highlightVisible)
        assertTrue(d.gestureAnimationVisible)
        assertTrue(d.speakFullHint)
        assertTrue(d.shieldSuggested)
        assertFalse(d.canLowerDifficulty)
        assertTrue(d.autoChanged)
        assertEquals(ScaffoldChangeReason.STEP_CHANGED, d.changeReason)
    }

    // ------------------------------------------------------------------
    // L2 少提示：8 秒无正确操作才揭示
    // ------------------------------------------------------------------

    @Test
    fun `L2 shows only short text before 8 seconds and reveals at 8s`() {
        val s = ScaffoldingSession(ScaffoldLevel.L2)
        s.startStep(0L)

        val before = s.tick(7_999L)
        assertEquals(HintMode.SHORT_TEXT, before.hintMode)
        assertFalse(before.highlightVisible)
        assertFalse(before.speakFullHint)
        assertFalse(before.gestureAnimationVisible)
        assertFalse(before.autoChanged)

        val at = s.tick(8_000L)
        assertEquals(HintMode.FULL_GUIDANCE, at.hintMode)
        assertTrue(at.highlightVisible)
        assertTrue(at.speakFullHint)
        // L2 揭示给高亮和语音，但手势动画仅 L1 播放
        assertFalse(at.gestureAnimationVisible)
        assertFalse(at.shieldSuggested)
        assertTrue(at.autoChanged)
        assertEquals(ScaffoldChangeReason.L2_IDLE_REVEAL, at.changeReason)

        val after = s.tick(9_000L)
        assertFalse(after.autoChanged)
        assertEquals(HintMode.FULL_GUIDANCE, after.hintMode)
    }

    @Test
    fun `L2 idle timer is based on last correct action not wrong taps`() {
        val s = ScaffoldingSession(ScaffoldLevel.L2)
        s.startStep(0L)
        s.reportWrong(3_000L)   // 点错不是正确操作，不重置计时
        s.markCorrect(5_000L)   // 正确操作重置基准

        assertEquals(HintMode.SHORT_TEXT, s.tick(7_999L).hintMode)  // idle 2999
        assertEquals(HintMode.SHORT_TEXT, s.tick(12_999L).hintMode) // idle 7999
        val reveal = s.tick(13_000L)                                // idle 8000
        assertEquals(HintMode.FULL_GUIDANCE, reveal.hintMode)
    }

    @Test
    fun `L2 wrong actions do not auto downgrade to L1`() {
        val s = ScaffoldingSession(ScaffoldLevel.L2)
        s.startStep(0L)
        s.reportWrong(1_000L)
        val second = s.reportWrong(2_000L)

        assertEquals(ScaffoldLevel.L2, second.level)
        assertFalse(second.autoChanged)
        assertEquals(HintMode.SHORT_TEXT, second.hintMode)
        assertEquals(2, second.errorCount)
    }

    // ------------------------------------------------------------------
    // L3 自己试：任务目标 + 两次错误/超时/25s 宽限降级
    // ------------------------------------------------------------------

    @Test
    fun `L3 starts with task goal only`() {
        val s = ScaffoldingSession(ScaffoldLevel.L3)
        val d = s.startStep(0L)

        assertEquals(HintMode.TASK_GOAL, d.hintMode)
        assertFalse(d.highlightVisible)
        assertFalse(d.gestureAnimationVisible)
        assertFalse(d.speakFullHint)
        assertFalse(d.shieldSuggested)
        assertTrue(d.canLowerDifficulty)
    }

    @Test
    fun `L3 first error stays independent, second error lowers to L2 with immediate help`() {
        val s = ScaffoldingSession(ScaffoldLevel.L3)
        s.startStep(0L)

        val first = s.reportWrong(1_000L)
        assertEquals(ScaffoldLevel.L3, first.level)
        assertEquals(HintMode.TASK_GOAL, first.hintMode)
        assertFalse(first.autoChanged)

        val second = s.reportWrong(2_000L)
        assertEquals(ScaffoldLevel.L2, second.level)
        assertEquals(HintMode.FULL_GUIDANCE, second.hintMode)
        assertTrue(second.highlightVisible)
        assertTrue(second.speakFullHint)
        assertTrue(second.autoChanged)
        assertEquals(ScaffoldChangeReason.L3_ERROR_LIMIT, second.changeReason)
        assertEquals(2, second.errorCount)
    }

    @Test
    fun `L3 timeout lowers to L2 with immediate help`() {
        val s = ScaffoldingSession(ScaffoldLevel.L3)
        s.startStep(0L)

        val d = s.onTimeout(5_000L)
        assertEquals(ScaffoldLevel.L2, d.level)
        assertEquals(HintMode.FULL_GUIDANCE, d.hintMode)
        assertEquals(ScaffoldChangeReason.L3_TIMEOUT, d.changeReason)
    }

    @Test
    fun `L3 idle grace at 25 seconds lowers to L2`() {
        val s = ScaffoldingSession(ScaffoldLevel.L3)
        s.startStep(0L)

        val before = s.tick(24_999L)
        assertEquals(ScaffoldLevel.L3, before.level)
        assertEquals(HintMode.TASK_GOAL, before.hintMode)
        assertFalse(before.autoChanged)

        val at = s.tick(25_000L)
        assertEquals(ScaffoldLevel.L2, at.level)
        assertEquals(HintMode.FULL_GUIDANCE, at.hintMode)
        assertEquals(ScaffoldChangeReason.L3_IDLE_GRACE, at.changeReason)
    }

    // ------------------------------------------------------------------
    // 手动降低、准备页选择、换步与复位
    // ------------------------------------------------------------------

    @Test
    fun `manual lower strengthens help and reaches L1 floor`() {
        val s = ScaffoldingSession(ScaffoldLevel.L3)
        s.startStep(0L)

        val toL2 = s.manualLower(100L)
        assertEquals(ScaffoldLevel.L2, toL2.level)
        assertEquals(HintMode.FULL_GUIDANCE, toL2.hintMode)
        assertEquals(ScaffoldChangeReason.MANUAL_LOWER, toL2.changeReason)

        val toL1 = s.manualLower(200L)
        assertEquals(ScaffoldLevel.L1, toL1.level)
        assertTrue(toL1.gestureAnimationVisible)

        val floor = s.manualLower(300L)
        assertEquals(ScaffoldLevel.L1, floor.level)
        assertFalse(floor.autoChanged)
        assertNull(floor.changeReason)
    }

    @Test
    fun `selecting level from prep page restarts step timing`() {
        val s = ScaffoldingSession(ScaffoldLevel.L3)
        s.startStep(0L)
        val selected = s.selectLevel(ScaffoldLevel.L2, 1_000L)
        assertEquals(ScaffoldChangeReason.USER_SELECTED, selected.changeReason)
        assertEquals(HintMode.SHORT_TEXT, selected.hintMode)

        val before = s.tick(8_999L) // 距选择 7999ms
        assertEquals(HintMode.SHORT_TEXT, before.hintMode)
        val reveal = s.tick(9_000L) // 距选择 8000ms
        assertEquals(HintMode.FULL_GUIDANCE, reveal.hintMode)
        assertEquals(ScaffoldChangeReason.L2_IDLE_REVEAL, reveal.changeReason)
    }

    @Test
    fun `step change keeps level but resets per-step timing and forced help`() {
        val s = ScaffoldingSession(ScaffoldLevel.L3)
        s.startStep(0L)
        s.reportWrong(1_000L)
        s.reportWrong(2_000L) // 降到 L2 且 forcedHelp

        val next = s.startStep(5_000L)
        assertEquals(ScaffoldLevel.L2, next.level)
        assertEquals(0, next.errorCount)
        assertEquals(0L, next.idleMs)
        // 新一步按 L2 正常节奏：先短句，而不是把失败立即帮助带到每一步。
        assertEquals(HintMode.SHORT_TEXT, next.hintMode)
    }

    @Test
    fun `reset returns to chosen initial level and clears state`() {
        val s = ScaffoldingSession(ScaffoldLevel.L3)
        s.startStep(0L)
        s.reportWrong(1_000L)
        s.reportWrong(2_000L)
        s.reset(ScaffoldLevel.L1)

        val d = s.decision(3_000L)
        assertEquals(ScaffoldLevel.L1, d.level)
        assertEquals(HintMode.FULL_GUIDANCE, d.hintMode)
        assertEquals(0, d.errorCount)
        assertFalse(d.autoChanged)
    }

    // ------------------------------------------------------------------
    // 阈值可配置
    // ------------------------------------------------------------------

    @Test
    fun `custom thresholds take effect`() {
        val config = ScaffoldingConfig(
            l2DelayMs = 3_000L,
            l3IdleGraceMs = 10_000L,
            l3ErrorLimit = 3
        )
        val l2 = ScaffoldingSession(ScaffoldLevel.L2, config)
        l2.startStep(0L)
        assertEquals(HintMode.SHORT_TEXT, l2.tick(2_999L).hintMode)
        assertEquals(HintMode.FULL_GUIDANCE, l2.tick(3_000L).hintMode)

        val l3 = ScaffoldingSession(ScaffoldLevel.L3, config)
        l3.startStep(0L)
        assertEquals(ScaffoldLevel.L3, l3.reportWrong(1L).level)
        assertEquals(ScaffoldLevel.L3, l3.reportWrong(2L).level)
        // 阈值为 3：第 3 次错误才降级
        assertEquals(ScaffoldLevel.L2, l3.reportWrong(3L).level)

        val grace = ScaffoldingSession(ScaffoldLevel.L3, config)
        grace.startStep(0L)
        assertEquals(ScaffoldLevel.L3, grace.tick(9_999L).level)
        assertEquals(ScaffoldLevel.L2, grace.tick(10_000L).level)
    }

    @Test
    fun `decision is deterministic for same inputs`() {
        fun run(): ScaffoldingDecision {
            val s = ScaffoldingSession(ScaffoldLevel.L2)
            s.startStep(0L)
            return s.tick(8_000L)
        }
        assertEquals(run(), run())
    }
}

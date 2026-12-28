package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.ActionSpec
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.OverlayTouchMode
import com.stuteam.secura.recognize.usageguide.model.PageCondition
import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep
import com.stuteam.secura.recognize.usageguide.model.WrongActionPolicy
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonStepCompletionEvaluatorTest {

    private val rect = ScreenRect(100, 200, 300, 400) // 中心 (200,300)

    private fun step(
        id: String = "s1",
        action: ActionSpec? = ActionSpec(ActionType.TAP, OverlayTouchMode.SHIELD_OUTSIDE_HOLE)
    ) = UsageGuideStep(
        id = id,
        page = PageCondition(emptyList()),
        targets = emptyList(),
        action = action,
        success = SuccessCondition.EventConfirmed,
        timeoutMs = 8000L,
        hintFull = "完整提示",
        hintShort = "短提示",
        onWrong = WrongActionPolicy.STAY_CURRENT_STEP
    )

    private fun signal(
        kind: CoreSignalKind = CoreSignalKind.CLICK,
        x: Int = 200,
        y: Int = 300,
        password: Boolean = false,
        holdMs: Long? = null,
        matched: Boolean? = null,
        packageName: String = "com.tencent.mm"
    ) = CoreActionSignal(
        kind = kind,
        packageName = packageName,
        centerX = x,
        centerY = y,
        passwordField = password,
        holdDurationMs = holdMs,
        targetRectMatched = matched
    )

    private fun eval(
        step: UsageGuideStep = step(),
        signal: CoreActionSignal? = signal(),
        outcome: StepOutcome? = StepOutcome.WAITING,
        rect: ScreenRect? = this.rect,
        mode: OverlayTouchMode = OverlayTouchMode.SHIELD_OUTSIDE_HOLE
    ) = LessonStepCompletionEvaluator().adjudicate(step, signal, rect, outcome, mode)

    // ------------------------------------------------------------------
    // 防误推进核心：坐标点对但页面没变化
    // ------------------------------------------------------------------

    @Test
    fun `matched coordinate but page unchanged never advances`() {
        val v = eval(outcome = StepOutcome.WAITING)
        assertEquals(VerdictAction.STAY_HINT, v.action)
        assertEquals(VerdictReason.WAITING_PAGE_CHANGE, v.reason)
        assertTrue(v.targetMatched)
        assertEquals(1, v.misadvanceStreak)
        assertFalse(v.escalated)
        assertNotNull(v.message)
    }

    @Test
    fun `two consecutive misadvances escalate but still never advance`() {
        val e = LessonStepCompletionEvaluator()
        val s = step()
        val first = e.adjudicate(s, signal(), rect, StepOutcome.WAITING)
        val second = e.adjudicate(s, signal(), rect, StepOutcome.WAITING)
        val third = e.adjudicate(s, signal(), rect, StepOutcome.WAITING)

        assertFalse(first.escalated)
        assertEquals(1, first.misadvanceStreak)
        assertTrue(second.escalated)
        assertEquals(2, second.misadvanceStreak)
        // 升级只改提示强度，动作仍然是停留，绝不能推进。
        assertEquals(VerdictAction.STAY_HINT, second.action)
        assertEquals(VerdictAction.STAY_HINT, third.action)
        assertEquals(3, third.misadvanceStreak)
        assertNotNull(second.message)
    }

    @Test
    fun `completed outcome is the only advance path`() {
        val e = LessonStepCompletionEvaluator()
        val s = step()
        e.adjudicate(s, signal(), rect, StepOutcome.WAITING) // 先累计一次误推进
        val done = e.adjudicate(s, signal(), rect, StepOutcome.COMPLETED)

        assertEquals(VerdictAction.ADVANCE, done.action)
        assertEquals(VerdictReason.COMPLETED, done.reason)
        assertEquals(0, done.misadvanceStreak)
        assertNull(done.message)
    }

    @Test
    fun `completed outcome advances even when signal is a page event`() {
        val v = eval(
            signal = signal(CoreSignalKind.CONTENT_CHANGED),
            outcome = StepOutcome.COMPLETED
        )
        assertEquals(VerdictAction.ADVANCE, v.action)
    }

    // ------------------------------------------------------------------
    // 洞外误触
    // ------------------------------------------------------------------

    @Test
    fun `outside hole touch does not advance and gives one gentle hint`() {
        val v = eval(
            signal = signal(CoreSignalKind.SHIELD_OUTSIDE_TOUCH, x = 5, y = 5, packageName = ""),
            outcome = StepOutcome.WAITING
        )
        assertEquals(VerdictAction.STAY_HINT, v.action)
        assertEquals(VerdictReason.OUTSIDE_TOUCH, v.reason)
        assertTrue(v.outsideTouch)
        assertFalse(v.targetMatched)
        assertEquals(1, v.wrongStreak)
        assertTrue(v.message!!.contains("框外"))
    }

    @Test
    fun `repeated outside touches never advance`() {
        val e = LessonStepCompletionEvaluator()
        val s = step()
        repeat(3) {
            val v = e.adjudicate(
                s,
                signal(CoreSignalKind.SHIELD_OUTSIDE_TOUCH, x = 5, y = 5, packageName = ""),
                rect,
                StepOutcome.WAITING
            )
            assertEquals(VerdictAction.STAY_HINT, v.action)
        }
    }

    @Test
    fun `confirmed completion takes precedence over outside signal`() {
        // 洞外触摸不会落到 App；若 B 独立确认页面已完成（上一次洞内操作的延迟结果），仍应推进。
        val v = eval(
            signal = signal(CoreSignalKind.SHIELD_OUTSIDE_TOUCH, packageName = ""),
            outcome = StepOutcome.COMPLETED
        )
        assertEquals(VerdictAction.ADVANCE, v.action)
    }

    // ------------------------------------------------------------------
    // 长按：时长不足 / 动作类型不符 / 时长缺失
    // ------------------------------------------------------------------

    @Test
    fun `hold too short is corrected when duration provided`() {
        val s = step(
            action = ActionSpec(ActionType.LONG_PRESS, OverlayTouchMode.SHIELD_OUTSIDE_HOLE, holdMs = 500L)
        )
        val v = LessonStepCompletionEvaluator().adjudicate(
            s, signal(CoreSignalKind.LONG_PRESS, holdMs = 150L), rect, StepOutcome.WAITING
        )
        assertEquals(VerdictAction.STAY_HINT, v.action)
        assertEquals(VerdictReason.HOLD_TOO_SHORT, v.reason)
        assertTrue(v.holdTooShort)
        assertTrue(v.message!!.contains("久一点"))
    }

    @Test
    fun `hold duration meeting threshold is not flagged short`() {
        val s = step(
            action = ActionSpec(ActionType.LONG_PRESS, OverlayTouchMode.SHIELD_OUTSIDE_HOLE, holdMs = 500L)
        )
        val v = LessonStepCompletionEvaluator().adjudicate(
            s, signal(CoreSignalKind.LONG_PRESS, holdMs = 600L), rect, StepOutcome.WAITING
        )
        assertNotReason(VerdictReason.HOLD_TOO_SHORT, v.reason)
        assertEquals(VerdictReason.WAITING_PAGE_CHANGE, v.reason)
    }

    @Test
    fun `unknown hold duration does not invent short-press judgement`() {
        val s = step(
            action = ActionSpec(ActionType.LONG_PRESS, OverlayTouchMode.SHIELD_OUTSIDE_HOLE, holdMs = 500L)
        )
        val v = LessonStepCompletionEvaluator().adjudicate(
            s, signal(CoreSignalKind.LONG_PRESS, holdMs = null), rect, StepOutcome.WAITING
        )
        assertNotReason(VerdictReason.HOLD_TOO_SHORT, v.reason)
    }

    @Test
    fun `tap on long-press step gives gesture hint`() {
        val s = step(
            action = ActionSpec(ActionType.LONG_PRESS, OverlayTouchMode.SHIELD_OUTSIDE_HOLE)
        )
        val v = LessonStepCompletionEvaluator().adjudicate(
            s, signal(CoreSignalKind.CLICK), rect, StepOutcome.WAITING
        )
        assertEquals(VerdictReason.WRONG_GESTURE, v.reason)
        assertTrue(v.message!!.contains("长按"))
    }

    @Test
    fun `tap on swipe step gives swipe hint`() {
        val s = step(
            action = ActionSpec(ActionType.SWIPE, OverlayTouchMode.SHIELD_OUTSIDE_HOLE)
        )
        val v = LessonStepCompletionEvaluator().adjudicate(
            s, signal(CoreSignalKind.CLICK), rect, StepOutcome.WAITING
        )
        assertEquals(VerdictReason.WRONG_GESTURE, v.reason)
        assertTrue(v.message!!.contains("滑动"))
    }

    // ------------------------------------------------------------------
    // 风险与密码
    // ------------------------------------------------------------------

    @Test
    fun `password field gesture blocks even if outcome says completed`() {
        val v = eval(
            signal = signal(password = true),
            outcome = StepOutcome.COMPLETED
        )
        assertEquals(VerdictAction.RISK_BLOCK, v.action)
        assertEquals(VerdictReason.PASSWORD_GUARD, v.reason)
    }

    @Test
    fun `blocked outcome triggers risk block`() {
        val v = eval(signal = null, outcome = StepOutcome.BLOCKED)
        assertEquals(VerdictAction.RISK_BLOCK, v.action)
        assertEquals(VerdictReason.RISK_BLOCKED, v.reason)
    }

    @Test
    fun `stop before confirm triggers risk block with checklist path`() {
        val v = eval(signal = null, outcome = StepOutcome.STOP_BEFORE_CONFIRM)
        assertEquals(VerdictAction.RISK_BLOCK, v.action)
        assertEquals(VerdictReason.STOP_BEFORE_CONFIRM, v.reason)
    }

    // ------------------------------------------------------------------
    // 方向 / 已达成 / 纯页面事件
    // ------------------------------------------------------------------

    @Test
    fun `wrong direction stays with hint and counts once`() {
        val v = eval(
            signal = signal(CoreSignalKind.SCROLL),
            outcome = StepOutcome.WRONG_DIRECTION
        )
        assertEquals(VerdictAction.STAY_HINT, v.action)
        assertEquals(VerdictReason.WRONG_DIRECTION, v.reason)
        assertEquals(1, v.wrongStreak)
        assertEquals(0, v.misadvanceStreak)
    }

    @Test
    fun `already at target does not count error`() {
        val v = eval(outcome = StepOutcome.ALREADY_AT_TARGET)
        assertEquals(VerdictAction.STAY_HINT, v.action)
        assertEquals(VerdictReason.ALREADY_AT_TARGET, v.reason)
        assertEquals(0, v.wrongStreak)
        assertEquals(0, v.misadvanceStreak)
    }

    @Test
    fun `window changed without user gesture is silent wait`() {
        val v = eval(
            signal = signal(CoreSignalKind.WINDOW_CHANGED),
            outcome = StepOutcome.WAITING
        )
        assertEquals(VerdictAction.WAIT, v.action)
        assertEquals(VerdictReason.NO_EVIDENCE, v.reason)
        assertNull(v.message)
        assertEquals(0, v.wrongStreak)
    }

    // ------------------------------------------------------------------
    // 几何辅助与 A 命中标志
    // ------------------------------------------------------------------

    @Test
    fun `missed target in free practice is auxiliary and never advances`() {
        val v = eval(
            signal = signal(x = 5, y = 5, matched = null),
            outcome = StepOutcome.WAITING,
            mode = OverlayTouchMode.FREE_PRACTICE
        )
        assertEquals(VerdictAction.STAY_HINT, v.action)
        assertEquals(VerdictReason.MISS_TARGET, v.reason)
        assertFalse(v.targetMatched)
        assertTrue(v.message!!.contains("高亮框"))
    }

    @Test
    fun `explicit matched flag overrides geometry`() {
        // A 基于节点 bounds 判定命中（true），即使坐标落在矩形外，也按“点中但页面没变”处理。
        val matched = eval(
            signal = signal(x = 5, y = 5, matched = true),
            outcome = StepOutcome.WAITING
        )
        assertEquals(VerdictReason.WAITING_PAGE_CHANGE, matched.reason)
        assertTrue(matched.targetMatched)

        val unmatched = eval(
            signal = signal(x = 200, y = 300, matched = false),
            outcome = StepOutcome.WAITING
        )
        assertEquals(VerdictReason.MISS_TARGET, unmatched.reason)
    }

    @Test
    fun `geometry tolerance accepts near-edge taps`() {
        val inside = eval(signal = signal(x = 95, y = 300), outcome = StepOutcome.WAITING) // left=100，容差12
        assertEquals(VerdictReason.WAITING_PAGE_CHANGE, inside.reason)

        val outside = eval(signal = signal(x = 80, y = 300), outcome = StepOutcome.WAITING)
        assertEquals(VerdictReason.MISS_TARGET, outside.reason)
    }

    @Test
    fun `null outcome with matched click waits without counting`() {
        val v = eval(outcome = null)
        assertEquals(VerdictAction.WAIT, v.action)
        assertEquals(0, v.misadvanceStreak)
        assertEquals(0, v.wrongStreak)
    }

    @Test
    fun `null outcome with missed click still counts geometry miss`() {
        val v = eval(signal = signal(x = 5, y = 5), outcome = null)
        assertEquals(VerdictReason.MISS_TARGET, v.reason)
        assertEquals(1, v.wrongStreak)
    }

    // ------------------------------------------------------------------
    // 步骤切换 / 复位
    // ------------------------------------------------------------------

    @Test
    fun `streaks reset when step changes`() {
        val e = LessonStepCompletionEvaluator()
        val s1 = step("s1")
        val s2 = step("s2")
        repeat(2) { e.adjudicate(s1, signal(), rect, StepOutcome.WAITING) }
        val firstOnS2 = e.adjudicate(s2, signal(), rect, StepOutcome.WAITING)

        assertEquals(1, firstOnS2.misadvanceStreak)
        assertFalse(firstOnS2.escalated)
        assertEquals(1, firstOnS2.wrongStreak)
    }

    @Test
    fun `reset clears streaks`() {
        val e = LessonStepCompletionEvaluator()
        val s = step()
        repeat(2) { e.adjudicate(s, signal(), rect, StepOutcome.WAITING) }
        e.reset()
        val v = e.adjudicate(s, signal(), rect, StepOutcome.WAITING)

        assertEquals(1, v.misadvanceStreak)
        assertFalse(v.escalated)
    }

    private fun assertNotReason(expected: VerdictReason, actual: VerdictReason) {
        assertTrue("expected not $expected but was $actual", actual != expected)
    }
}

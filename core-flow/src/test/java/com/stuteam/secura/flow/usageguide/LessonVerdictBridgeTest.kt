package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.usageguide.model.ActionSpec
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.GuideWave
import com.stuteam.secura.recognize.usageguide.model.OverlayTouchMode
import com.stuteam.secura.recognize.usageguide.model.PageCondition
import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.TeachingMode
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideCategory
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep
import com.stuteam.secura.recognize.usageguide.model.WrongActionPolicy
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonVerdictBridgeTest {

    private val snapshots = mutableListOf<LessonViewState>()
    private val engine = LessonEngine { snapshots.add(it) }

    private fun step(id: String) = UsageGuideStep(
        id = id,
        page = PageCondition(emptyList()),
        targets = emptyList(),
        action = ActionSpec(ActionType.TAP, OverlayTouchMode.SHIELD_OUTSIDE_HOLE),
        success = SuccessCondition.EventConfirmed,
        timeoutMs = 8000L,
        hintFull = "完整提示$id",
        hintShort = "短提示$id",
        onWrong = WrongActionPolicy.STAY_CURRENT_STEP
    )

    private fun guide() = UsageGuide(
        id = "g1",
        title = "测试课",
        category = UsageGuideCategory.CONTACT,
        wave = GuideWave.P0,
        mode = TeachingMode.FULL,
        appProfile = "wechat_cn",
        targetPackage = "com.tencent.mm",
        steps = listOf(step("s1"), step("s2"))
    )

    private fun startWaiting() {
        engine.load(guide())
        engine.start()
        engine.beginWaiting()
    }

    private fun verdict(
        action: VerdictAction,
        reason: VerdictReason,
        message: String? = "提示",
        outcome: StepOutcome? = null,
        matched: Boolean = true,
        escalated: Boolean = false,
        wrongStreak: Int = 1
    ) = StepVerdict(
        action = action,
        reason = reason,
        message = message,
        bOutcome = outcome,
        targetMatched = matched,
        wrongStreak = wrongStreak,
        escalated = escalated
    )

    @Test
    fun `outside touch verdict puts engine into correcting with count`() {
        startWaiting()
        val result = LessonVerdictBridge.apply(
            engine,
            verdict(VerdictAction.STAY_HINT, VerdictReason.OUTSIDE_TOUCH, matched = false)
        )
        assertTrue(result is LessonResult.Corrected)
        assertEquals(LessonState.CORRECTING, engine.state)
        assertEquals(1, engine.currentErrorCount)
        assertEquals(0, engine.stepIndex)
    }

    @Test
    fun `two misadvance verdicts keep engine on same step and count twice`() {
        startWaiting()
        val first = verdict(VerdictAction.STAY_HINT, VerdictReason.WAITING_PAGE_CHANGE, wrongStreak = 1)
        val second = verdict(
            VerdictAction.STAY_HINT, VerdictReason.WAITING_PAGE_CHANGE,
            message = "先看一遍演示，或点上一步",
            escalated = true, wrongStreak = 2
        )
        LessonVerdictBridge.apply(engine, first)
        LessonVerdictBridge.apply(engine, second)

        assertEquals(0, engine.stepIndex)
        assertEquals(LessonState.CORRECTING, engine.state)
        assertEquals(2, engine.currentErrorCount)
        assertTrue(snapshots.last().correction!!.contains("演示"))
    }

    @Test
    fun `completed verdict advances engine to next step`() {
        startWaiting()
        val result = LessonVerdictBridge.apply(
            engine,
            verdict(VerdictAction.ADVANCE, VerdictReason.COMPLETED, message = null, outcome = StepOutcome.COMPLETED)
        )
        assertTrue(result is LessonResult.Advanced)
        assertEquals(1, engine.stepIndex)
        assertEquals(LessonState.EXPLAINING, engine.state)
    }

    @Test
    fun `password verdict locks safety and later advance is rejected`() {
        startWaiting()
        val blocked = LessonVerdictBridge.apply(
            engine,
            verdict(VerdictAction.RISK_BLOCK, VerdictReason.PASSWORD_GUARD)
        )
        assertTrue(blocked is LessonResult.SafetyStopped)
        assertEquals(LessonState.SAFETY_STOPPED, engine.state)
        assertTrue(snapshots.last().blocked)
        assertEquals(null, snapshots.last().targetRect)

        val again = LessonVerdictBridge.apply(
            engine,
            verdict(VerdictAction.ADVANCE, VerdictReason.COMPLETED, message = null)
        )
        assertTrue(again is LessonResult.Rejected)
        assertTrue((again as LessonResult.Rejected).failure is LessonTransitionFailure.SafetyLocked)
        assertEquals(0, engine.stepIndex)
    }

    @Test
    fun `stop before confirm verdict enters safety with checklist`() {
        startWaiting()
        val result = LessonVerdictBridge.apply(
            engine,
            verdict(
                VerdictAction.RISK_BLOCK,
                VerdictReason.STOP_BEFORE_CONFIRM,
                outcome = StepOutcome.STOP_BEFORE_CONFIRM
            )
        )
        val safety = result as LessonResult.SafetyStopped
        assertEquals(LessonState.SAFETY_STOPPED, engine.state)
        assertTrue(safety.checklist.isNotEmpty())
    }

    @Test
    fun `wait verdict leaves engine state and count untouched`() {
        startWaiting()
        val result = LessonVerdictBridge.apply(
            engine,
            verdict(VerdictAction.WAIT, VerdictReason.NO_EVIDENCE, message = null, wrongStreak = 0)
        )
        assertTrue(result is LessonResult.Stayed)
        assertEquals(LessonState.WAITING_ACTION, engine.state)
        assertEquals(0, engine.currentErrorCount)
        assertEquals(0, engine.stepIndex)
    }

    @Test
    fun `wrong direction verdict counts through engine outcome path`() {
        startWaiting()
        val result = LessonVerdictBridge.apply(
            engine,
            verdict(
                VerdictAction.STAY_HINT,
                VerdictReason.WRONG_DIRECTION,
                outcome = StepOutcome.WRONG_DIRECTION
            )
        )
        assertTrue(result is LessonResult.Corrected)
        assertEquals(1, engine.currentErrorCount)
        assertEquals(0, engine.stepIndex)
    }

    @Test
    fun `already at target verdict does not increment error count`() {
        startWaiting()
        LessonVerdictBridge.apply(
            engine,
            verdict(
                VerdictAction.STAY_HINT,
                VerdictReason.ALREADY_AT_TARGET,
                outcome = StepOutcome.ALREADY_AT_TARGET,
                wrongStreak = 0
            )
        )
        assertEquals(0, engine.currentErrorCount)
        // ALREADY 只更新提示文案，不迁移状态，等待用户点“下一步/确认”。
        assertEquals(LessonState.WAITING_ACTION, engine.state)
        assertEquals("这一步已经是目标状态", snapshots.last().correction)
    }
}

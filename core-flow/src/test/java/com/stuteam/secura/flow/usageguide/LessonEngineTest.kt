package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.GuideWave
import com.stuteam.secura.recognize.usageguide.model.OverlayTouchMode
import com.stuteam.secura.recognize.usageguide.model.PageCondition
import com.stuteam.secura.recognize.usageguide.model.StepResolution
import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.TeachingMode
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideCategory
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep
import com.stuteam.secura.recognize.usageguide.model.WrongActionPolicy
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonEngineTest {

    private val snapshots = mutableListOf<LessonViewState>()
    private val engine = LessonEngine { snapshots.add(it) }

    private fun step(
        id: String,
        hintFull: String = "完整提示$id",
        hintShort: String = "短提示$id",
        action: com.stuteam.secura.recognize.usageguide.model.ActionSpec? =
            com.stuteam.secura.recognize.usageguide.model.ActionSpec(
                ActionType.TAP, OverlayTouchMode.SHIELD_OUTSIDE_HOLE
            )
    ) =
        UsageGuideStep(
            id = id,
            page = PageCondition(emptyList()),
            targets = emptyList(),
            action = action,
            success = SuccessCondition.EventConfirmed,
            timeoutMs = 8000L,
            hintFull = hintFull,
            hintShort = hintShort,
            onWrong = WrongActionPolicy.STAY_CURRENT_STEP
        )

    private fun guide(vararg steps: UsageGuideStep) = UsageGuide(
        id = "g1",
        title = "测试课",
        category = UsageGuideCategory.CONTACT,
        wave = GuideWave.P0,
        mode = TeachingMode.FULL,
        appProfile = "wechat_cn",
        targetPackage = "com.tencent.mm",
        steps = steps.toList()
    )

    private fun startTwoSteps(): UsageGuide {
        val g = guide(step("s1"), step("s2"))
        engine.load(g)
        engine.start()
        engine.beginWaiting()
        return g
    }

    // ------------------------------------------------------------------
    // 加载、开始、讲解
    // ------------------------------------------------------------------

    @Test
    fun `load enters READY with guide attached`() {
        val g = guide(step("s1"))
        val r = engine.load(g)
        assertTrue(r is LessonResult.Stayed)
        assertEquals(LessonState.READY, engine.state)
        assertEquals(g, engine.guide)
        assertEquals(-1, engine.stepIndex)
        assertEquals(LessonState.READY, snapshots.last().state)
    }

    @Test
    fun `start enters EXPLAINING on first step`() {
        engine.load(guide(step("s1"), step("s2")))
        val r = engine.start()
        assertTrue(r is LessonResult.Advanced)
        assertEquals(LessonState.EXPLAINING, engine.state)
        assertEquals(0, engine.stepIndex)
        assertEquals("s1", engine.currentStep?.id)
        assertEquals("完整提示s1", snapshots.last().hintFull)
    }

    @Test
    fun `beginWaiting transitions from explaining`() {
        engine.load(guide(step("s1")))
        engine.start()
        engine.beginWaiting()
        assertEquals(LessonState.WAITING_ACTION, engine.state)
    }

    @Test
    fun `start without guide is rejected`() {
        val r = engine.start()
        assertTrue(r is LessonResult.Rejected)
        assertEquals(LessonState.IDLE, engine.state)
    }

    // ------------------------------------------------------------------
    // 推进与完成
    // ------------------------------------------------------------------

    @Test
    fun `completed advances steps and finishes in REVIEW`() {
        startTwoSteps()

        val first = engine.onOutcome(StepOutcome.COMPLETED)
        assertTrue(first is LessonResult.Advanced)
        assertEquals(1, engine.stepIndex)
        assertEquals("s2", engine.currentStep?.id)
        assertEquals(LessonState.EXPLAINING, engine.state)

        engine.beginWaiting()
        val second = engine.onOutcome(StepOutcome.COMPLETED)
        assertTrue(second is LessonResult.ReviewReached)
        assertEquals(LessonState.REVIEW, engine.state)
        assertEquals(2, snapshots.last().totalSteps)
        assertTrue(snapshots.last().isLastStep)
    }

    @Test
    fun `wrong direction enters correcting and counts`() {
        startTwoSteps()
        val r = engine.onOutcome(StepOutcome.WRONG_DIRECTION)
        assertTrue(r is LessonResult.Corrected)
        assertEquals(1, engine.currentErrorCount)
        assertEquals(LessonState.CORRECTING, engine.state)
        // 不推进
        assertEquals(0, engine.stepIndex)
        assertEquals("s1", engine.currentStep?.id)
    }

    @Test
    fun `repeated errors accumulate`() {
        startTwoSteps()
        engine.reportWrongTouch("错1")
        engine.reportWrongTouch("错2")
        assertEquals(2, engine.currentErrorCount)
        assertEquals(LessonState.CORRECTING, engine.state)
    }

    @Test
    fun `retry re-explains but keeps error count`() {
        startTwoSteps()
        engine.reportWrongTouch()
        val r = engine.retryCurrentStep()
        assertTrue(r is LessonResult.Stayed)
        assertEquals(LessonState.EXPLAINING, engine.state)
        assertEquals(1, engine.currentErrorCount)
    }

    @Test
    fun `goPrevious returns to prior step and clears its error count`() {
        startTwoSteps()
        // s1 连续错两次后完成
        engine.reportWrongTouch()
        engine.reportWrongTouch()
        assertEquals(2, engine.currentErrorCount)
        engine.onOutcome(StepOutcome.COMPLETED) // 进入 s2
        engine.beginWaiting()
        // s2 错一次
        engine.reportWrongTouch()
        assertEquals(1, engine.currentErrorCount)

        val r = engine.goPrevious()
        assertTrue(r is LessonResult.Advanced)
        assertEquals(0, engine.stepIndex)
        assertEquals("s1", engine.currentStep?.id)
        assertEquals(LessonState.EXPLAINING, engine.state)
        // 回退目标步 s1 的错误计数被清空
        assertEquals(0, engine.currentErrorCount)

        // 重新出错从 1 开始累计，而不是沿用旧值
        engine.reportWrongTouch()
        assertEquals(1, engine.currentErrorCount)
    }

    @Test
    fun `goPrevious on first step is rejected`() {
        startTwoSteps()
        val r = engine.goPrevious()
        assertTrue(r is LessonResult.Rejected)
        assertTrue((r as LessonResult.Rejected).failure is LessonTransitionFailure.AlreadyFirstStep)
        assertEquals(0, engine.stepIndex)
    }

    @Test
    fun `confirmStepDone advances in waiting state`() {
        startTwoSteps()
        val r = engine.confirmStepDone()
        assertTrue(r is LessonResult.Advanced)
        assertEquals(1, engine.stepIndex)
    }

    // ------------------------------------------------------------------
    // 风险与安全截断
    // ------------------------------------------------------------------

    @Test
    fun `blocked resolution locks safety and clears target rect`() {
        startTwoSteps()
        val rect = ScreenRect(100, 200, 300, 400)
        engine.onResolution(
            StepResolution(
                guideId = "g1", stepId = "s1", pageMatched = true, targetFound = true,
                targetRect = rect, blocked = true, blockReason = "正在确认支付"
            )
        )
        assertEquals(LessonState.SAFETY_STOPPED, engine.state)
        val snap = snapshots.last()
        assertTrue(snap.blocked)
        assertNull(snap.targetRect)
        assertEquals("正在确认支付", snap.blockReason)

        // 风险锁后不能推进
        val blocked = engine.onOutcome(StepOutcome.COMPLETED)
        assertTrue(blocked is LessonResult.Rejected)
        assertTrue((blocked as LessonResult.Rejected).failure is LessonTransitionFailure.SafetyLocked)
        assertEquals(LessonState.SAFETY_STOPPED, engine.state)
    }

    @Test
    fun `blocked outcome locks safety`() {
        startTwoSteps()
        val r = engine.onOutcome(StepOutcome.BLOCKED)
        assertTrue(r is LessonResult.SafetyStopped)
        assertEquals(LessonState.SAFETY_STOPPED, engine.state)
    }

    @Test
    fun `stop before confirm gives safety checklist`() {
        startTwoSteps()
        val r = engine.onOutcome(StepOutcome.STOP_BEFORE_CONFIRM)
        assertTrue(r is LessonResult.SafetyStopped)
        val checklist = (r as LessonResult.SafetyStopped).checklist
        assertEquals(LessonState.SAFETY_STOPPED, engine.state)
        assertTrue(checklist.size >= 3)
        assertTrue(snapshots.last().safetyChecklist.isNotEmpty())
    }

    @Test
    fun `safety state rejects retry and previous but allows exit`() {
        startTwoSteps()
        engine.onOutcome(StepOutcome.BLOCKED)
        assertTrue(engine.retryCurrentStep() is LessonResult.Rejected)
        assertTrue(engine.goPrevious() is LessonResult.Rejected)
        engine.exit()
        assertEquals(LessonState.IDLE, engine.state)
    }

    // ------------------------------------------------------------------
    // 暂停恢复
    // ------------------------------------------------------------------

    @Test
    fun `pause and resume restores origin state`() {
        startTwoSteps() // WAITING_ACTION
        val p = engine.pause()
        assertTrue(p is LessonResult.Stayed)
        assertEquals(LessonState.PAUSED, engine.state)
        assertEquals(LessonState.WAITING_ACTION, snapshots.last().pauseOrigin)

        // 暂停期间不接受推进
        assertTrue(engine.confirmStepDone() is LessonResult.Rejected)

        val r = engine.resume()
        assertTrue(r is LessonResult.Stayed)
        assertEquals(LessonState.WAITING_ACTION, engine.state)
        assertNull(snapshots.last().pauseOrigin)
    }

    // ------------------------------------------------------------------
    // 退出清理与复习重练
    // ------------------------------------------------------------------

    @Test
    fun `exit clears guide resolution and counters back to IDLE`() {
        startTwoSteps()
        engine.reportWrongTouch()
        engine.onResolution(
            StepResolution("g1", "s1", true, true, targetRect = ScreenRect(1, 2, 3, 4))
        )

        engine.exit()

        assertEquals(LessonState.IDLE, engine.state)
        assertNull(engine.guide)
        assertNull(engine.currentStep)
        assertNull(engine.resolution)
        assertEquals(-1, engine.stepIndex)
        assertEquals(0, engine.currentErrorCount)
        val last = snapshots.last()
        assertEquals(LessonState.IDLE, last.state)
        assertNull(last.guideId)
        assertEquals(0, last.totalSteps)
        assertNull(last.targetRect)
    }

    @Test
    fun `restart from review resets to first step and clears errors`() {
        startTwoSteps()
        engine.reportWrongTouch()
        engine.onOutcome(StepOutcome.COMPLETED)
        engine.beginWaiting()
        engine.onOutcome(StepOutcome.COMPLETED)
        assertEquals(LessonState.REVIEW, engine.state)

        val r = engine.restartLesson()
        assertTrue(r is LessonResult.Advanced)
        assertEquals(0, engine.stepIndex)
        assertEquals(LessonState.EXPLAINING, engine.state)
        assertEquals(0, engine.currentErrorCount)
    }

    @Test
    fun `illegal transition is rejected without state change`() {
        // IDLE 不能直接进入等待
        val r = engine.beginWaiting()
        assertTrue(r is LessonResult.Rejected)
        assertTrue((r as LessonResult.Rejected).failure is LessonTransitionFailure.IllegalTransition)
        assertEquals(LessonState.IDLE, engine.state)
    }

    // ------------------------------------------------------------------
    // 渲染数据
    // ------------------------------------------------------------------

    @Test
    fun `resolution updates rect and action metadata in snapshot`() {
        startTwoSteps()
        val rect = ScreenRect(10, 20, 110, 220)
        engine.onResolution(
            StepResolution(
                guideId = "g1", stepId = "s1", pageMatched = true, targetFound = true,
                targetRect = rect, actionType = ActionType.TAP,
                actionHint = "点这里"
            )
        )
        val snap = snapshots.last()
        assertEquals(rect, snap.targetRect)
        assertEquals(ActionType.TAP, snap.actionType)
        assertEquals(OverlayTouchMode.SHIELD_OUTSIDE_HOLE, snap.overlayTouchMode)
        assertFalse(snap.blocked)
    }

    @Test
    fun `already at target stays without error count`() {
        startTwoSteps()
        val r = engine.onOutcome(StepOutcome.ALREADY_AT_TARGET)
        assertTrue(r is LessonResult.Stayed)
        assertEquals(LessonState.WAITING_ACTION, engine.state)
        assertEquals(0, engine.currentErrorCount)
        assertNotNull(snapshots.last().correction)
    }
}

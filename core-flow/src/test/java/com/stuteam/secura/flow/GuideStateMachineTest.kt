package com.stuteam.secura.flow

import com.stuteam.secura.recognize.GuideStep
import com.stuteam.secura.recognize.RecognitionResult
import com.stuteam.secura.recognize.RiskLevel
import com.stuteam.secura.recognize.SceneType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideStateMachineTest {

    private fun result(
        blocked: Boolean = false,
        steps: List<GuideStep> = emptyList()
    ) = RecognitionResult(
        sceneType = SceneType.AD,
        riskLevel = RiskLevel.LOW,
        confidence = 0.9f,
        title = "广告页",
        speakText = "您先别动",
        steps = steps,
        blocked = blocked
    )

    private fun sampleSteps() = listOf(
        GuideStep(index = 1, hint = "点右上角小叉", targetRect = intArrayOf(1, 2, 3, 4)),
        GuideStep(index = 2, hint = "按下面退出", targetRect = null)
    )

    @Test
    fun `start with steps enters GUIDING`() {
        val machine = GuideStateMachine()
        machine.start(result(steps = sampleSteps()))
        assertEquals(GuideState.GUIDING, machine.state)
    }

    @Test
    fun `steps advance in order until finished`() {
        val machine = GuideStateMachine()
        machine.start(result(steps = sampleSteps()))

        machine.nextStep()
        assertEquals("点右上角小叉", machine.currentStep?.hint)

        machine.enterWaitingAction()
        machine.markActionDone()
        assertEquals("按下面退出", machine.currentStep?.hint)

        machine.enterWaitingAction()
        machine.markActionDone()
        assertEquals(GuideState.FINISHED, machine.state)
    }

    @Test
    fun `blocked result enters BLOCKED and keeps no step`() {
        val machine = GuideStateMachine()
        machine.start(result(blocked = true, steps = sampleSteps()))
        assertEquals(GuideState.BLOCKED, machine.state)
        assertNull(machine.currentStep)
    }

    @Test
    fun `illegal transition is rejected`() {
        val machine = GuideStateMachine()
        // IDLE 不能直接进入 WAITING_ACTION
        val failure = machine.enterWaitingAction()
        assertTrue(failure is TransitionFailure.IllegalTransition)
        assertEquals(GuideState.IDLE, machine.state)
    }

    @Test
    fun `exit returns to IDLE with no residue`() {
        val machine = GuideStateMachine()
        machine.start(result(steps = sampleSteps()))
        machine.nextStep()

        machine.exit()
        assertEquals(GuideState.IDLE, machine.state)
        assertNull(machine.currentStep)
        assertNull(machine.lastResult)
    }
}

package com.stuteam.secura.recognize.usageguide

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.PageWindowSource
import com.stuteam.secura.recognize.PageWindowType
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.RegionHint
import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.TargetSelector
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader
import com.stuteam.secura.recognize.usageguide.outcome.ObservedAction
import com.stuteam.secura.recognize.usageguide.outcome.StepActionEvidence
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcomeEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageGuidePracticeTest {
    private val pkg = "com.android.settings"
    private val screen = ScreenRect(0, 0, 720, 1280)
    private val button = ScreenRect(24, 200, 500, 260)
    private val guide = (UsageGuideLoader.load(
        "sys_font_size.json",
        checkNotNull(javaClass.getResource("/setting/sys_font_size.json")).readText()
    ) as GuideLoadResult.Loaded).value

    @Test
    fun fontGuideLocatesRealControlAndRequiresDestinationPage() {
        val display = node("显示与亮度", button)
        val before = snapshot(node("设置"), display)
        val step = guide.steps[0]
        val target = PageStepMatcher.resolve(guide.id, step, before, screen)
        assertTrue(target.pageMatched && target.targetFound)
        assertEquals(button, target.targetRect)

        val click = StepActionEvidence(ObservedAction.CLICK, pkg, targetMatched = true)
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, before, before, screen, click))
        val wrongPage = snapshot(node("声音与振动"), node("字体大小"))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, before, wrongPage, screen, click))
        val destination = snapshot(display, node("字体大小"))
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(step, before, destination, screen, click))
    }

    @Test
    fun skipsOwnOverlayWrongPackageDisabledAndOffscreenControls() {
        val step = guide.steps[0]
        val title = node("设置")
        val fake = node("显示与亮度").copy(packageName = "com.stuteam.secura")
        val disabled = node("显示与亮度").copy(enabled = false)
        val offscreen = node("显示与亮度", ScreenRect(0, 1300, 80, 1360))
        val result = PageStepMatcher.resolve(guide.id, step, snapshot(title, fake, disabled, offscreen), screen)
        assertTrue(result.pageMatched)
        assertNull(result.targetRect)
        val otherApp = PageSnapshot("com.example.other", listOf(title, node("显示与亮度")))
        assertFalse(PageStepMatcher.resolve(guide.id, step, otherApp, screen).pageMatched)
    }

    @Test
    fun usesRegionAndParentToDisambiguateButRefusesTies() {
        val step = guide.steps[0]
        val bottom = ScreenRect(330, 800, 740, 880)
        val before = snapshot(
            node("设置"), node("显示与亮度", button).copy(parentResourceId = "main"),
            node("显示与亮度", bottom).copy(parentResourceId = "shortcut")
        )
        val tied = PageStepMatcher.resolve(guide.id, step, before, screen)
        assertFalse(tied.targetFound)
        val byRegion = step.copy(targets = listOf(TargetSelector(
            texts = listOf("显示与亮度"), regionHint = RegionHint.BOTTOM_RIGHT
        )))
        assertEquals(ScreenRect(330, 800, 720, 880), PageStepMatcher.resolve(guide.id, byRegion, before, screen).targetRect)
        val byParent = step.copy(targets = listOf(TargetSelector(
            texts = listOf("显示与亮度"), parentResourceIds = listOf("main")
        )))
        assertEquals(button, PageStepMatcher.resolve(guide.id, byParent, before, screen).targetRect)
    }

    @Test
    fun keepsWindowEvidenceSeparate() {
        val app = PageWindowSource(1, pkg, PageWindowType.APPLICATION)
        val otherAppWindow = app.copy(id = 2)
        val overlay = PageWindowSource(3, "com.stuteam.secura", PageWindowType.ACCESSIBILITY_OVERLAY)
        val before = snapshot(
            node("设置").copy(window = app),
            node("显示与亮度").copy(window = otherAppWindow),
            node("显示与亮度").copy(window = overlay)
        )
        val step = guide.steps[0]
        assertFalse(PageStepMatcher.resolve(guide.id, step, before, screen).pageMatched)
        val forbidden = step.copy(page = step.page.copy(forbiddenTexts = listOf("更新提示")))
        val blocked = snapshot(node("设置"), node("显示与亮度"), node("更新提示"))
        assertFalse(PageStepMatcher.resolve(guide.id, forbidden, blocked, screen).pageMatched)
    }

    @Test
    fun fontSliderMustIncreaseAndReachTarget() {
        val step = guide.steps[2]
        fun fontPage(value: Double?) = snapshot(
            node("字体大小"), node("预览"), node("").copy(
                className = "android.widget.SeekBar", rangeMin = 1.0, rangeMax = 5.0, rangeCurrent = value
            )
        )
        val before = fontPage(2.0)
        assertTrue(PageStepMatcher.resolve(guide.id, step, before, screen).targetFound)
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, before, fontPage(3.0), screen))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, before, fontPage(null), screen))
        assertEquals(StepOutcome.WRONG_DIRECTION, StepOutcomeEvaluator.evaluate(step, before, fontPage(1.0), screen))
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(step, before, fontPage(4.0), screen))
        assertEquals(StepOutcome.ALREADY_AT_TARGET, StepOutcomeEvaluator.evaluate(step, fontPage(4.0), fontPage(4.0), screen))
    }

    @Test
    fun sameTextOnAnotherPageDoesNotCompleteStep() {
        val step = guide.steps[0].copy(success = SuccessCondition.TextAppeared(listOf("已完成")))
        val before = snapshot(node("设置"), node("显示与亮度"))
        val unrelated = snapshot(node("声音与振动"), node("已完成"))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, before, unrelated, screen))
        val updated = before.copy(nodes = before.nodes + node("已完成"))
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(step, before, updated, screen))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, updated, updated, screen))
    }

    @Test
    fun validatesToggleChangeAndEventTarget() {
        val target = TargetSelector(texts = listOf("手电筒"))
        val step = guide.steps[0].copy(success = SuccessCondition.NodeState(target, checked = true, selected = null))
        val before = snapshot(node("设置"), node("显示与亮度"), node("手电筒").copy(checkable = true))
        val on = before.copy(nodes = before.nodes.dropLast(1) + before.nodes.last().copy(checked = true))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, before, before, screen))
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(step, before, on, screen))
        val eventStep = step.copy(success = SuccessCondition.EventConfirmed)
        val miss = StepActionEvidence(ObservedAction.CLICK, pkg, targetMatched = false)
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(eventStep, before, before, screen, miss))
        val hit = miss.copy(targetMatched = true)
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(eventStep, before, before, screen, hit))
    }

    @Test
    fun riskOverridesOrdinaryCompletionAndSafeStopExposesNoTarget() {
        val step = guide.steps[0]
        val before = snapshot(node("设置"), node("显示与亮度"))
        val payment = snapshot(node("显示与亮度"), node("字体大小"), node("确认支付"))
        assertEquals(StepOutcome.BLOCKED, StepOutcomeEvaluator.evaluate(step, before, payment, screen))
        val credentials = before.copy(nodes = before.nodes + PageNode("", "", true, button, password = true))
        assertTrue(PageStepMatcher.resolve(guide.id, step, credentials, screen).blocked)
        assertNull(PageStepMatcher.resolve(guide.id, step, credentials, screen).targetRect)

        val stop = step.copy(action = null, targets = emptyList(), success = SuccessCondition.StopBeforeConfirm)
        val result = PageStepMatcher.resolve(guide.id, stop, before, screen)
        assertTrue(result.haltForGuardedConfirm)
        assertNull(result.targetRect)
        assertEquals(StepOutcome.STOP_BEFORE_CONFIRM, StepOutcomeEvaluator.evaluate(stop, before, before, screen))
    }

    private fun snapshot(vararg nodes: PageNode) = PageSnapshot(pkg, nodes.toList())
    private fun node(text: String, bounds: ScreenRect = button) = PageNode(text, "", true, bounds)
}

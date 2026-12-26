package com.stuteam.secura.recognize.usageguide

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.PageWindowSource
import com.stuteam.secura.recognize.PageWindowType
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.ActionType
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

    @Test
    fun directDisplayIntentStartsAtFontOptionWithoutCountingPreviousStep() {
        val display = snapshot(node("显示与亮度"), node("字体大小"))
        val entry = PageStepMatcher.resolveEntry(guide, display, screen)
        assertEquals("open_font_size", entry?.stepId)
        assertEquals(button, entry?.targetRect)
        assertNull(PageStepMatcher.resolveEntry(guide, snapshot(node("声音与振动")), screen))
        val ambiguous = snapshot(node("设置"), node("显示与亮度"), node("字体大小"))
        assertNull(PageStepMatcher.resolveEntry(guide, ambiguous, screen))
    }

    @Test
    fun repeatedTargetOrWindowChangeCannotCompleteAnUnrelatedStep() {
        val step = guide.steps.first()
        val entry = node("显示与亮度")
        val duplicate = snapshot(node("设置"), entry, entry.copy(bounds = ScreenRect(1, 10, 50, 60)))
        val after = snapshot(entry, node("字体大小"))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, duplicate, after, screen))
        val changed = step.copy(success = SuccessCondition.TextAppeared(listOf("已完成")))
        val before = snapshot(node("设置"), entry)
        val window = PageWindowSource(2, pkg, PageWindowType.SYSTEM)
        val popup = PageSnapshot(pkg, (before.nodes + node("已完成")).map { it.copy(window = window) })
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(changed, before, popup, screen))
    }

    @Test
    fun systemCredentialPromptBlocksTargetAndCompletionEvenInAnotherPackage() {
        val before = snapshot(node("设置"), node("显示与亮度"))
        val window = PageWindowSource(2, "com.android.permissioncontroller", PageWindowType.SYSTEM)
        val controls = listOf(
            PageNode("", "", false, button, password = true, window = window),
            node("获取验证码").copy(window = window),
            node("确认转账").copy(window = window)
        )
        for (control in controls) {
            val popup = before.copy(nodes = before.nodes + control)
            val entry = checkNotNull(PageStepMatcher.resolveEntry(guide, popup, screen))
            assertTrue(entry.blocked)
            assertNull(entry.targetRect)
            assertNull(entry.actionPoint)
            val after = snapshot(node("显示与亮度"), node("字体大小"), control)
            assertEquals(StepOutcome.BLOCKED, StepOutcomeEvaluator.evaluate(guide.steps[0], before, after, screen))
        }
    }

    @Test
    fun separateWindowsCannotCombinePaymentSignals() {
        val app = PageWindowSource(1, pkg, PageWindowType.APPLICATION)
        val overlay = PageWindowSource(2, "android", PageWindowType.SYSTEM)
        val page = snapshot(
            node("设置").copy(window = app), node("显示与亮度").copy(window = app),
            node("实付 20 元").copy(window = app), node("去支付").copy(window = overlay)
        )
        assertFalse(PageStepMatcher.resolve(guide.id, guide.steps[0], page, screen).blocked)
        val legacy = page.copy(nodes = page.nodes.map {
            it.copy(packageName = it.window!!.packageName, window = null)
        })
        assertFalse(PageStepMatcher.resolve(guide.id, guide.steps[0], legacy, screen).blocked)
    }

    @Test
    fun switchAtDesiredStateDoesNotOfferAnotherTap() {
        val target = TargetSelector(texts = listOf("手电筒"))
        val open = guide.steps.first()
        val toggle = open.copy(
            action = checkNotNull(open.action).copy(type = ActionType.TOGGLE),
            targets = listOf(target),
            success = SuccessCondition.NodeState(target, checked = true, selected = null)
        )
        fun controls(checked: Boolean) =
            snapshot(node("设置"), node("显示与亮度"), node("手电筒").copy(checkable = true, checked = checked))
        val on = controls(true)
        assertNull(PageStepMatcher.resolve(guide.id, toggle, on, screen).actionPoint)
        assertTrue(PageStepMatcher.resolve(guide.id, toggle, controls(false), screen).targetFound)
        assertEquals(StepOutcome.ALREADY_AT_TARGET, StepOutcomeEvaluator.evaluate(toggle, on, on, screen))
    }

    @Test
    fun changedSliderIdentityOrRangeDoesNotCountAsDragging() {
        val slider = node("").copy(
            className = "android.widget.SeekBar", rangeMin = 0.0, rangeMax = 8.0,
            rangeCurrent = 4.0, resourceId = "font"
        )
        fun page(control: PageNode) = snapshot(node("字体大小"), node("预览"), control)
        for (updated in listOf(slider.copy(rangeMax = 4.0), slider.copy(resourceId = "zoom", rangeCurrent = 7.0))) {
            assertEquals(StepOutcome.WAITING,
                StepOutcomeEvaluator.evaluate(guide.steps.last(), page(slider), page(updated), screen))
        }
    }

    private fun snapshot(vararg nodes: PageNode) = PageSnapshot(pkg, nodes.toList())
    private fun node(text: String, bounds: ScreenRect = button) = PageNode(text, "", true, bounds)
}

package com.stuteam.secura.recognize.usageguide

import com.stuteam.secura.recognize.MediaVolume
import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.PageWindowSource
import com.stuteam.secura.recognize.PageWindowType
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.UserBrightness
import com.stuteam.secura.recognize.usageguide.match.ColorOsTimeoutProfile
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

    @Test
    fun realmeDisplayNeedsScrollingBeforeFontEntryAppears() {
        val display = node("显示与亮度")
        val first = snapshot(display, node("自动调节亮度"), node("屏幕色温调节"))
        val entry = PageStepMatcher.resolveEntry(guide, first, screen)
        assertEquals("open_font_size", entry?.stepId)
        assertNull(entry?.targetRect)
        assertEquals(StepOutcome.COMPLETED,
            StepOutcomeEvaluator.evaluate(guide.steps.first(), snapshot(node("设置"), display), first, screen))
        val row = ScreenRect(48, 1109, 208, 1152)
        val scrolled = snapshot(display, node("字体与显示", row), node("屏幕色温调节"))
        assertEquals(row, PageStepMatcher.resolveEntry(guide, scrolled, screen)?.targetRect)
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(
            guide.steps[1], scrolled, snapshot(node("字体与显示"), node("字体大小"), node("预览")), screen
        ))
    }

    @Test
    fun realmeFontAndDisplaySlidersUseDifferentParents() {
        val viewport = ScreenRect(0, 0, 720, 1600)
        val bounds = ScreenRect(80, 1367, 639, 1423)
        val font = node("1", bounds).copy(
            className = "com.color.support.widget.seekbar.ColorSectionSeekBar",
            parentResourceId = "com.android.settings:id/font_seek_bar"
        )
        val zoom = font.copy(parentResourceId = "com.android.settings:id/display_seek_bar",
            bounds = ScreenRect(80, 1524, 639, 1536))
        fun page(vararg sliders: PageNode) =
            snapshot(node("预览"), node("字体大小"), node("显示大小"), *sliders)
        val result = PageStepMatcher.resolveEntry(guide, page(zoom, font), viewport)
        assertEquals(bounds, result?.targetRect)
        assertNull(result?.dragEndPoint)
        assertNull(PageStepMatcher.resolveEntry(guide, page(zoom), viewport)?.targetRect)
        assertNull(PageStepMatcher.resolveEntry(guide, page(font.copy(parentResourceId = "")), viewport)?.targetRect)
        val step = guide.steps.last()
        val initial = font.copy(rangeMin = 0.0, rangeMax = 4.0, rangeCurrent = 1.0)
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, page(font), page(font), viewport))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(
            step, page(initial, zoom), page(initial.copy(rangeCurrent = 3.0), zoom), viewport
        ))
        val apply = ScreenRect(140, 1472, 580, 1536)
        val preview = page(initial.copy(rangeCurrent = 2.0), zoom,
            node("中号").copy(resourceId = "$pkg:id/current_font_value"),
            node("应用", apply).copy(resourceId = "$pkg:id/apply_change", className = "android.widget.Button")
        ).copy(systemFontScale = 1f)
        val display = snapshot(node("显示与亮度")).copy(systemFontScale = 1.15f)
        val applyClick = StepActionEvidence(ObservedAction.CLICK, pkg, targetMatched = true)
        assertEquals(apply, PageStepMatcher.resolve(guide.id, step, preview, viewport).targetRect)
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, preview, preview, viewport, applyClick))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, preview, display, viewport))
        assertEquals(StepOutcome.COMPLETED,
            StepOutcomeEvaluator.evaluate(step, preview, display, viewport, applyClick))
        val returned = snapshot(node("显示与亮度"), node("自动息屏")).copy(systemFontScale = 1.15f)
        fun withoutClick(after: PageSnapshot, original: Float? = 1f) =
            StepOutcomeEvaluator.evaluate(step, preview, after, viewport, fontScaleAtStart = original)
        assertEquals(StepOutcome.COMPLETED, withoutClick(returned))
        assertEquals(StepOutcome.WAITING, withoutClick(returned, null))
        assertEquals(StepOutcome.WAITING, withoutClick(returned.copy(systemFontScale = 1f)))
        assertEquals(StepOutcome.WAITING, withoutClick(display))
        assertEquals(StepOutcome.WAITING, withoutClick(preview.copy(systemFontScale = 1.15f)))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(
            step, preview, returned, viewport, applyClick.copy(targetMatched = false), 1f
        ))
        val alreadyApplied = preview.copy(systemFontScale = 1.15f, nodes = preview.nodes.map {
            if (it.resourceId == "$pkg:id/apply_change") it.copy(text = "已应用") else it
        })
        val adjustable = PageStepMatcher.resolve(guide.id, step, alreadyApplied, viewport)
        assertEquals(bounds, adjustable.targetRect)
        assertEquals(ActionType.DRAG, adjustable.actionType)
        val largerPreview = preview.copy(systemFontScale = 1.15f, nodes = preview.nodes.map {
            if (it.resourceId == "$pkg:id/current_font_value") it.copy(text = "大号") else it
        })
        val largerApplied = display.copy(systemFontScale = 1.3f)
        assertEquals(StepOutcome.WAITING,
            StepOutcomeEvaluator.evaluate(step, largerPreview, largerPreview, viewport, applyClick, 1.15f))
        assertEquals(StepOutcome.COMPLETED,
            StepOutcomeEvaluator.evaluate(step, largerPreview, largerApplied, viewport, applyClick, 1.15f))
        assertEquals(StepOutcome.WAITING,
            StepOutcomeEvaluator.evaluate(step, largerPreview, largerApplied, viewport, applyClick, 1.3f))
        val smallerPreview = preview.copy(systemFontScale = 1.6f)
        assertEquals(StepOutcome.WAITING,
            StepOutcomeEvaluator.evaluate(step, smallerPreview, smallerPreview, viewport, applyClick, 1.6f))
        assertEquals(StepOutcome.WAITING,
            StepOutcomeEvaluator.evaluate(step, smallerPreview, display, viewport, fontScaleAtStart = 1.6f))
        assertEquals(StepOutcome.COMPLETED,
            StepOutcomeEvaluator.evaluate(step, smallerPreview, display, viewport, applyClick, 1.6f))
    }

    @Test
    fun realmeTimeoutRequiresReturnedDisplayWithSelectedDuration() {
        val timeout = (UsageGuideLoader.load("setting/sys_lock_timeout.json",
            checkNotNull(javaClass.getResource("/setting/sys_lock_timeout.json")).readText()
        ) as GuideLoadResult.Loaded).value
        val settings = snapshot(node("设置"), node("显示与亮度"))
        val display = snapshot(node("显示与亮度"), node("自动息屏"), node("5 分钟"))
        val choice = ScreenRect(48, 1154, 138, 1197)
        val options = snapshot(node("自动息屏"), node("15 秒"), node("30 秒"), node("2 分钟", choice))
            .copy(screenTimeoutMs = 300_000L)
        val saved = snapshot(node("显示与亮度"), node("自动息屏"), node("2 分钟"))
            .copy(screenTimeoutMs = 120_000L)
        assertEquals("open_display", PageStepMatcher.resolveEntry(timeout, settings, screen)?.stepId)
        assertEquals("open_timeout", PageStepMatcher.resolveEntry(timeout, display, screen)?.stepId)
        assertEquals(choice, PageStepMatcher.resolveEntry(timeout, options, screen)?.targetRect)
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(timeout.steps[0], settings, display, screen))
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(timeout.steps[1], display, options, screen))
        val select = timeout.steps.last()
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(select, options, options, screen))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(select, options, display, screen))
        val click = StepActionEvidence(ObservedAction.CLICK, pkg, true)
        fun result(before: PageSnapshot, after: PageSnapshot, event: StepActionEvidence? = click) =
            StepOutcomeEvaluator.evaluate(select, before, after, screen, event)
        assertEquals(StepOutcome.COMPLETED, result(options, saved))
        assertEquals(StepOutcome.WAITING, result(options, saved, null))
        val targetRadio = PageNode("", "", false, ScreenRect(632, 1152, 680, 1200),
            className = "android.widget.RadioButton", checkable = true)
        val originalRadio = targetRadio.copy(bounds = ScreenRect(632, 1256, 680, 1304), checked = true)
        val picker = options.copy(nodes = options.nodes + targetRadio + originalRadio)
        assertEquals(StepOutcome.COMPLETED, result(picker, saved, null))
        assertEquals(StepOutcome.WAITING, result(picker, display, null))
        assertEquals(StepOutcome.WAITING, result(picker, saved, click.copy(targetMatched = false)))
        assertEquals(StepOutcome.WAITING, result(picker.copy(nodes = picker.nodes + originalRadio), saved, null))
        assertEquals(StepOutcome.WAITING, result(picker.copy(nodes = options.nodes + targetRadio), saved, null))
        assertEquals(StepOutcome.WAITING, result(options, saved, click.copy(targetMatched = false)))
        assertEquals(StepOutcome.WAITING, result(options, saved, click.copy(packageName = "other")))
        assertEquals(StepOutcome.WAITING, result(options, saved.copy(screenTimeoutMs = null)))
        assertEquals(StepOutcome.WAITING, result(options, saved.copy(screenTimeoutMs = 300_000L)))
        assertEquals(StepOutcome.WAITING, result(options.copy(screenTimeoutMs = 120_000L), saved))
        assertEquals(StepOutcome.WAITING, result(options, display.copy(screenTimeoutMs = 120_000L)))
        val wrong = snapshot(node("显示与亮度"), node("自动息屏"), node("12 分钟"))
        assertEquals(StepOutcome.WAITING, result(options, wrong.copy(screenTimeoutMs = 120_000L)))
    }

    @Test
    fun twoMinuteStartTargetsFiveMinutesWithoutMutatingTheCourse() {
        val path = "setting/sys_lock_timeout.json"
        val original = (UsageGuideLoader.load(path, checkNotNull(javaClass.getResource("/$path")).readText())
            as GuideLoadResult.Loaded).value
        val guide = ColorOsTimeoutProfile.forStart(original, 120_000L)
        val screen = ScreenRect(0, 0, 720, 1600)
        val five = ScreenRect(48, 1258, 138, 1301)
        val options = snapshot(node("自动息屏"), node("15 秒"), node("30 秒"), node("2 分钟"), node("5 分钟", five))
            .copy(screenTimeoutMs = 120_000L)
        val saved = snapshot(node("显示与亮度"), node("自动息屏"), node("5 分钟")).copy(screenTimeoutMs = 300_000L)
        assertEquals(five, PageStepMatcher.resolveEntry(guide, options, screen)?.targetRect)
        val event = StepActionEvidence(ObservedAction.CLICK, pkg, true)
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(guide.steps.last(), options, saved, screen, event))
        assertEquals("2 分钟", original.steps.last().targets.single().texts.single())
    }

    @Test
    fun colorOsBluetoothSwitchUsesExplicitAccessibleStateOnly() {
        val bluetoothPackage = "com.coloros.wirelesssettings"
        val control = PageNode("", "关闭", true, button, packageName = bluetoothPackage,
            resourceId = "$bluetoothPackage:id/switchWidget", className = "android.widget.Switch")
        fun read(node: PageNode, activePackage: String = bluetoothPackage) =
            com.stuteam.secura.recognize.usageguide.match.ColorOsBluetoothProfile.withSwitchState(activePackage, node)
        assertTrue(read(control).checkable)
        assertFalse(read(control).checked)
        assertTrue(read(control.copy(desc = "开启")).checked)
        assertFalse(read(control.copy(text = "开启")).checkable)
        assertFalse(read(control.copy(desc = "")).checkable)
        assertFalse(read(control, pkg).checkable)
    }

    @Test
    fun realmeQuickControlsRequireFlashlightSwitchAndUseActualState() {
        val systemUi = "com.android.systemui"
        val viewport = ScreenRect(0, 0, 720, 1600)
        val bounds = ScreenRect(64, 851, 206, 1021)
        val tile = PageNode("", "手电筒", true, bounds, className = "android.widget.Switch", checkable = true)
        val label = node("手电筒", ScreenRect(105, 959, 165, 987)).copy(className = "android.widget.TextView")
        val brightnessBounds = ScreenRect(52, 1301, 570, 1381)
        val brightness = PageNode("", "屏幕亮度", false, brightnessBounds,
            className = "android.widget.SeekBar", resourceId = "$systemUi:id/slider")
        val automatic = PageNode("", "自动亮度", true, ScreenRect(588, 1301, 668, 1381),
            className = "android.widget.CheckBox", resourceId = "$systemUi:id/brightness_auto_icon",
            checkable = true, checked = true)
        fun shade(vararg rows: PageNode) = PageSnapshot(systemUi, listOf(label, brightness, automatic) + rows)
        val controls = (UsageGuideLoader.load("setting/sys_quick_controls.json",
            checkNotNull(javaClass.getResource("/setting/sys_quick_controls.json")).readText()
        ) as GuideLoadResult.Loaded).value
        val toggle = controls.steps.first()
        val off = shade(tile)
        val on = shade(tile.copy(checked = true))
        assertEquals(bounds, PageStepMatcher.resolveEntry(controls, off, viewport)?.targetRect)
        assertNull(PageStepMatcher.resolveEntry(controls, shade(), viewport)?.targetRect)
        assertNull(PageStepMatcher.resolveEntry(controls, on, viewport)?.targetRect)
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(toggle, off, off, viewport))
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(toggle, off, on, viewport))
        assertEquals(StepOutcome.ALREADY_AT_TARGET, StepOutcomeEvaluator.evaluate(toggle, on, on, viewport))
        val drag = controls.steps.single { it.id == "increase_brightness" }
        val result = PageStepMatcher.resolve(controls.id, drag, on, viewport)
        assertEquals(brightnessBounds, result.targetRect)
        assertNull(result.dragEndPoint)

        fun sample(value: Double, automatic: Boolean = true) =
            on.copy(userBrightness = UserBrightness(automatic, value))
        val before = sample(1827.0)
        val after = sample(1975.0)
        val gesture = StepActionEvidence(ObservedAction.DRAG, systemUi, targetMatched = true)
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(drag, before, after, viewport, gesture))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(drag, before, after, viewport))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(drag, before, on, viewport, gesture))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(drag, before, before, viewport, gesture))
        assertEquals(StepOutcome.WAITING,
            StepOutcomeEvaluator.evaluate(drag, before, sample(1975.0, false), viewport, gesture))
        assertEquals(StepOutcome.WRONG_DIRECTION, StepOutcomeEvaluator.evaluate(drag, after, before, viewport, gesture))
    }

    @Test
    fun realmeMediaVolumeRequiresLabeledSliderAndChangeOnSameOutput() {
        val controls = (UsageGuideLoader.load("setting/sys_quick_controls.json",
            checkNotNull(javaClass.getResource("/setting/sys_quick_controls.json")).readText()
        ) as GuideLoadResult.Loaded).value
        val step = controls.steps.last()
        val mediaBounds = ScreenRect(110, 716, 672, 772)
        val media = node("", mediaBounds).copy(className = "com.color.support.widget.seekbar.ColorSeekBar",
            parentResourceId = "$pkg:id/seekbar", containerLabel = "媒体音量")
        val ringer = media.copy(bounds = ScreenRect(110, 870, 672, 926), containerLabel = "铃声音量")
        val alarm = media.copy(bounds = ScreenRect(110, 1178, 672, 1234), containerLabel = "闹钟音量")
        fun sound(level: Int, output: String = "speaker", mediaRow: PageNode = media) =
            snapshot(node("声音与振动"), node("媒体音量"), node("铃声音量"), alarm, ringer, mediaRow)
                .copy(mediaVolume = MediaVolume(level, 16, output))
        val before = sound(10)
        val after = sound(12)
        val drag = StepActionEvidence(ObservedAction.DRAG, pkg, targetMatched = true)
        assertEquals(step.id, PageStepMatcher.resolveEntry(controls, before, screen)?.stepId)
        assertEquals(mediaBounds, PageStepMatcher.resolve(controls.id, step, before, screen).targetRect)
        assertNull(PageStepMatcher.resolve(controls.id, step, sound(10, mediaRow = media.copy(containerLabel = "")), screen).targetRect)
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(step, before, after, screen, drag))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, before, before, screen, drag))
        assertEquals(StepOutcome.WAITING,
            StepOutcomeEvaluator.evaluate(step, before, after, screen, drag.copy(targetMatched = false)))
        assertEquals(StepOutcome.WAITING,
            StepOutcomeEvaluator.evaluate(step, before, sound(12, "headphones"), screen, drag))
        assertEquals(StepOutcome.WRONG_DIRECTION, StepOutcomeEvaluator.evaluate(step, after, before, screen, drag))
    }

    @Test
    fun realmeCameraRequiresPhotoModeAndSavedCaptureBeforePreview() {
        val camera = "com.oppo.camera"
        val gallery = "com.coloros.gallery3d"
        val viewport = ScreenRect(0, 0, 720, 1600)
        val shutterBounds = ScreenRect(282, 1288, 438, 1444)
        val shutter = node("", shutterBounds).copy(resourceId = "$camera:id/shutter_button",
            className = "android.widget.ImageView")
        // 两种相机模式复用同一个快门资源 ID。模式标记来自相机控制区的 View。
        val photoMode = node("照片", ScreenRect(0, 1146, 720, 1238))
            .copy(className = "android.view.View", clickable = false)
        val photo = PageSnapshot(camera, listOf(photoMode, shutter), savedCameraPhotoCount = 0)
        val saved = photo.copy(savedCameraPhotoCount = 1)
        val video = photo.copy(nodes = listOf(photoMode.copy(text = "视频"), shutter))
        val unrelatedLabel = photo.copy(nodes = listOf(node("照片"), shutter))
        val onlyHint = photo.copy(nodes = listOf(photoMode.copy(text = "查看照片"), shutter))
        val guide = (UsageGuideLoader.load("media/camera_photo.json",
            checkNotNull(javaClass.getResource("/media/camera_photo.json")).readText()
        ) as GuideLoadResult.Loaded).value
        val take = guide.steps.first()
        val click = StepActionEvidence(ObservedAction.CLICK, camera, targetMatched = true)
        assertEquals(shutterBounds, PageStepMatcher.resolveEntry(guide, photo, viewport)?.targetRect)
        assertNull(PageStepMatcher.resolveEntry(guide, video, viewport))
        assertNull(PageStepMatcher.resolveEntry(guide, unrelatedLabel, viewport))
        assertNull(PageStepMatcher.resolveEntry(guide, onlyHint, viewport))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(take, photo, photo, viewport, click))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(take, photo, saved, viewport))
        assertEquals(StepOutcome.WAITING,
            StepOutcomeEvaluator.evaluate(take, photo.copy(savedCameraPhotoCount = null), saved, viewport, click))
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(take, photo, saved, viewport, click))

        val view = guide.steps.last()
        assertNull(PageStepMatcher.resolve(guide.id, view, saved, viewport).targetRect)
        val exposedThumbnail = saved.copy(nodes = saved.nodes + node("").copy(desc = "查看照片"))
        val album = PageSnapshot(gallery, listOf(node("照片")))
        val preview = PageSnapshot(gallery, listOf(node("").copy(resourceId = "$gallery:id/picture_root_view")))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(view, saved, preview, viewport))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(view, exposedThumbnail, album, viewport))
        assertEquals(StepOutcome.COMPLETED,
            StepOutcomeEvaluator.evaluate(view, exposedThumbnail, preview, viewport))
    }

    private fun snapshot(vararg nodes: PageNode) = PageSnapshot(pkg, nodes.toList())
    private fun node(text: String, bounds: ScreenRect = button) = PageNode(text, "", true, bounds)
}

package com.stuteam.secura.recognize.usageguide

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.ColorOsWirelessProfile
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader
import com.stuteam.secura.recognize.usageguide.outcome.ObservedAction
import com.stuteam.secura.recognize.usageguide.outcome.StepActionEvidence
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcomeEvaluator
import org.junit.Assert.*
import org.junit.Test

class WirelessGuideTest {
    private val profile = ColorOsWirelessProfile
    private val screen = ScreenRect(0, 0, 720, 1600)
    private val button = ScreenRect(600, 238, 672, 282)
    private val toggle = PageNode("", "关闭", false, button, profile.SWITCH, className = "android.widget.Switch")
    private val title = PageNode("WLAN", "", false, ScreenRect(116, 111, 614, 154))
    private val page = PageSnapshot(profile.PACKAGE, listOf(title, toggle))

    private fun course(id: String): UsageGuide {
        val path = "setting/$id.json"
        return (UsageGuideLoader.load(path, checkNotNull(javaClass.getResource("/$path")).readText())
            as GuideLoadResult.Loaded).value
    }

    @Test fun sharedSwitchNeedsTheMatchingPage() {
        val wifi = course(profile.WIFI)
        val bt = course(profile.BLUETOOTH)
        assertEquals(button, PageStepMatcher.resolveEntry(wifi, page, screen)?.targetRect)
        assertNull(PageStepMatcher.resolveEntry(bt, page, screen))
        val other = page.copy(nodes = listOf(title.copy(text = "蓝牙"), toggle))
        assertNull(PageStepMatcher.resolveEntry(wifi, other, screen))
        assertEquals(button, PageStepMatcher.resolveEntry(bt, other, screen)?.targetRect)
        assertNull(PageStepMatcher.resolveEntry(wifi, other.copy(nodes = other.nodes + title), screen))
        assertNull(PageStepMatcher.resolveEntry(wifi, page.copy(packageName = "other"), screen))
    }

    @Test fun switchAlreadyOnDoesNotAskToTurnItOff() {
        val wifi = course(profile.WIFI)
        val active = page.copy(nodes = listOf(title, toggle.copy(desc = "开启")))
        assertFalse(PageStepMatcher.resolveEntry(wifi, active, screen)!!.targetFound)
        val enable = wifi.steps.first()
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(enable, page, active, screen))
        assertEquals(StepOutcome.ALREADY_AT_TARGET, StepOutcomeEvaluator.evaluate(enable, active, active, screen))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(wifi.steps.last(), active, active, screen))
    }

    @Test fun aBackgroundConnectionCannotFinishPractice() {
        val step = course(profile.WIFI).steps.last()
        val before = page.copy(nodes = listOf(title, toggle.copy(text = "开启", desc = "")))
        val after = before.copy(nodes = before.nodes + PageNode("已连接", "", false, button,
            "android:id/summary", className = "android.widget.TextView"))
        val click = StepActionEvidence(ObservedAction.CLICK, profile.PACKAGE, true)
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, before, after, screen))
        assertEquals(StepOutcome.WAITING,
            StepOutcomeEvaluator.evaluate(step, before, after, screen, click.copy(targetMatched = false)))
        assertEquals(StepOutcome.WAITING, StepOutcomeEvaluator.evaluate(step, after, after, screen, click))
        assertEquals(StepOutcome.COMPLETED, StepOutcomeEvaluator.evaluate(step, before, after, screen, click))
    }

    @Test fun noNetworkNamesOrPasswordTargetsNeeded() {
        val guide = course(profile.WIFI)
        val secret = PageNode("", "", false, button, password = true)
        assertTrue(guide.steps.last().targets.isEmpty())
        assertTrue(PageStepMatcher.resolveEntry(guide, page.copy(nodes = page.nodes + secret), screen)!!.blocked)
        val path = "setting/sys_wifi.json"
        val raw = checkNotNull(javaClass.getResource("/$path")).readText()
        assertTrue(UsageGuideLoader.load(path, raw.replace("FREE_PRACTICE", "SHIELD_OUTSIDE_HOLE"))
            is GuideLoadResult.Invalid)
    }

    @Test fun choiceAreaExcludesArrowsAndRejectsGaps() {
        val a = ScreenRect(0, 439, 620, 550)
        val b = ScreenRect(0, 550, 620, 661)
        assertEquals(ScreenRect(0, 439, 620, 661), profile.choices(listOf(b, a), screen))
        assertNull(profile.choices(listOf(a, b.copy(top = 601)), screen))
        assertNull(profile.choices(emptyList(), screen))
    }
}

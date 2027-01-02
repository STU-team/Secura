package com.stuteam.secura.usageguide

import com.stuteam.secura.flow.usageguide.ScaffoldLevel
import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CalendarPracticeTest {
    private val path = "health/calendar_remind.json"
    private val guide = (UsageGuideLoader.load(path, File("src/main/assets/guides/$path").readText())
        as GuideLoadResult.Loaded).value
    private val pkg = "com.coloros.calendar"
    private val screen = ScreenRect(0, 0, 720, 1600)
    private val page = PageSnapshot(pkg, listOf(
        PageNode("日历", "", false, ScreenRect(30, 70, 170, 150)),
        PageNode("", "新建", true, ScreenRect(600, 70, 690, 150))
    ))
    private var time = 100L
    private var box: StepResolutionSnapshot? = null

    private fun start(level: ScaffoldLevel): GuideSessionPolicy {
        val p = GuideSessionPolicy("app", setOf(pkg), initialScaffoldLevel = level,
            clockMs = { time }, hooks = GuideSessionHooks(onRender = { _, rect -> box = rect }))
        assertTrue(p.loadLesson(guide))
        p.startFirstStep()
        // 模拟窗口事件早于会话创建。
        p.onPageSnapshot(page.copy(nodes = emptyList()), screen)
        assertEquals(0, p.engine.stepIndex)
        repeat(3) { p.onPageSnapshot(page, screen) }
        assertEquals("new_event", p.engine.currentStep?.id)
        return p
    }

    @Test fun guidedResumesOnSameStep() {
        val p = start(ScaffoldLevel.L1)
        assertNotNull(box)
        assertTrue(p.suspendForUndo())
        p.resumeFromUndo()
        p.onPageSnapshot(page, screen)
        assertEquals("new_event", p.engine.currentStep?.id)
        assertNotNull(box)
    }

    @Test fun calendarConsentIsNotLandingPage() {
        val p = GuideSessionPolicy("app", setOf(pkg))
        assertTrue(p.loadLesson(guide))
        p.startFirstStep()
        p.onWindowPackage(pkg)
        p.goNextManual()
        assertEquals(0, p.engine.stepIndex)
        p.onPageSnapshot(page.copy(nodes = listOf(page.nodes.first(),
            PageNode("不同意", "", true, ScreenRect(288, 1493, 432, 1536),
                resourceId = "com.coloros.calendar:id/disagree"))), screen)
        assertTrue(p.stopped)
        assertFalse(p.overlayVisible)
    }

    @Test fun cannotConfirmUnverifiedClick() {
        val p = start(ScaffoldLevel.L1)
        assertFalse(p.canConfirmManually)
        p.goNextManual()
        assertEquals("new_event", p.engine.currentStep?.id)
    }

    @Test fun levelTwoKeepsTargetVisibleBeforeDelayedHint() {
        val p = start(ScaffoldLevel.L2)
        assertNotNull(box)
        time += 7999
        p.tick(time)
        p.onPageSnapshot(page, screen)
        assertNotNull(box)
        time++
        p.tick(time)
        p.onPageSnapshot(page, screen)
        assertNotNull(box)
    }

    @Test fun independentFallsBackWithoutSkipping() {
        val p = start(ScaffoldLevel.L3)
        assertNotNull(box)
        time += 25000
        p.tick(time)
        p.onPageSnapshot(page, screen)
        assertEquals(ScaffoldLevel.L2, p.currentScaffoldLevel)
        assertEquals("new_event", p.engine.currentStep?.id)
    }
}

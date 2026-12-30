package com.stuteam.secura.usageguide

import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ExitUndoTest {
    private val ticket = ExitWindow("settings", 7, 100L)

    @Test fun expiryIsExclusive() {
        assertTrue(ticket.accepts("settings", 7, 15099, true))
        assertFalse(ticket.accepts("settings", 7, 15100, true))
        assertFalse(ticket.accepts("settings", 7, 99, true))
    }

    @Test fun rejectLockOrWindowChange() {
        assertFalse(ticket.accepts("settings", 7, 101, false))
        assertFalse(ticket.accepts("settings", 8, 101, true))
        assertFalse(ticket.accepts("other", 7, 101, true))
        assertFalse(ticket.accepts(null, null, 101, true))
    }

    @Test fun resumeReevaluatesWithoutAdvancing() {
        val path = "health/calendar_remind.json"
        val guide = (UsageGuideLoader.load(path, File("src/main/assets/guides/$path").readText())
            as GuideLoadResult.Loaded).value
        var refresh = 0
        val policy = GuideSessionPolicy("app", setOf(guide.targetPackage),
            hooks = GuideSessionHooks(onRequestReevaluate = { refresh++ }))
        assertTrue(policy.loadLesson(guide))
        policy.startFirstStep()
        policy.onWindowPackage(guide.targetPackage)
        val index = policy.engine.stepIndex
        assertTrue(index >= 0)
        assertTrue(policy.suspendForUndo())
        assertFalse(policy.overlayVisible)
        val count = refresh
        policy.resumeFromUndo()
        assertTrue(policy.overlayVisible)
        assertEquals(index, policy.engine.stepIndex)
        assertTrue(refresh > count)
        policy.stop()
        policy.resumeFromUndo()
        assertFalse(policy.overlayVisible)
    }
}

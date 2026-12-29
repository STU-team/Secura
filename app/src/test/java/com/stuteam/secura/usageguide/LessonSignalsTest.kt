package com.stuteam.secura.usageguide

import com.stuteam.secura.access.ActionSignalKind
import com.stuteam.secura.access.UserActionSignal
import com.stuteam.secura.flow.usageguide.*
import com.stuteam.secura.recognize.usageguide.model.*
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import org.junit.Assert.*
import org.junit.Test

class LessonSignalsTest {
    private val judge = LessonStepCompletionEvaluator()
    private val step = UsageGuideStep(
        id = "apply", page = PageCondition(emptyList()), targets = emptyList(),
        action = ActionSpec(ActionType.TAP, OverlayTouchMode.SHIELD_OUTSIDE_HOLE),
        success = SuccessCondition.EventConfirmed, timeoutMs = 8000L,
        hintFull = "应用", hintShort = "应用", onWrong = WrongActionPolicy.STAY_CURRENT_STEP
    )
    private val click = UserActionSignal(ActionSignalKind.CLICK, "settings", 1, "Button",
        "private", false, 20, 40, 500, 10)

    @Test fun noUiTextCrossesBoundary() {
        for (kind in ActionSignalKind.entries) {
            val signal = click.copy(kind = kind).forLesson()
            assertEquals(kind.name, signal.kind.name)
            assertEquals("", signal.label)
        }
    }

    @Test fun shieldCannotAdvance() {
        val signal = click.copy(kind = ActionSignalKind.SHIELD_OUTSIDE_TOUCH).forLesson()
        assertEquals("", signal.packageName)
        assertEquals(VerdictReason.OUTSIDE_TOUCH, judge.adjudicate(step, signal, null, null).reason)
    }

    @Test fun waitForSemanticEvidence() {
        assertNotEquals(VerdictAction.ADVANCE, judge.adjudicate(step, click.forLesson(), null, null).action)
        assertEquals(VerdictAction.ADVANCE, judge.adjudicate(step, null, null, StepOutcome.COMPLETED).action)
    }

    @Test fun passwordStopsLesson() {
        val signal = click.copy(passwordField = true).forLesson()
        assertEquals(VerdictAction.RISK_BLOCK, judge.adjudicate(step, signal, null, null).action)
    }
}

package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.usageguide.model.TeachingMode
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C-22：LessonEngine 在 STOP_BEFORE_CONFIRM 时按课程给出核对清单，
 * 且未知课程保持历史通用清单不变；HIGH 风险（BLOCKED）不带 HALF 清单。
 */
class LessonSafetyChecklistEngineTest {

    private val snapshots = mutableListOf<LessonViewState>()

    private fun startWith(guide: UsageGuide): LessonEngine {
        val engine = LessonEngine { snapshots.add(it) }
        engine.load(guide)
        engine.start()
        return engine
    }

    @Test
    fun `hospital half stop uses tailored checklist and locks`() {
        val guide = GuideFixtures.guide(
            id = "hospital_register",
            mode = TeachingMode.HALF,
            steps = arrayOf(
                GuideFixtures.step("stop_before_confirm", hintFull = "先别点确认，核对医院科室和时间")
            )
        )
        val engine = startWith(guide)

        val result = engine.onOutcome(StepOutcome.STOP_BEFORE_CONFIRM)

        assertTrue(result is LessonResult.SafetyStopped)
        val checklist = (result as LessonResult.SafetyStopped).checklist
        assertTrue(checklist.any { it.contains("就诊人") })
        assertTrue(checklist.any { it.contains("官方") })
        assertEquals(LessonState.SAFETY_STOPPED, engine.state)
        assertEquals(checklist, snapshots.last().safetyChecklist)
        assertTrue(snapshots.last().blocked)
    }

    @Test
    fun `unknown half guide keeps default checklist`() {
        val guide = GuideFixtures.guide(
            id = "generic_half",
            mode = TeachingMode.HALF,
            steps = arrayOf(GuideFixtures.step("stop_before_confirm"))
        )
        val engine = startWith(guide)

        val result = engine.onOutcome(StepOutcome.STOP_BEFORE_CONFIRM) as LessonResult.SafetyStopped

        assertEquals(LessonEngine.DEFAULT_SAFETY_CHECKLIST, result.checklist)
    }

    @Test
    fun `blocked outcome still carries empty checklist for high risk speech`() {
        val guide = GuideFixtures.guide(
            id = "hospital_register",
            mode = TeachingMode.HALF,
            steps = arrayOf(GuideFixtures.step("s1"))
        )
        val engine = startWith(guide)

        val result = engine.onOutcome(StepOutcome.BLOCKED) as LessonResult.SafetyStopped

        // HIGH 风险不展示 HALF 清单，避免风险页继续引导核对付款信息；语音走 highRisk 分支。
        assertTrue(result.checklist.isEmpty())
        assertTrue(snapshots.last().safetyChecklist.isEmpty())
    }
}

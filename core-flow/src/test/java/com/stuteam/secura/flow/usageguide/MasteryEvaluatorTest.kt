package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MasteryEvaluatorTest {

    private val evaluator = MasteryEvaluator()

    private fun guideWithSteps(n: Int, prefix: String = "步骤"): UsageGuide {
        val steps = Array(n) { i ->
            GuideFixtures.step("s${i + 1}", hintShort = "$prefix${i + 1}", hintFull = "完整$prefix${i + 1}")
        }
        return GuideFixtures.guide("g$n", "测试课$n", *steps)
    }

    @Test
    fun allIndependentWithNoErrorsGetsFullScoreAndMastered() {
        val guide = guideWithSteps(4)
        val stats = guide.steps.map { StepPracticeStat(it.id, hintCount = 0, errorCount = 0) }
        val report = evaluator.evaluate(guide, stats)

        assertEquals(100, report.score)
        assertEquals(MasteryLevel.MASTERED, report.level)
        assertEquals(4, report.independentSteps)
        assertEquals(1.0, report.independentRatio!!, 0.0001)
        assertTrue(report.weakestStepIds.isEmpty())
        assertEquals(3, report.reviewCard.lines.size)
    }

    @Test
    fun noStatsReturnsUnknownButStillBuildsThreeCards() {
        val guide = guideWithSteps(5)
        val report = evaluator.evaluate(guide, emptyList())

        assertNull(report.score)
        assertNull(report.independentRatio)
        assertEquals(MasteryLevel.UNKNOWN, report.level)
        assertEquals(5, report.totalSteps)
        assertEquals(3, report.reviewCard.lines.size)
        assertEquals("测试课5", report.reviewCard.title)
    }

    @Test
    fun nullGuideReturnsUnknownAndSafeCards() {
        val report = evaluator.evaluate(null, emptyList())
        assertEquals(MasteryLevel.UNKNOWN, report.level)
        assertEquals(3, report.reviewCard.lines.size)
        assertEquals(ReviewCardGenerator.FALLBACK_TITLE, report.reviewCard.title)
    }

    @Test
    fun allHelpedWithErrorsScoresZeroAndNeedsPractice() {
        val guide = guideWithSteps(2)
        val stats = guide.steps.map {
            StepPracticeStat(it.id, hintCount = 2, errorCount = 2, independent = false)
        }
        val report = evaluator.evaluate(guide, stats)

        assertEquals(0, report.score)
        assertEquals(MasteryLevel.NEEDS_PRACTICE, report.level)
        assertEquals(0, report.independentSteps)
    }

    @Test
    fun mostlyIndependentWithOneHintIsBasicNotMastered() {
        val guide = guideWithSteps(4)
        val stats = guide.steps.mapIndexed { i, s ->
            if (i == 0) StepPracticeStat(s.id, hintCount = 1, errorCount = 0, independent = false)
            else StepPracticeStat(s.id, hintCount = 0, errorCount = 0)
        }
        val report = evaluator.evaluate(guide, stats)

        // ratio=0.75；hintPressure=1/8；errorPressure=0
        // 100*(0.6*0.75 + 0.25*0.875 + 0.15) = 81.875 → 82
        assertEquals(82, report.score)
        assertEquals(MasteryLevel.BASIC, report.level)
        assertEquals(3, report.independentSteps)
    }

    @Test
    fun weakestStepsAreOrderedByHintAndErrorPressure() {
        val guide = guideWithSteps(4)
        val stats = listOf(
            StepPracticeStat("s1", hintCount = 0, errorCount = 0),
            StepPracticeStat("s2", hintCount = 3, errorCount = 0), // pressure 6
            StepPracticeStat("s3", hintCount = 0, errorCount = 3), // pressure 3
            StepPracticeStat("s4", hintCount = 1, errorCount = 1)  // pressure 3
        )
        val report = evaluator.evaluate(guide, stats)
        assertEquals(listOf("s2", "s3", "s4"), report.weakestStepIds)
    }

    @Test
    fun unknownStepIdsAreIgnored() {
        val guide = guideWithSteps(2)
        val stats = listOf(
            StepPracticeStat("s1"),
            StepPracticeStat("ghost_step", hintCount = 9)
        )
        val report = evaluator.evaluate(guide, stats)
        assertEquals(1, report.completedSteps)
        assertEquals(0, report.totalHints) // ghost 的提示不计入
    }

    @Test
    fun reviewCardHasExactlyThreeLinesForAnyStepCount() {
        for (n in 0..6) {
            val guide = if (n == 0) GuideFixtures.guide("empty", "空课") else guideWithSteps(n)
            val card = evaluator.evaluate(guide, emptyList()).reviewCard
            assertEquals("n=$n 必须恰好 3 条", 3, card.lines.size)
            card.lines.forEach { line ->
                assertTrue("n=$n 存在空行", line.isNotBlank())
                assertTrue(
                    "n=$n 超长：$line",
                    line.codePointCount(0, line.length) <= ReviewText.MAX_LINE_CODE_POINTS
                )
            }
            assertEquals("n=$n 三条应互不相同", card.lines.toSet().size, 3)
        }
    }

    @Test
    fun withoutStatsCardSamplesFirstMiddleLast() {
        val guide = guideWithSteps(5)
        val lines = evaluator.evaluate(guide, emptyList()).reviewCard.lines
        assertEquals(listOf("步骤1", "步骤3", "步骤5"), lines)
    }

    @Test
    fun withStatsCardCoversFirstLastAndPrioritizesWeakStep() {
        val guide = guideWithSteps(5)
        val stats = guide.steps.mapIndexed { i, s ->
            when (i) {
                4 -> StepPracticeStat(s.id, hintCount = 3, errorCount = 2, independent = false) // 最薄弱
                1 -> StepPracticeStat(s.id, hintCount = 2, errorCount = 0, independent = false) // 次薄弱
                else -> StepPracticeStat(s.id)
            }
        }
        val lines = evaluator.evaluate(guide, stats).reviewCard.lines
        // 首尾必须覆盖，剩余名额给最薄弱的 s5（末步已在）与 s2
        assertTrue("应包含首步：$lines", lines.contains("步骤1"))
        assertTrue("应包含末步：$lines", lines.contains("步骤5"))
        assertTrue("应优先薄弱步 s2：$lines", lines.contains("步骤2"))
        assertEquals(3, lines.size)
    }

    @Test
    fun longHintIsTruncatedToFourteenCodePoints() {
        val longShort = "一二三四五六七八九十一二三四五六七八九十" // 20 字
        val guide = GuideFixtures.guide(
            "long", "长文案课",
            GuideFixtures.step("s1", hintShort = longShort, hintFull = longShort)
        )
        val line = evaluator.evaluate(guide, emptyList()).reviewCard.lines.first()
        assertEquals(14, line.codePointCount(0, line.length))
    }

    @Test
    fun cardNeverContainsStepIdOrChatLikeInput() {
        val guide = GuideFixtures.guide(
            "chat_demo", "聊天课",
            GuideFixtures.step("secret_step_id_9f3a", hintShort = "点发送", hintFull = "点发送按钮")
        )
        val card = evaluator.evaluate(guide, emptyList()).reviewCard
        val joined = card.lines.joinToString()
        assertFalse(joined.contains("secret_step_id_9f3a"))
        assertFalse(joined.contains("chat_demo"))
        assertTrue(joined.contains("点发送"))
    }

    @Test
    fun cardTitleIsBoundedAndComesFromGuide() {
        val longTitle = "一二三四五六七八九十一二三四五六七八九十"
        val guide = GuideFixtures.guide("t", longTitle, GuideFixtures.step("s1"))
        val title = evaluator.evaluate(guide, emptyList()).reviewCard.title
        assertEquals(ReviewText.MAX_TITLE_CODE_POINTS, title.codePointCount(0, title.length))
    }
}

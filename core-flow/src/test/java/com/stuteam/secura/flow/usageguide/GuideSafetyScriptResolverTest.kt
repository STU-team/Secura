package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.flow.script.RiskScriptResolver
import com.stuteam.secura.recognize.usageguide.model.TeachingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideSafetyScriptResolverTest {

    private val resolver = GuideSafetyScriptResolver

    @Test
    fun `high risk uses controlled lines and reuses C-5 exit guide`() {
        val content = resolver.highRisk()

        assertEquals(SafetySpeechKind.HIGH_RISK, content.kind)
        assertTrue(content.locksStepSpeech)
        assertTrue(content.checklist.isEmpty())
        assertTrue(content.spokenText.contains("别点确认"))
        assertTrue(content.spokenText.contains("密码或验证码"))
        assertTrue(content.spokenText.contains(RiskScriptResolver.DEFAULT_EXIT_GUIDE))
    }

    @Test
    fun `resolveStop distinguishes half checklist from high risk`() {
        val high = resolver.resolveStop(emptyList())
        assertEquals(SafetySpeechKind.HIGH_RISK, high.kind)

        val half = resolver.resolveStop(listOf("核对金额"))
        assertEquals(SafetySpeechKind.HALF_CHECKPOINT, half.kind)
        assertTrue(half.locksStepSpeech)
    }

    @Test
    fun `hospital half checklist covers source patient fee and family decision`() {
        val guide = GuideFixtures.guide(
            id = "hospital_register",
            mode = TeachingMode.HALF,
            steps = arrayOf(GuideFixtures.step("stop_before_confirm"))
        )
        val checklist = resolver.checklistFor(guide)

        assertTrue(checklist.any { it.contains("官方") })
        assertTrue(checklist.any { it.contains("就诊人") })
        assertTrue(checklist.any { it.contains("费用") })
        assertTrue(checklist.last().contains("本人或家人"))

        val content = resolver.halfCheckpoint(checklist, "先别点确认，核对医院科室和时间")
        assertTrue(content.spokenText.startsWith("先别点确认"))
        assertTrue(content.spokenText.contains("就诊人"))
        assertTrue(content.spokenText.contains("我不会替您点确认"))
        // 每条清单都要能被 TTS 朗读，且整段以句号收尾。
        checklist.forEach { assertTrue(it.isNotBlank()) }
        assertTrue(content.spokenText.endsWith("。"))
    }

    @Test
    fun `utility bill half checklist covers account amount and official channel`() {
        val guide = GuideFixtures.guide(
            id = "utility_bill",
            mode = TeachingMode.HALF,
            steps = arrayOf(GuideFixtures.step("stop_before_confirm"))
        )
        val checklist = resolver.checklistFor(guide)

        assertTrue(checklist.any { it.contains("官方缴费渠道") })
        assertTrue(checklist.any { it.contains("户号") })
        assertTrue(checklist.any { it.contains("金额") })
        assertTrue(checklist.any { it.contains("陌生个人") })
    }

    @Test
    fun `unknown and null guides fall back to engine default checklist`() {
        val unknown = GuideFixtures.guide(id = "some_other_half", mode = TeachingMode.HALF)
        assertEquals(LessonEngine.DEFAULT_SAFETY_CHECKLIST, resolver.checklistFor(unknown))
        assertEquals(LessonEngine.DEFAULT_SAFETY_CHECKLIST, resolver.checklistFor(null))
    }

    @Test
    fun `sos advisory only fires on enable_sos step and does not lock`() {
        val guide = GuideFixtures.guide(
            id = GuideSafetyScriptResolver.SOS_GUIDE_ID,
            mode = TeachingMode.FULL,
            steps = arrayOf(
                GuideFixtures.step("open_settings", hintFull = "打开手机设置"),
                GuideFixtures.step(
                    GuideSafetyScriptResolver.SOS_WARNING_STEP_ID,
                    hintFull = "只设置联系人，别真的拨打"
                )
            )
        )

        assertNull(resolver.stepAdvisory(guide, 0))

        val advisory = resolver.stepAdvisory(guide, 1)
        requireNotNull(advisory)
        assertEquals(SafetySpeechKind.SAFETY_ADVISORY, advisory.kind)
        assertFalse(advisory.locksStepSpeech)
        assertTrue(advisory.spokenText.contains("只设置联系人"))
        assertTrue(advisory.spokenText.contains("不用真的拨打"))
        assertTrue(advisory.spokenText.contains("一百一十"))
        assertTrue(advisory.spokenText.contains("真有紧急情况再拨"))
    }

    @Test
    fun `sos advisory absent for other guides even with same step id`() {
        val guide = GuideFixtures.guide(
            id = "other_guide",
            steps = arrayOf(GuideFixtures.step(GuideSafetyScriptResolver.SOS_WARNING_STEP_ID))
        )
        assertNull(resolver.stepAdvisory(guide, 0))
    }
}

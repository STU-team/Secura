package com.stuteam.secura.recognize.usageguide.model

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageGuideLoaderTest {
    private val fontGuide = checkNotNull(javaClass.getResource("/setting/sys_font_size.json")).readText()

    @Test
    fun loadsBundledFontGuideWithSemanticCompletion() {
        val result = UsageGuideLoader.load("setting/sys_font_size.json", fontGuide)
        val guide = (result as GuideLoadResult.Loaded).value
        assertEquals(UsageGuideCategory.SETTING, guide.category)
        assertEquals(TeachingMode.FULL, guide.mode)
        assertEquals(3, guide.steps.size)
        assertTrue(guide.steps.take(2).all { it.success is SuccessCondition.PageMatch })
        val drag = guide.steps.last()
        assertEquals(ActionType.DRAG, drag.action?.type)
        val reached = drag.success as SuccessCondition.SliderReached
        assertEquals(0.75, reached.minProgress, 0.0)
        assertEquals(listOf("android.widget.SeekBar"), reached.target.classNames)
    }

    @Test
    fun rejectsMalformedJsonAndWrongFieldTypes() {
        assertInvalid("{", "JSON")
        assertInvalid(fontGuide.replace("\"title\"", "title"), "JSON")
        assertInvalid(fontGuide + "{}", "JSON")
        assertInvalid(fontGuide.replace("\"setting\"", "false"), "category")
        assertInvalid(fontGuide.replace("15000", "\"15000\""), "timeoutMs")
        assertInvalid(fontGuide.replace("15000", "15000.5"), "timeoutMs")
    }

    @Test
    fun rejectsDuplicateIdsAndMismatchedFileName() {
        assertInvalid(fontGuide.replace("\"open_font_size\"", "\"open_display\""), "步骤 ID 重复")
        val result = UsageGuideLoader.load("other.json", fontGuide)
        assertEquals("文件名必须为 sys_font_size.json", (result as GuideLoadResult.Invalid).reason)
        val catalog = UsageGuideLoader.loadCatalog(
            mapOf("setting/sys_font_size.json" to fontGuide, "guides/setting/sys_font_size.json" to fontGuide)
        )
        assertTrue((catalog as GuideLoadResult.Invalid).reason.contains("引导 ID 重复"))
    }

    @Test
    fun rejectsBlankHintNegativeTimeoutAndInvalidProgress() {
        assertInvalid(fontGuide.replace("向上滑找字体，点字体与显示或字体大小", " "), "hintFull")
        assertInvalid(fontGuide.replace("15000", "-1"), "timeoutMs")
        assertInvalid(fontGuide.replace("\"minProgress\": 0.75", "\"minProgress\": 1.5"), "minProgress")
    }

    @Test
    fun rejectsHalfGuideWithoutSafeTerminalStep() {
        assertInvalid(fontGuide.replace("\"FULL\"", "\"HALF\""), "STOP_BEFORE_CONFIRM")
        val unsafeStop = halfGuide.replace(
            "\"success\": {\"type\": \"STOP_BEFORE_CONFIRM\"}",
            "\"action\": {\"type\": \"TAP\", \"overlayTouchMode\": \"SHIELD_OUTSIDE_HOLE\"}, " +
                "\"success\": {\"type\": \"STOP_BEFORE_CONFIRM\"}"
        )
        assertInvalid(unsafeStop, "安全截断步骤不能配置动作")
        val result = UsageGuideLoader.load("sys_font_size.json", halfGuide)
        assertEquals(SuccessCondition.StopBeforeConfirm, (result as GuideLoadResult.Loaded).value.steps.single().success)
    }

    private fun withFontTarget(target: String): String {
        val json = JsonParser.parseString(fontGuide).asJsonObject
        json.getAsJsonArray("steps")[1].asJsonObject.add("target", JsonParser.parseString(target))
        return json.toString()
    }

    @Test
    fun rejectsOperationalTargetsForPasswordsVerificationCodesAndPayment() {
        for (label in listOf("支付密码", "验证码", "确认付款", "confirm_pay")) {
            assertInvalid(withFontTarget("""{"texts":["$label"]}"""), "目标包含")
        }
        assertInvalid(fontGuide.replace("点一下显示与亮度", "请输入支付密码"), "提示包含")
    }

    @Test
    fun preservesSelectorPriority() {
        val guide = withFontTarget("""[{"resourceIds":["settings:id/font_size"]},{"texts":["字体大小"]}]""")
        val loaded = UsageGuideLoader.load("sys_font_size.json", guide) as GuideLoadResult.Loaded
        val targets = loaded.value.steps[1].targets
        assertEquals(listOf("settings:id/font_size"), targets[0].resourceIds)
        assertEquals(listOf("字体大小"), targets[1].texts)
    }

    @Test
    fun loadsStepsAlongsideTeamCatalogAndVerifiesFontMetadata() {
        val catalog = checkNotNull(javaClass.getResource("/catalog.json")).readText()
        val sources = mapOf("guides/catalog.json" to catalog, "guides/setting/sys_font_size.json" to fontGuide)
        val guide = (UsageGuideLoader.loadCatalog(sources) as GuideLoadResult.Loaded).value.single()
        val cards = JsonParser.parseString(catalog).asJsonObject.getAsJsonArray("guides")
        val card = cards.single { it.asJsonObject.get("id").asString == guide.id }.asJsonObject
        assertEquals(guide.category.name.lowercase(), card.get("category").asString)
        assertEquals(guide.wave.name, card.get("wave").asString)
        assertEquals(guide.mode.name, card.get("form").asString)
        assertEquals(guide.targetPackage, card.get("launchTarget").asString)
        val misplaced = UsageGuideLoader.load("contact/sys_font_size.json", fontGuide)
        assertTrue(misplaced is GuideLoadResult.Invalid)
    }

    @Test
    fun rejectsContradictoryDragAndSensitiveInstructionsIncludingTerminalStep() {
        assertInvalid(fontGuide.replace("\"minProgress\": 0.75", "\"minProgress\": 0.9"), "不得低于验收进度")
        assertInvalid(halfGuide.replace("请在确认前停下", "点确认付款"), "提示包含")
        assertInvalid(fontGuide.replace("点一下显示与亮度", "输 入 验 证 码"), "提示包含")
    }

    private fun assertInvalid(json: String, message: String) {
        val result = UsageGuideLoader.load("sys_font_size.json", json)
        assertTrue(result.toString(), result is GuideLoadResult.Invalid && result.reason.contains(message))
    }

    private val halfGuide = """
        {
          "id": "sys_font_size", "title": "安全截断示例", "category": "setting", "wave": "P0",
          "mode": "HALF", "appProfile": "settings", "targetPackage": "com.android.settings",
          "steps": [{
            "id": "stop", "page": {"packages": ["com.android.settings"]},
            "success": {"type": "STOP_BEFORE_CONFIRM"}, "timeoutMs": 15000,
            "hintFull": "请在确认前停下", "hintShort": "先停下", "onWrong": "STAY_CURRENT_STEP"
          }]
        }
    """.trimIndent()
}

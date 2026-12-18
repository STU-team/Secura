package com.stuteam.secura.flow.script

import com.stuteam.secura.recognize.SceneType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptLoaderTest {

    private val loader = ScriptLoader()

    @Test
    fun `all six scenes have non-empty steps`() {
        SceneType.values().forEach { scene ->
            val script = loader.scriptOf(scene)
            assertTrue("${scene} 缺少步骤", script.steps.isNotEmpty())
            script.steps.forEach { step ->
                assertTrue("${scene} 步骤 ${step.index} 语音为空", step.speakText.isNotBlank())
                assertTrue("${scene} 步骤 ${step.index} 屏幕文字为空", step.displayText.isNotBlank())
            }
        }
    }

    @Test
    fun `speak for existing step returns script text`() {
        val text = loader.speakFor(SceneType.AD, 2)
        assertEquals("看右上角，点小叉关掉", text)
    }

    @Test
    fun `display text for step matches`() {
        assertEquals("点右上角小叉", loader.displayFor(SceneType.AD, 2))
    }

    @Test
    fun `out of range step falls back to fallback sentence`() {
        val text = loader.speakFor(SceneType.AD, 99)
        assertEquals("广告关不掉，按下面退出就好", text)
    }

    @Test
    fun `unknown scene returns empty script and null fallback`() {
        // 场景不在表内（理论上枚举全覆盖），自定义空加载器验证兜底
        val empty = ScriptLoader(emptyMap())
        assertNull(empty.speakFor(SceneType.SETTINGS, 1))
        assertNull(empty.fallbackOf(SceneType.SETTINGS))
    }

    @Test
    fun `payment and unknown are risk only`() {
        assertTrue(loader.isRiskOnly(SceneType.PAYMENT))
        assertTrue(loader.isRiskOnly(SceneType.UNKNOWN))
        assertFalse(loader.isRiskOnly(SceneType.AD))
        assertFalse(loader.isRiskOnly(SceneType.SETTINGS))
    }

    @Test
    fun `extra sentence exists for live shopping countdown`() {
        assertEquals("限时是催人的，不用急", loader.extraOf(SceneType.LIVE_SHOPPING))
        assertNull(loader.extraOf(SceneType.AD))
    }

    @Test
    fun `fallback for payment is verification code warning`() {
        assertEquals("要验证码的地方，先别给", loader.fallbackOf(SceneType.PAYMENT))
    }

    @Test
    fun `every speak line stays short`() {
        SceneType.values().forEach { scene ->
            loader.scriptOf(scene).steps.forEach { step ->
                assertTrue("${scene} 步骤 ${step.index} 播报过长", step.speakText.length <= 16)
            }
        }
    }
}

class ScriptInterpolatorTest {

    @Test
    fun `replaces known placeholders`() {
        val out = ScriptInterpolator.interpolate("点右上角的{target}，关掉广告", mapOf("target" to "小叉"))
        assertEquals("点右上角的小叉，关掉广告", out)
    }

    @Test
    fun `unknown placeholder stays intact`() {
        val out = ScriptInterpolator.interpolate("找{target}或{missing}", mapOf("target" to "返回键"))
        assertEquals("找返回键或{missing}", out)
    }

    @Test
    fun `blank template yields empty`() {
        assertEquals("", ScriptInterpolator.interpolate("  ", mapOf("a" to "b")))
        assertEquals("", ScriptInterpolator.interpolate(null, mapOf("a" to "b")))
    }
}

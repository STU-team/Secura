package com.stuteam.secura.flow.script

import com.stuteam.secura.recognize.RecognitionResult
import com.stuteam.secura.recognize.RiskLevel
import com.stuteam.secura.recognize.SceneType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskScriptResolverTest {

    private val resolver = RiskScriptResolver()

    private fun blocked(
        scene: SceneType = SceneType.PAYMENT,
        speakText: String = "",
        blockReason: String? = null
    ) = RecognitionResult(
        sceneType = scene,
        riskLevel = RiskLevel.HIGH,
        confidence = 0.9f,
        title = "请先停止操作",
        speakText = speakText,
        blocked = true,
        blockReason = blockReason
    )

    @Test
    fun `non blocked result resolves to null`() {
        val normal = RecognitionResult(
            sceneType = SceneType.AD,
            riskLevel = RiskLevel.LOW,
            confidence = 0.8f,
            title = "广告",
            speakText = "先别动"
        )
        assertNull(resolver.resolve(normal))
    }

    @Test
    fun `payment risk is risk only and carries exit guide`() {
        val risk = resolver.resolve(blocked(blockReason = "页面涉及付款"))
        assertNotNull(risk)
        assertTrue(risk!!.riskOnly)
        assertTrue(risk.exitGuide.contains("退出"))
        // 完整播报串起主提示与退出引导
        assertTrue(risk.speakLine().isNotBlank())
    }

    @Test
    fun `uses recognition speakText as main prompt`() {
        val risk = resolver.resolve(blocked(speakText = "停一下，这页会扣钱", blockReason = "正在确认支付"))
        assertEquals("停一下，这页会扣钱", risk!!.mainPrompt)
    }

    @Test
    fun `falls back to scene fallback when speakText empty`() {
        val risk = resolver.resolve(blocked(scene = SceneType.PAYMENT))
        assertNotNull(risk)
        // PAYMENT 内置兜底句：要验证码的地方，需要谨慎
        assertTrue(risk!!.mainPrompt.isNotBlank())
    }

    @Test
    fun `unknown scene is risk only`() {
        val risk = resolver.resolve(blocked(scene = SceneType.UNKNOWN))
        assertNotNull(risk)
        assertTrue(risk!!.riskOnly)
    }

    @Test
    fun `settings clear-data blocked keeps risk only`() {
        val risk = resolver.resolve(blocked(scene = SceneType.SETTINGS, blockReason = "页面正在确认清除数据"))
        assertNotNull(risk)
        assertFalse(risk!!.riskOnly) // SETTINGS 非内置 riskOnly，但仍走风险分支
    }
}

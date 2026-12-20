package com.stuteam.secura.flow.script

import com.stuteam.secura.recognize.RecognitionResult
import com.stuteam.secura.recognize.SceneType

/**
 * 高风险播报内容（C-5）。
 *
 * @property mainPrompt 主风险提示，播给用户先停下
 * @property exitGuide 退出引导，告诉用户怎么退出
 * @property riskOnly true 表示只提示风险、不出现任何点击引导
 */
data class RiskScript(
    val mainPrompt: String,
    val exitGuide: String,
    val riskOnly: Boolean = true
) {
    /** 完整播报文本：主提示 + 退出引导；供 TTS 一次性朗读 */
    fun speakLine(): String = listOf(mainPrompt, exitGuide)
        .filter { it.isNotBlank() }
        .joinToString("。")
}

/**
 * 高风险播报解析器（纯 Kotlin，可单测）。
 *
 * 对应 C-5：blocked 为 true 时，只播风险提示与退出引导，
 * 不播任何下一步点击步骤提示，也不与状态机推进交叉触发。
 *
 * 取值优先级：
 * 1. 识别结果自带的 [RecognitionResult.speakText] / [blockReason]（B 侧已给大白话）；
 * 2. 场景话术兜底句 [ScriptLoader.fallbackOf]；
 * 3. 场景追加句 [ScriptLoader.extraOf]；
 * 4. 内置通用风险句兜底。
 */
class RiskScriptResolver(
    private val scripts: ScriptLoader = ScriptLoader()
) {
    /**
     * 解析风险播报内容。仅在 [result.blocked] 为 true 时调用；
     * 非拦截结果返回 null。
     */
    fun resolve(result: RecognitionResult): RiskScript? {
        if (!result.blocked) return null

        val scene = result.sceneType
        val fallback = scripts.fallbackOf(scene)
        val extra = scripts.extraOf(scene)

        val mainPrompt = when {
            result.speakText.isNotBlank() -> result.speakText.trim()
            !fallback.isNullOrBlank() -> fallback
            !extra.isNullOrBlank() -> extra
            else -> defaultPrompt(scene)
        }
        val exitGuide = when {
            !result.blockReason.isNullOrBlank() -> "先别操作，" + result.blockReason!!.trim() + "，按下面退出"
            !fallback.isNullOrBlank() -> fallback
            else -> DEFAULT_EXIT_GUIDE
        }

        return RiskScript(
            mainPrompt = mainPrompt,
            exitGuide = exitGuide,
            riskOnly = scripts.isRiskOnly(scene) || scene == SceneType.PAYMENT || scene == SceneType.UNKNOWN
        )
    }

    /** 是否为只提示风险、不出点击引导的场景（供上层渲染与播报拦截用） */
    fun isRiskOnly(result: RecognitionResult): Boolean =
        resolve(result)?.riskOnly ?: false

    private fun defaultPrompt(scene: SceneType): String = when (scene) {
        SceneType.PAYMENT -> "停一下，这页可能涉及付款"
        SceneType.UNKNOWN -> "这页我没认出来，先别急"
        else -> "这页先别操作，注意安全"
    }

    companion object {
        /** 通用退出引导兜底句 */
        const val DEFAULT_EXIT_GUIDE = "按下面退出这一页，或叫家人来看"
    }
}

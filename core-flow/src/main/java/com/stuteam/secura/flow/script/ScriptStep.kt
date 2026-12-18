package com.stuteam.secura.flow.script

/**
 * 单条引导话术。
 *
 * @property index 步骤序号，从 1 开始，与识别结果 steps 对齐
 * @property displayText 屏幕文字（提示条）
 * @property speakText 语音播报文本
 */
data class ScriptStep(
    val index: Int,
    val displayText: String,
    val speakText: String
)

/**
 * 一个场景的完整话术包。
 *
 * @property steps 按序号排列的引导步骤
 * @property fallback 兜底话术：连续失败或反复回到同一页时播报；可为空
 * @property extra 追加话术：命中附加特征（如倒计时、验证码）时播报；可为空
 * @property riskOnly true 表示只播风险提示、不出任何点击引导（支付/未知场景）
 */
data class SceneScript(
    val steps: List<ScriptStep> = emptyList(),
    val fallback: String? = null,
    val extra: String? = null,
    val riskOnly: Boolean = false
)

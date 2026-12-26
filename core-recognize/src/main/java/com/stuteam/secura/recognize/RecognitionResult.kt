package com.stuteam.secura.recognize

/** 页面场景类型，unknown 表示置信度不足，不硬猜 */
enum class SceneType {
    AD,
    MINI_GAME,
    LIVE_SHOPPING,
    LIVE_STREAM,
    GAME,
    CAMERA_SHOOTING,
    PAYMENT,
    SETTINGS,
    UNKNOWN
}

/** 风险等级，high 时只提示停止，不出现任何点击引导 */
enum class RiskLevel {
    LOW,
    MEDIUM,
    HIGH
}

/** 单步引导，targetRect 为空表示只给文字不给高亮 */
data class GuideStep(
    val index: Int,
    val hint: String,
    val targetRect: IntArray? = null
)

/** B 输出给 A 与 C 的统一识别结果，字段改动需三人同步 */
data class RecognitionResult(
    val sceneType: SceneType,
    val riskLevel: RiskLevel,
    val confidence: Float,
    val title: String,
    val speakText: String,
    val steps: List<GuideStep> = emptyList(),
    val blocked: Boolean = false,
    val blockReason: String? = null
)

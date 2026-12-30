package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep

/** 一个步骤四个通道的最终可播报/可展示文本，全部非空。 */
data class StepPhrases(
    val full: String,
    val short: String,
    val wrong: String,
    val praise: String
)

/**
 * C-21 话术解析器（纯 Kotlin，可单测）。
 *
 * 回退链（保证任何情况下都不空播）：
 * - FULL：`guideId.stepId.full` 覆盖 → 步骤自带 [UsageGuideStep.hintFull] → 通用兜底句；
 * - SHORT：`guideId.stepId.short` 覆盖 → [UsageGuideStep.hintShort] → 截断后的 hintFull → 通用短兜底；
 * - WRONG：`guideId.stepId.wrong` 覆盖 → 通用纠正池（按步序/错误次数）；
 * - PRAISE：`guideId.stepId.praise` 覆盖 → 通用鼓励池（按步序）。
 *
 * 注意：解析器不读取页面文本、聊天内容或用户输入；full/short 的权威来源是引导 JSON 静态字段。
 */
class GuidePhraseResolver(
    private val library: GuidePhraseLibrary = GuidePhraseLibrary()
) {
    fun full(guideId: String, step: UsageGuideStep): String =
        library.override(GuidePhraseKeys.keyOf(guideId, step.id, PhraseChannel.FULL))
            ?: step.hintFull.trim().takeIf { it.isNotEmpty() }
            ?: library.pools.fallbackFull

    fun short(guideId: String, step: UsageGuideStep): String {
        library.override(GuidePhraseKeys.keyOf(guideId, step.id, PhraseChannel.SHORT))?.let { return it }
        step.hintShort.trim().takeIf { it.isNotEmpty() }?.let { return it }
        ReviewText.shortLine(step.hintFull)?.let { return it }
        return library.pools.fallbackShort
    }

    fun wrong(guideId: String, step: UsageGuideStep, stepIndex: Int = 0, errorCount: Int = 0): String =
        library.override(GuidePhraseKeys.keyOf(guideId, step.id, PhraseChannel.WRONG))
            ?: library.pools.wrongAt(stepIndex, errorCount)

    fun praise(guideId: String, step: UsageGuideStep, stepIndex: Int = 0): String =
        library.override(GuidePhraseKeys.keyOf(guideId, step.id, PhraseChannel.PRAISE))
            ?: library.pools.praiseAt(stepIndex)

    fun phrases(
        guideId: String,
        step: UsageGuideStep,
        stepIndex: Int = 0,
        errorCount: Int = 0
    ): StepPhrases = StepPhrases(
        full = full(guideId, step),
        short = short(guideId, step),
        wrong = wrong(guideId, step, stepIndex, errorCount),
        praise = praise(guideId, step, stepIndex)
    )
}

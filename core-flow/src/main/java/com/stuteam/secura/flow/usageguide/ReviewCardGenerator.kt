package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep

/**
 * 三步复习卡内容（C-21）。
 *
 * @property title 课程标题（来自引导 JSON，不超过 16 个 code point）
 * @property headline 掌握度短标题（如“熟练了 / 基本掌握 / 再练一遍”），A 可渲染为大字
 * @property lines 恰好 3 条动作摘要，每条不超过 14 个 code point
 */
data class LessonReviewCard(
    val title: String,
    val headline: String,
    val lines: List<String>
) {
    init {
        require(lines.size == REVIEW_LINE_COUNT) { "复习卡必须恰好 $REVIEW_LINE_COUNT 条，实际 ${lines.size}" }
        require(lines.all { it.codePointCount(0, it.length) <= ReviewText.MAX_LINE_CODE_POINTS }) {
            "复习卡存在超过 ${ReviewText.MAX_LINE_CODE_POINTS} 字的短句：$lines"
        }
    }

    companion object {
        const val REVIEW_LINE_COUNT = 3
    }
}

/** 文本清理与按 code point 截断（避免截断代理对/emoji 产生乱码）。 */
object ReviewText {
    const val MAX_LINE_CODE_POINTS = 14
    const val MAX_TITLE_CODE_POINTS = 16

    private val WHITESPACE = Regex("\\s+")
    private val EDGE_PUNCTUATION = charArrayOf(
        '，', '。', '、', '；', '：', '！', '？', '.', ',', ';', ':', '!', '?',
        '“', '”', '"', '\'', '（', '）', '(', ')', '【', '】', '[', ']', '…', '~', '～'
    )

    fun clean(raw: String?): String =
        raw.orEmpty().replace(WHITESPACE, " ").trim().trim(*EDGE_PUNCTUATION)

    fun takeCodePoints(text: String, max: Int): String {
        if (text.codePointCount(0, text.length) <= max) return text
        val end = text.offsetByCodePoints(0, max)
        return text.substring(0, end).trim(*EDGE_PUNCTUATION)
    }

    /** 清理后截断到 [MAX_LINE_CODE_POINTS]；空白或截断后为空返回 null。 */
    fun shortLine(raw: String?): String? {
        val cleaned = clean(raw)
        if (cleaned.isEmpty()) return null
        return takeCodePoints(cleaned, MAX_LINE_CODE_POINTS).ifBlank { null }
    }
}

private data class IndexedCandidate(val index: Int, val text: String, val pressure: Int)

/**
 * 复习卡生成器（纯 Kotlin）。
 *
 * 内容来源只有两类，结构上保证不含用户聊天内容、页面文本或截图：
 * 1. 引导 JSON 每个步骤的静态 `hintShort`（优先）/ `hintFull`（截断）/ 动作类型短标签；
 * 2. [GuidePhrasePools.reviewPadding] 固定安全补齐句。
 *
 * 选步策略：
 * - 有练习统计时：先保证首步、末步覆盖，再按“提示次数×2 + 错误次数”的薄弱度补满 3 条；
 * - 无统计时：取首、中、末三步（与 A-23 兜底 `LocalReviewCardBuilder` 的采样一致）；
 * - 文案去重；引导不足 3 步或候选重复时用固定补齐句凑齐“恰好 3 条”。
 */
class ReviewCardGenerator(
    private val library: GuidePhraseLibrary = GuidePhraseLibrary()
) {
    fun generate(
        guide: UsageGuide?,
        stats: List<StepPracticeStat> = emptyList(),
        headline: String = DEFAULT_HEADLINE
    ): LessonReviewCard {
        val steps = guide?.steps.orEmpty()
        val title = guide?.title
            ?.let { ReviewText.takeCodePoints(ReviewText.clean(it), ReviewText.MAX_TITLE_CODE_POINTS) }
            ?.ifBlank { FALLBACK_TITLE }
            ?: FALLBACK_TITLE

        val statByStep = stats.associateBy { it.stepId }

        val candidates = steps.mapIndexedNotNull { index, step ->
            val text = summaryOf(step) ?: return@mapIndexedNotNull null
            val stat = statByStep[step.id]
            val pressure = if (stat == null) 0 else
                stat.hintCount.coerceAtLeast(0) * 2 +
                    stat.errorCount.coerceAtLeast(0) +
                    if (stat.independent == false) 1 else 0
            IndexedCandidate(index, text, pressure)
        }

        val selected = select(candidates, steps.size, hasStats = statByStep.isNotEmpty())
        val lines = selected.map { it.text }.toMutableList()

        for (padding in library.pools.reviewPadding) {
            if (lines.size >= LessonReviewCard.REVIEW_LINE_COUNT) break
            val text = ReviewText.shortLine(padding) ?: continue
            if (lines.none { it == text }) lines.add(text)
        }
        // 理论上补齐池有 4 条不会走到这里，保留最后一道非空保证。
        while (lines.size < LessonReviewCard.REVIEW_LINE_COUNT) {
            lines.add(FALLBACK_LINE)
        }

        return LessonReviewCard(
            title = title,
            headline = headline.ifBlank { DEFAULT_HEADLINE },
            lines = lines.take(LessonReviewCard.REVIEW_LINE_COUNT)
        )
    }

    private fun select(
        candidates: List<IndexedCandidate>,
        stepCount: Int,
        hasStats: Boolean
    ): List<IndexedCandidate> {
        if (candidates.isEmpty()) return emptyList()
        val byIndex = candidates.associateBy { it.index }
        val chosen = LinkedHashMap<Int, IndexedCandidate>()
        val usedTexts = HashSet<String>()

        fun add(candidate: IndexedCandidate?) {
            if (candidate == null || chosen.size >= LessonReviewCard.REVIEW_LINE_COUNT) return
            if (!usedTexts.add(candidate.text)) return
            chosen.putIfAbsent(candidate.index, candidate)
        }

        if (!hasStats) {
            add(byIndex[0])
            add(byIndex[stepCount / 2])
            add(byIndex[stepCount - 1])
        } else {
            // 先保证首尾覆盖，再优先薄弱步，最后按步序补。
            add(byIndex[0])
            add(byIndex[stepCount - 1])
            candidates.sortedWith(
                compareByDescending<IndexedCandidate> { it.pressure }.thenBy { it.index }
            ).forEach { add(it) }
        }
        candidates.sortedBy { it.index }.forEach { add(it) }
        return chosen.values.take(LessonReviewCard.REVIEW_LINE_COUNT)
    }

    private fun summaryOf(step: UsageGuideStep): String? {
        ReviewText.shortLine(step.hintShort)?.let { return it }
        ReviewText.shortLine(step.hintFull)?.let { return it }
        actionLabel(step.action?.type)?.let { return it }
        return ReviewText.shortLine(library.pools.fallbackShort)
    }

    private fun actionLabel(type: ActionType?): String? = when (type) {
        ActionType.TAP -> "点一下目标"
        ActionType.LONG_PRESS -> "长按目标"
        ActionType.DRAG -> "拖动到目标"
        ActionType.SWIPE -> "滑动屏幕"
        ActionType.VOLUME_UP -> "按音量加键"
        ActionType.TOGGLE -> "点一下开关"
        ActionType.INPUT_SELF -> "自己输入内容"
        null -> null
    }

    companion object {
        const val DEFAULT_HEADLINE = "三步复习"
        const val FALLBACK_TITLE = "复习卡"
        const val FALLBACK_LINE = "再跟着做一遍"
    }
}

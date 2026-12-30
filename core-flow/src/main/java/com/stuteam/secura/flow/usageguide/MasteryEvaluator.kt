package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import kotlin.math.roundToInt

/**
 * 单步练习统计（C-21 掌握度输入）。
 *
 * 由 A-21 会话编排 / C-23 学习漏斗在一步完成时累计后传入；core-flow 不自己持久化。
 *
 * @property stepId 与 [UsageGuide.steps] 的 id 对齐
 * @property completed 该步是否完成（未完成的最后一步不计入独立完成率）
 * @property hintCount 本步揭示提示的次数（L2/L1 帮助、重播、纠正提示均计入，具体口径由 A-21 定）
 * @property errorCount 本步错误/点错停留次数（与 LessonEngine 按 stepId 累计口径一致）
 * @property independent 是否独立完成；null 时按 `hintCount == 0` 推断。
 *   若 A-21 能区分撤架档位，可显式传“未使用任何帮助（L3 且无提示）”。
 */
data class StepPracticeStat(
    val stepId: String,
    val completed: Boolean = true,
    val hintCount: Int = 0,
    val errorCount: Int = 0,
    val independent: Boolean? = null,
    /** C-23 本步被要求重试的次数（用户点“再试一次”/回退重讲），不影响掌握度评分。 */
    val retryCount: Int = 0,
    /** C-23 本步累计停留耗时（毫秒，含重试与等待），不影响掌握度评分。 */
    val dwellMs: Long = 0L
)

enum class MasteryLevel(val label: String) {
    /** 没有任何练习统计（如刚进入、A-21 尚未回传统计），只生成复习卡，不打分数 */
    UNKNOWN("暂无练习数据"),
    MASTERED("熟练了"),
    BASIC("基本掌握"),
    NEEDS_PRACTICE("再练一遍")
}

/**
 * 一次完整练习的掌握度报告。
 *
 * @property score 0..100；无有效统计时为 null
 * @property independentRatio 独立完成步数 / 已完成步数；无完成步时为 null
 * @property weakestStepIds 薄弱步（提示+错误压力最高），供 A 高亮或复习卡选步，最多 3 个
 * @property reviewCard 恰好 3 条的复习卡内容
 */
data class MasteryReport(
    val guideId: String?,
    val guideTitle: String?,
    val totalSteps: Int,
    val completedSteps: Int,
    val independentSteps: Int,
    val totalHints: Int,
    val totalErrors: Int,
    val independentRatio: Double?,
    val score: Int?,
    val level: MasteryLevel,
    val weakestStepIds: List<String>,
    val reviewCard: LessonReviewCard
)

/**
 * 掌握度评估器（纯 Kotlin，可单测）。
 *
 * 评分透明可解释，只使用计数，不使用任何页面文本或聊天内容：
 * - 独立完成率占 60%；
 * - 提示压力占 25%（每步预算 [HINT_BUDGET] 次提示，超出按 1 封顶）；
 * - 错误压力占 15%（每步预算 [ERROR_BUDGET] 次错误，超出按 1 封顶）。
 *
 * 等级：分数 ≥ [MASTERED_SCORE] 且独立完成率 ≥ [MASTERED_INDEPENDENT_RATIO] 为熟练；
 * ≥ [BASIC_SCORE] 为基本掌握；其余为需要再练；无统计为 UNKNOWN。
 */
class MasteryEvaluator(
    private val cardGenerator: ReviewCardGenerator = ReviewCardGenerator()
) {
    fun evaluate(guide: UsageGuide?, stats: List<StepPracticeStat>): MasteryReport {
        val steps = guide?.steps.orEmpty()
        val stepIds = steps.map { it.id }.toSet()
        val byId = stats.filter { it.stepId in stepIds }.associateBy { it.stepId }
        // 按引导步骤顺序对齐，忽略未知 stepId。
        val matched = steps.mapNotNull { byId[it.id] }

        if (guide == null || steps.isEmpty() || matched.isEmpty()) {
            return MasteryReport(
                guideId = guide?.id,
                guideTitle = guide?.title,
                totalSteps = steps.size,
                completedSteps = 0,
                independentSteps = 0,
                totalHints = 0,
                totalErrors = 0,
                independentRatio = null,
                score = null,
                level = MasteryLevel.UNKNOWN,
                weakestStepIds = emptyList(),
                reviewCard = cardGenerator.generate(guide, emptyList(), MasteryLevel.UNKNOWN.label)
            )
        }

        val completed = matched.filter { it.completed }
        val completedCount = completed.size
        val independentCount = completed.count { it.isIndependent() }
        val totalHints = completed.sumOf { it.hintCount.coerceAtLeast(0) }
        val totalErrors = completed.sumOf { it.errorCount.coerceAtLeast(0) }

        val ratio = if (completedCount > 0) independentCount.toDouble() / completedCount else null
        val hintPressure = if (completedCount > 0) {
            (totalHints.toDouble() / (completedCount * HINT_BUDGET)).coerceIn(0.0, 1.0)
        } else 0.0
        val errorPressure = if (completedCount > 0) {
            (totalErrors.toDouble() / (completedCount * ERROR_BUDGET)).coerceIn(0.0, 1.0)
        } else 0.0

        val score = if (completedCount == 0 || ratio == null) null else {
            val raw = 100.0 * (
                INDEPENDENT_WEIGHT * ratio +
                    HINT_WEIGHT * (1.0 - hintPressure) +
                    ERROR_WEIGHT * (1.0 - errorPressure)
                )
            raw.roundToInt().coerceIn(0, 100)
        }

        val level = when {
            score == null || ratio == null -> MasteryLevel.UNKNOWN
            score >= MASTERED_SCORE && ratio >= MASTERED_INDEPENDENT_RATIO -> MasteryLevel.MASTERED
            score >= BASIC_SCORE -> MasteryLevel.BASIC
            else -> MasteryLevel.NEEDS_PRACTICE
        }

        val weakest = completed
            .filter {
                it.hintCount.coerceAtLeast(0) * 2 + it.errorCount.coerceAtLeast(0) > 0
            }
            .sortedWith(
                compareByDescending<StepPracticeStat> {
                    it.hintCount.coerceAtLeast(0) * 2 + it.errorCount.coerceAtLeast(0)
                }.thenBy { it.stepId }
            )
            .take(WEAKEST_LIMIT)
            .map { it.stepId }

        val card = cardGenerator.generate(guide, matched, level.label)

        return MasteryReport(
            guideId = guide.id,
            guideTitle = guide.title,
            totalSteps = steps.size,
            completedSteps = completedCount,
            independentSteps = independentCount,
            totalHints = totalHints,
            totalErrors = totalErrors,
            independentRatio = ratio,
            score = score,
            level = level,
            weakestStepIds = weakest,
            reviewCard = card
        )
    }

    private fun StepPracticeStat.isIndependent(): Boolean =
        independent ?: (hintCount <= 0)

    companion object {
        const val HINT_BUDGET = 2
        const val ERROR_BUDGET = 2
        const val WEAKEST_LIMIT = 3

        const val INDEPENDENT_WEIGHT = 0.60
        const val HINT_WEIGHT = 0.25
        const val ERROR_WEIGHT = 0.15

        const val MASTERED_SCORE = 85
        const val MASTERED_INDEPENDENT_RATIO = 0.8
        const val BASIC_SCORE = 60
    }
}

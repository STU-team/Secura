package com.stuteam.secura.flow.learning

import com.stuteam.secura.flow.usageguide.StepPracticeStat

/** 一次引导会话的结束原因（漏斗“完成/退出/安全停止/中断”口径）。 */
enum class FunnelEndReason(val label: String) {
    /** 走完最后一步进入复习页（REVIEW）。 */
    COMPLETED("完成"),

    /** 用户主动退出（EXITED/IDLE）。 */
    EXITED("主动退出"),

    /** 触发 HIGH 风险或 HALF 安全截断，进入 SAFETY_STOPPED。 */
    SAFETY_STOPPED("安全停止"),

    /** 会话被外部中断（服务销毁、页面关闭、Policy.stop），未走到明确终态。 */
    INTERRUPTED("中断")
}

/**
 * 单步漏斗统计。
 *
 * 只含步骤 ID 与数值：耗时、重试、提示、错误；不保存页面文本或用户输入。
 */
data class StepFunnelStat(
    val stepId: String,
    /** 本步累计停留毫秒（含重试与等待，换步后停止累计）。 */
    val dwellMs: Long,
    val retryCount: Int,
    val hintCount: Int,
    val errorCount: Int,
    /** 该步是否正常完成；会话中途退出/安全停止时当前步为 false。 */
    val completed: Boolean
)

/**
 * 一次引导会话的脱敏学习漏斗记录。
 *
 * @property guideId 经过 [FunnelPrivacy.sanitizeId] 白名单处理的引导 ID
 * @property startedAtMs / [endedAtMs] 本机时间戳（仅用于耗时与排序，不含个人信息）
 * @property totalDurationMs 会话总时长
 * @property stepStats 按步骤顺序的统计；未进入的步骤不出现
 */
data class GuideFunnelRecord(
    val guideId: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val endReason: FunnelEndReason,
    val totalDurationMs: Long,
    val stepStats: List<StepFunnelStat>
) {
    val completedStepCount: Int get() = stepStats.count { it.completed }
    val retryCount: Int get() = stepStats.sumOf { it.retryCount }
    val hintCount: Int get() = stepStats.sumOf { it.hintCount }
    val errorCount: Int get() = stepStats.sumOf { it.errorCount }

    /** 转换为 C-21 掌握度评估输入；independent 留空，由 MasteryEvaluator 按提示次数推断。 */
    fun toPracticeStats(): List<StepPracticeStat> = stepStats.map {
        StepPracticeStat(
            stepId = it.stepId,
            completed = it.completed,
            hintCount = it.hintCount,
            errorCount = it.errorCount,
            independent = null,
            retryCount = it.retryCount,
            dwellMs = it.dwellMs
        )
    }
}

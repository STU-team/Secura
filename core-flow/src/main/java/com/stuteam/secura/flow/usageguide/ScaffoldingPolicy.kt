package com.stuteam.secura.flow.usageguide

/**
 * 撤架级别（C-17 三阶段撤架）。
 *
 * 辅助强度：[L1] 最强（带着做）→ [L2] 中等（少提示）→ [L3] 最弱（自己试），
 * 独立性逐级提高。注意产品术语里的“降低难度/降级”是指**增强辅助**，
 * 即级别数值减小（L3 → L2 → L1），与“撤架升级”（L1 → L2 → L3）方向相反。
 */
enum class ScaffoldLevel { L1, L2, L3 }

/**
 * 提示深度模式，A-21 据此决定渲染与播报，策略本身不持有具体话术（C-21 资源化）。
 */
enum class HintMode {
    /** 只给任务目标（如“把字调大一级”），不画目标框、不播完整语音：L3 初始态 */
    TASK_GOAL,

    /** 仅显示一句短文字，不画高亮、不播完整讲解：L2 延迟期（前 8 秒） */
    SHORT_TEXT,

    /** 高亮目标 + 手势动画（仅 L1）+ 完整语音：L1，或 L2 揭示/失败后立即帮助 */
    FULL_GUIDANCE
}

/** 级别或提示模式发生变化的原因，供 A-21 埋点与 C-21 学习统计。 */
enum class ScaffoldChangeReason {
    INITIAL_RECOMMEND,
    USER_SELECTED,
    MANUAL_LOWER,
    STEP_CHANGED,
    L2_IDLE_REVEAL,
    L3_ERROR_LIMIT,
    L3_TIMEOUT,
    L3_IDLE_GRACE
}

/**
 * 撤架阈值配置（纯数据，便于真机调参；不持久化，A-23 只保存用户选择的级别与进度）。
 *
 * @property l2DelayMs L2 进入后，连续 [l2DelayMs] 没有正确操作才揭示高亮与语音（分工：8 秒）。
 * @property l3IdleGraceMs L3 无正确操作宽限；与 A-21 `UsageGuideSession` 临时实现的 25 秒对齐，
 *   真机验收后可调整。它与步骤 `timeoutMs`（页面/步骤判定超时）不是同一计时源。
 * @property l3ErrorLimit L3 下连续错误多少次后自动增强辅助到 L2（分工：2 次）。
 * @property completionsForL2 累计完成该课多少次后推荐 L2（分工：1 次）。
 * @property completionsForL3 累计完成该课多少次后推荐 L3（分工：2 次）。
 */
data class ScaffoldingConfig(
    val l2DelayMs: Long = 8_000L,
    val l3IdleGraceMs: Long = 25_000L,
    val l3ErrorLimit: Int = 2,
    val completionsForL2: Int = 1,
    val completionsForL3: Int = 2
)

/**
 * 一次撤架决策（不可变快照）。A-21 用它渲染高亮/动画/文案与播报，A-23 用 [level] 保存偏好。
 *
 * @property highlightVisible 是否显示目标高亮框
 * @property gestureAnimationVisible 是否播放手势示范动画（仅 L1 完整引导）
 * @property speakFullHint 是否播报完整讲解（FULL_GUIDANCE 时为 true；短句是否播报由 A-21 决定）
 * @property shieldSuggested 建议开启洞外防误触（仅 L1；最终以步骤 `overlayTouchMode` 与用户设置为准，A 可覆盖）
 * @property autoChanged 本次事件是否触发了级别或提示模式变化（纯读取的 [ScaffoldingSession.decision] 恒为 false）
 * @property changeReason 变化原因；无变化为 null
 * @property canLowerDifficulty 会话内是否还能手动增强辅助（L1 已最强，为 false）
 * @property idleMs 距上次正确操作（或进入本步）的毫秒数
 * @property errorCount 当前步连续错误数
 */
data class ScaffoldingDecision(
    val level: ScaffoldLevel,
    val hintMode: HintMode,
    val highlightVisible: Boolean,
    val gestureAnimationVisible: Boolean,
    val speakFullHint: Boolean,
    val shieldSuggested: Boolean,
    val autoChanged: Boolean,
    val changeReason: ScaffoldChangeReason?,
    val canLowerDifficulty: Boolean,
    val idleMs: Long,
    val errorCount: Int
)

/**
 * 无状态撤架规则（C-17）。时间与持久化都由外部负责：本对象不使用 Android 存储，
 * 也不持有计时，A-23 保存的用户偏好通过参数传入、推荐结果通过返回值交回 A-23。
 */
object ScaffoldingPolicy {

    /**
     * 推荐下次进入课程的起始级别：
     * 用户在准备页显式选择（A-23 偏好）最优先；否则按累计完成次数
     * 0 次→L1、1 次→L2、2 次及以上→L3。
     */
    fun recommendInitialLevel(
        completedLessonCount: Int,
        userPreferred: ScaffoldLevel? = null,
        config: ScaffoldingConfig = ScaffoldingConfig()
    ): ScaffoldLevel {
        userPreferred?.let { return it }
        return when {
            completedLessonCount >= config.completionsForL3 -> ScaffoldLevel.L3
            completedLessonCount >= config.completionsForL2 -> ScaffoldLevel.L2
            else -> ScaffoldLevel.L1
        }
    }

    /** 手动“降低难度”=增强辅助：L3→L2、L2→L1，L1 保持不变。 */
    fun lowerDifficulty(level: ScaffoldLevel): ScaffoldLevel = when (level) {
        ScaffoldLevel.L3 -> ScaffoldLevel.L2
        ScaffoldLevel.L2 -> ScaffoldLevel.L1
        ScaffoldLevel.L1 -> ScaffoldLevel.L1
    }

    /**
     * 推导提示深度。
     * @param hintRevealed L2 延迟期结束后是否已揭示完整提示
     * @param forcedHelp 是否因失败/手动请求而立即需要完整帮助（L3 降 L2、手动降低时为 true）
     */
    fun hintModeFor(
        level: ScaffoldLevel,
        hintRevealed: Boolean,
        forcedHelp: Boolean
    ): HintMode = when {
        level == ScaffoldLevel.L1 -> HintMode.FULL_GUIDANCE
        forcedHelp -> HintMode.FULL_GUIDANCE
        level == ScaffoldLevel.L2 ->
            if (hintRevealed) HintMode.FULL_GUIDANCE else HintMode.SHORT_TEXT
        else -> HintMode.TASK_GOAL
    }
}

/**
 * 有状态的撤架会话（C-17）：按步骤跟踪级别、无正确操作时长、错误数与提示揭示状态。
 *
 * 纯 Kotlin、时间由 A-21 以 `nowMs`（如 SystemClock.uptimeMillis）注入，不依赖 Handler/Android，
 * 因此可直接 JVM 单测；A-21 定时调用 [tick]，并在 C-16 裁决为错误类停留时调用 [reportWrong]。
 *
 * 跨步骤级别保持不变（L3 失败降到 L2 后，下一步仍从 L2 开始），但每步的计时、错误数、
 * 揭示标志与“失败立即帮助”标志在 [startStep] 时重置。
 */
class ScaffoldingSession(
    initialLevel: ScaffoldLevel,
    private val config: ScaffoldingConfig = ScaffoldingConfig()
) {
    var level: ScaffoldLevel = initialLevel
        private set

    private var started = false
    private var stepEnteredAtMs = 0L
    private var lastCorrectAtMs = 0L
    private var errorCount = 0
    private var hintRevealed = false
    private var forcedHelp = false

    /** 进入一个新步骤：重置本步计时/错误/揭示，级别沿用上一步。 */
    fun startStep(nowMs: Long): ScaffoldingDecision {
        started = true
        stepEnteredAtMs = nowMs
        lastCorrectAtMs = nowMs
        errorCount = 0
        hintRevealed = false
        forcedHelp = false
        return build(nowMs, changed = true, reason = ScaffoldChangeReason.STEP_CHANGED)
    }

    /** 用户做出正确操作（C-16 判定完成前的正确手势）：重置“无正确操作”计时基准。 */
    fun markCorrect(nowMs: Long): ScaffoldingDecision {
        if (started) lastCorrectAtMs = nowMs
        return build(nowMs, changed = false, reason = null)
    }

    /**
     * 上报一次错误操作（洞外误触、点偏、长按不足、方向反等，由 A-21 在 C-16 STAY_HINT 时调用）。
     * L3 下累计达到 [ScaffoldingConfig.l3ErrorLimit] 次后自动增强辅助到 L2，并立即给完整帮助。
     */
    fun reportWrong(nowMs: Long): ScaffoldingDecision {
        if (!started) return build(nowMs, changed = false, reason = null)
        errorCount += 1
        if (level == ScaffoldLevel.L3 && errorCount >= config.l3ErrorLimit) {
            return downgradeToL2(nowMs, ScaffoldChangeReason.L3_ERROR_LIMIT)
        }
        return build(nowMs, changed = false, reason = null)
    }

    /**
     * 用户操作超时（由 A-21 确认是“用户迟迟未操作/未完成”后调用；
     * 不要把 B 的页面加载超时直接等同于用户超时，页面走丢由 C-18 处理）。
     * L3 超时自动降到 L2；L2 超时立即揭示完整提示；L1 已为最强辅助，无需变化。
     */
    fun onTimeout(nowMs: Long): ScaffoldingDecision {
        if (!started) return build(nowMs, changed = false, reason = null)
        return when (level) {
            ScaffoldLevel.L3 -> downgradeToL2(nowMs, ScaffoldChangeReason.L3_TIMEOUT)
            ScaffoldLevel.L2 -> {
                if (!hintRevealed) {
                    hintRevealed = true
                    build(nowMs, changed = true, reason = ScaffoldChangeReason.L2_IDLE_REVEAL)
                } else {
                    build(nowMs, changed = false, reason = null)
                }
            }
            ScaffoldLevel.L1 -> build(nowMs, changed = false, reason = null)
        }
    }

    /**
     * 定时推进（A-21 建议每秒或每 500ms 调用一次）：
     * - L2 满 [ScaffoldingConfig.l2DelayMs] 无正确操作 → 揭示高亮与语音；
     * - L3 满 [ScaffoldingConfig.l3IdleGraceMs] 无正确操作 → 自动降到 L2 并立即帮助。
     */
    fun tick(nowMs: Long): ScaffoldingDecision {
        if (!started) return build(nowMs, changed = false, reason = null)
        val idle = idleMs(nowMs)
        if (level == ScaffoldLevel.L2 && !hintRevealed && !forcedHelp && idle >= config.l2DelayMs) {
            hintRevealed = true
            return build(nowMs, changed = true, reason = ScaffoldChangeReason.L2_IDLE_REVEAL)
        }
        if (level == ScaffoldLevel.L3 && idle >= config.l3IdleGraceMs) {
            return downgradeToL2(nowMs, ScaffoldChangeReason.L3_IDLE_GRACE)
        }
        return build(nowMs, changed = false, reason = null)
    }

    /** 会话内手动“降低难度”（长辈点“慢一点/再教我一次”）：增强辅助并立即给完整帮助。 */
    fun manualLower(nowMs: Long): ScaffoldingDecision {
        val next = ScaffoldingPolicy.lowerDifficulty(level)
        if (next == level) return build(nowMs, changed = false, reason = null)
        level = next
        hintRevealed = true
        forcedHelp = true
        return build(nowMs, changed = true, reason = ScaffoldChangeReason.MANUAL_LOWER)
    }

    /**
     * 准备页三按钮或 A-23 设置直接选择级别（用户显式选择，任意级别）。
     * 以新级别重新开始当前步：L2 重新走 8 秒延迟，L3 先给任务目标。
     */
    fun selectLevel(level: ScaffoldLevel, nowMs: Long): ScaffoldingDecision {
        this.level = level
        hintRevealed = false
        forcedHelp = false
        errorCount = 0
        if (started) {
            stepEnteredAtMs = nowMs
            lastCorrectAtMs = nowMs
        }
        return build(nowMs, changed = true, reason = ScaffoldChangeReason.USER_SELECTED)
    }

    /** 纯读取当前决策，不产生变化（autoChanged 恒为 false）。 */
    fun decision(nowMs: Long): ScaffoldingDecision =
        build(nowMs, changed = false, reason = null)

    /** 退出引导时复位到指定起始级别（默认 L1），清空本步状态。 */
    fun reset(level: ScaffoldLevel = ScaffoldLevel.L1) {
        this.level = level
        started = false
        stepEnteredAtMs = 0L
        lastCorrectAtMs = 0L
        errorCount = 0
        hintRevealed = false
        forcedHelp = false
    }

    private fun downgradeToL2(nowMs: Long, reason: ScaffoldChangeReason): ScaffoldingDecision {
        level = ScaffoldLevel.L2
        hintRevealed = true
        // 因失败/超时进入 L2：立即给完整帮助，不再让长辈在无框状态下继续等 8 秒。
        forcedHelp = true
        return build(nowMs, changed = true, reason = reason)
    }

    private fun idleMs(nowMs: Long): Long =
        if (!started) 0L else (nowMs - lastCorrectAtMs).coerceAtLeast(0L)

    private fun build(
        nowMs: Long,
        changed: Boolean,
        reason: ScaffoldChangeReason?
    ): ScaffoldingDecision {
        val mode = ScaffoldingPolicy.hintModeFor(level, hintRevealed, forcedHelp)
        val full = mode == HintMode.FULL_GUIDANCE
        return ScaffoldingDecision(
            level = level,
            hintMode = mode,
            highlightVisible = full,
            gestureAnimationVisible = level == ScaffoldLevel.L1 && full,
            speakFullHint = full,
            shieldSuggested = level == ScaffoldLevel.L1,
            autoChanged = changed,
            changeReason = reason,
            canLowerDifficulty = level != ScaffoldLevel.L1,
            idleMs = idleMs(nowMs),
            errorCount = errorCount
        )
    }
}

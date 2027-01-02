package com.stuteam.secura.flow.usageguide

/**
 * 引导会话状态机 2.0 的状态（C-15）。
 *
 * 与旧护航流程 [com.stuteam.secura.flow.GuideState] 并存：旧机服务广告/风险护航，
 * 本机服务「一项 UsageGuide 的分步跟练」。
 *
 * - [IDLE]：未加载引导，或退出清理后的初始态
 * - [READY]：已加载引导，课前准备完成，等待用户点开始
 * - [EXPLAINING]：正在讲解当前步骤（完整示范句 + 动画）
 * - [WAITING_ACTION]：讲解结束，等待用户操作与页面成功条件
 * - [CORRECTING]：纠错停留（点错、方向反、洞外误触、长按过短），仍在当前步
 * - [PAUSED]：中途暂停，保留暂停前状态，可恢复
 * - [SAFETY_STOPPED]：命中 HIGH 风险或 HALF 安全截断；只允许退出，禁止继续推进
 * - [REVIEW]：全部步骤完成，进入三步复习卡（复习卡内容由 C-21 生成）
 * - [EXITED]：退出瞬态，发出回调后立即清理回 [IDLE]
 */
enum class LessonState {
    IDLE,
    READY,
    EXPLAINING,
    WAITING_ACTION,
    CORRECTING,
    PAUSED,
    SAFETY_STOPPED,
    REVIEW,
    EXITED;

    /**
     * 合法迁移表。风险态 [SAFETY_STOPPED] 是硬锁：只能退出到 [EXITED]/[IDLE]，
     * 不能回到讲解或等待，保证风险抢占后不会继续下发下一步操作指令。
     */
    fun canTransitionTo(target: LessonState): Boolean {
        if (this == target) return false
        return when (this) {
            IDLE -> target == READY
            READY -> target == EXPLAINING || target == IDLE || target == EXITED
            EXPLAINING -> target in setOf(
                WAITING_ACTION, CORRECTING, PAUSED, SAFETY_STOPPED, EXITED
            )
            WAITING_ACTION -> target in setOf(
                EXPLAINING, CORRECTING, PAUSED, SAFETY_STOPPED, REVIEW, EXITED
            )
            CORRECTING -> target in setOf(
                EXPLAINING, WAITING_ACTION, PAUSED, SAFETY_STOPPED, REVIEW, EXITED
            )
            PAUSED -> target in setOf(
                EXPLAINING, WAITING_ACTION, CORRECTING, SAFETY_STOPPED, EXITED
            )
            SAFETY_STOPPED -> target == EXITED || target == IDLE
            REVIEW -> target == EXPLAINING || target == EXITED || target == IDLE
            EXITED -> target == IDLE
        }
    }
}

/**
 * 状态迁移被拒绝的原因，不把异常抛到 UI 层。
 */
sealed interface LessonTransitionFailure {
    /** 当前状态不允许迁移到目标状态 */
    data class IllegalTransition(
        val from: LessonState,
        val target: LessonState
    ) : LessonTransitionFailure

    /** 尚未加载引导 */
    object NoGuideLoaded : LessonTransitionFailure

    /** 当前没有可操作的步骤（如 IDLE/REVIEW/SAFETY_STOPPED） */
    object NoCurrentStep : LessonTransitionFailure

    /** 已经是第一步，不能再回退 */
    object AlreadyFirstStep : LessonTransitionFailure

    /** 风险安全锁生效中，禁止推进/回退/重试，只能退出 */
    object SafetyLocked : LessonTransitionFailure

    /** 引导已结束（REVIEW），不能再推进步骤 */
    object LessonFinished : LessonTransitionFailure
}

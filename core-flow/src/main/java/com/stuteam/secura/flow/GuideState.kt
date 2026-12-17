package com.stuteam.secura.flow

/**
 * 引导流程状态。
 *
 * 高风险态 [BLOCKED] 与引导态互斥：进入 BLOCKED 后不播任何下一步提示，
 * 只保留风险说明、退出与求助入口。
 */
enum class GuideState {
    /** 空闲：未唤起护航，无残留步骤与上下文 */
    IDLE,

    /** 引导中：已加载识别结果，正在播报当前步骤 */
    GUIDING,

    /** 等待用户操作：当前步骤已播报，等待用户点击回传判定 */
    WAITING_ACTION,

    /** 高风险拦截：blocked 为 true，停止一切步骤引导 */
    BLOCKED,

    /** 已完成：本次引导流程走完 */
    FINISHED,

    /** 已退出：用户主动退出，待清理后回到 IDLE */
    EXITED;

    /** 当前状态允许迁移到的目标状态；非法迁移由状态机拦截 */
    val allowedTransitions: Set<GuideState>
        get() = when (this) {
            IDLE -> setOf(GUIDING, BLOCKED, EXITED)
            GUIDING -> setOf(WAITING_ACTION, BLOCKED, FINISHED, EXITED)
            WAITING_ACTION -> setOf(GUIDING, BLOCKED, FINISHED, EXITED)
            BLOCKED -> setOf(EXITED, IDLE)
            FINISHED -> setOf(IDLE, EXITED)
            EXITED -> setOf(IDLE)
        }

    fun canTransitionTo(target: GuideState): Boolean = target in allowedTransitions
}

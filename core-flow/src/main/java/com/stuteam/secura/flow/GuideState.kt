package com.stuteam.secura.flow

/** 引导流程状态，高风险态与引导态互斥 */
enum class GuideState {
    IDLE,
    GUIDING,
    WAITING_ACTION,
    BLOCKED,
    FINISHED,
    EXITED
}

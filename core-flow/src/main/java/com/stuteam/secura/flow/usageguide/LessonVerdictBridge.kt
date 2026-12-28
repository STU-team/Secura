package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome

/**
 * C-16 裁决结果到 C-15 [LessonEngine] 状态迁移的桥接（纯 Kotlin）。
 *
 * A-21 会话编排的调用顺序：
 * 1. A 把 [com.stuteam.secura.access.UserActionSignal] 映射为 [CoreActionSignal]，
 *    连同 B-19 的 [StepOutcome]、目标矩形交给 [LessonStepCompletionEvaluator.adjudicate]；
 * 2. 把得到的 [StepVerdict] 交给 [apply] 驱动引擎；
 * 3. 订阅引擎 [LessonViewState] 渲染悬浮层与文案，C-22 订阅安全态做风险语音。
 *
 * 计数不重复：B-19 已给出 WRONG_DIRECTION / ALREADY_AT_TARGET 时走 [LessonEngine.onOutcome]
 * （引擎内部处理计数或不计数）；其余动作级纠正（洞外、长按、手势不符、页面无变化、点偏）
 * 走 [LessonEngine.reportWrongTouch]。
 */
object LessonVerdictBridge {

    fun apply(engine: LessonEngine, verdict: StepVerdict): LessonResult {
        if (engine.state == LessonState.SAFETY_STOPPED) {
            return LessonResult.Rejected(LessonTransitionFailure.SafetyLocked)
        }
        return when (verdict.action) {
            VerdictAction.ADVANCE ->
                engine.onOutcome(StepOutcome.COMPLETED)

            VerdictAction.RISK_BLOCK -> when (verdict.reason) {
                VerdictReason.STOP_BEFORE_CONFIRM ->
                    engine.onOutcome(StepOutcome.STOP_BEFORE_CONFIRM)

                VerdictReason.PASSWORD_GUARD ->
                    engine.blockWithReason(verdict.message, LessonEngine.DEFAULT_SAFETY_CHECKLIST)

                else ->
                    engine.blockWithReason(verdict.message)
            }

            VerdictAction.STAY_HINT -> when (verdict.reason) {
                VerdictReason.WRONG_DIRECTION ->
                    engine.onOutcome(StepOutcome.WRONG_DIRECTION)

                VerdictReason.ALREADY_AT_TARGET ->
                    engine.onOutcome(StepOutcome.ALREADY_AT_TARGET)

                else ->
                    engine.reportWrongTouch(verdict.message ?: "再试一次")
            }

            VerdictAction.WAIT ->
                LessonResult.Stayed(engine.state)
        }
    }
}

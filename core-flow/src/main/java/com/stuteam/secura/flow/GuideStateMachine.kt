package com.stuteam.secura.flow

import com.stuteam.secura.recognize.GuideStep
import com.stuteam.secura.recognize.RecognitionResult

/**
 * 状态迁移失败的原因，便于上层（A/C-2）做提示与兜底话术，不把异常抛到 UI 层。
 */
sealed interface TransitionFailure {
    /** 当前状态不允许迁移到目标状态 */
    data class IllegalTransition(
        val from: GuideState,
        val target: GuideState
    ) : TransitionFailure

    /** 当前没有可推进的步骤 */
    object NoStepsAvailable : TransitionFailure

    /** 步骤索引已越界 */
    object StepOutOfRange : TransitionFailure
}

/**
 * 状态机对外暴露的一次状态变更，供 A 渲染引导层与 C-3 语音播报订阅。
 */
data class StateChange(
    val previous: GuideState,
    val current: GuideState,
    /** 当前步骤；无步骤时为 null（如 BLOCKED / IDLE / FINISHED） */
    val step: GuideStep?
)

/**
 * 引导状态机（C-1 骨架）。
 *
 * 职责：
 * - 维护 [GuideState] 与当前步骤索引，按 steps 顺序稳定推进；
 * - 拦截非法迁移，不静默吞掉；
 * - 高风险（blocked）与引导互斥；
 * - [exit] / [reset] 清空步骤与索引，回到 [GuideState.IDLE]，无残留。
 *
 * 边界：状态机只负责流程流转，不碰 TTS、不碰悬浮层 UI；
 * 点击是否算完成由 C-2 判定后回传，语音播报由 C-3 订阅状态变更。
 */
class GuideStateMachine(
    private val listener: (StateChange) -> Unit = {},
    private val completion: StepCompletionTracker = StepCompletionTracker()
) {
    /** 当前状态，初始为空闲 */
    var state: GuideState = GuideState.IDLE
        private set

    /** 当前引导步骤；blocked / 空闲 / 完成态下为空 */
    var currentStep: GuideStep? = null
        private set

    /** 本次引导加载的全部步骤 */
    private var steps: List<GuideStep> = emptyList()

    /** 当前步骤在 [steps] 中的下标；-1 表示尚未定位到步骤 */
    private var stepIndex: Int = -1

    /** 最近一次识别结果，供退出清理与 C-5 风险分支读取 */
    var lastResult: RecognitionResult? = null
        private set

    /** 当前步骤连续失败次数（C-2），由点击回传更新 */
    val failures: Int get() = completion.failures

    /** 当前步是否已触发兜底话术（C-2） */
    val fallbackTriggered: Boolean get() = completion.shouldFallback()

    /**
     * 唤起护航并加载识别结果。
     * blocked=true 时直接进入 [GuideState.BLOCKED]，不进入步骤引导。
     */
    fun start(result: RecognitionResult): TransitionFailure? {
        lastResult = result
        steps = result.steps
        stepIndex = -1

        return if (result.blocked) {
            transitionTo(GuideState.BLOCKED)
        } else if (steps.isNotEmpty()) {
            transitionTo(GuideState.GUIDING)
        } else {
            // 无步骤且未拦截：走完成态，避免空转
            transitionTo(GuideState.FINISHED)
        }
    }

    /**
     * 推进到下一步并播报。返回 false 表示已到末步或无步骤。
     * 推进顺序严格按 [GuideStep.index]，不依赖数组下标。
     */
    fun nextStep(): TransitionFailure? {
        if (state != GuideState.GUIDING && state != GuideState.WAITING_ACTION) {
            return TransitionFailure.IllegalTransition(state, GuideState.GUIDING)
        }
        if (steps.isEmpty()) return TransitionFailure.NoStepsAvailable

        val nextIndex = stepIndex + 1
        if (nextIndex >= steps.size) return TransitionFailure.StepOutOfRange

        stepIndex = nextIndex
        currentStep = steps[stepIndex]
        return transitionTo(GuideState.GUIDING)
    }

    /**
     * 当前步骤播报完成，进入等待用户操作态。
     * 由 C-3 播报结束回调或上层调度调用。
     */
    fun enterWaitingAction(): TransitionFailure? {
        if (state != GuideState.GUIDING) {
            return TransitionFailure.IllegalTransition(state, GuideState.WAITING_ACTION)
        }
        return transitionTo(GuideState.WAITING_ACTION)
    }

    /**
     * 用户点击被判定为当前步骤完成（C-2 判定后回传）。
     * 还有下一步则继续引导，否则结束流程。
     */
    fun markActionDone(): TransitionFailure? {
        if (state != GuideState.WAITING_ACTION) {
            return TransitionFailure.IllegalTransition(state, GuideState.GUIDING)
        }
        return advance()
    }

    /**
     * 回传一次用户点击坐标（C-2）。
     *
     * 点中当前目标：推进下一步或结束；点错/无关区域：停留当前步并累计失败；
     * 无目标矩形：不参与判定。返回本次判定结论，供上层决定是否播兜底话术。
     */
    fun reportTap(tap: TapPoint): StepVerdict {
        val guarding = state == GuideState.GUIDING || state == GuideState.WAITING_ACTION
        val verdict = completion.evaluate(currentStep, tap, guarding)
        when (verdict) {
            is StepVerdict.Completed -> advance()
            is StepVerdict.NoTarget,
            is StepVerdict.Ignored,
            is StepVerdict.Retry,
            StepVerdict.NotGuarding -> Unit
        }
        return verdict
    }

    /** 推进到下一步；已是末步则结束。调用前须处于等待/引导态。 */
    private fun advance(): TransitionFailure? {
        completion.resetForNextStep()
        return if (stepIndex + 1 < steps.size) {
            nextStep()
        } else {
            finish()
        }
    }

    /** 高风险拦截：外部识别结果命中 blocked 时切入，与引导态互斥 */
    fun enterBlocked(result: RecognitionResult): TransitionFailure? {
        lastResult = result
        return transitionTo(GuideState.BLOCKED)
    }

    /** 走完所有步骤，进入完成态 */
    fun finish(): TransitionFailure? {
        return transitionTo(GuideState.FINISHED)
    }

    /** 用户主动退出：先切到 EXITED，再清理回 IDLE，保证无残留 */
    fun exit() {
        if (state != GuideState.EXITED) {
            transitionTo(GuideState.EXITED)
        }
        reset()
    }

    /** 清空步骤、索引与识别结果，回到 IDLE；退出完成态/完成态后调用 */
    fun reset() {
        steps = emptyList()
        stepIndex = -1
        currentStep = null
        lastResult = null
        completion.reset()
        transitionTo(GuideState.IDLE)
    }

    private fun transitionTo(target: GuideState): TransitionFailure? {
        if (!state.canTransitionTo(target)) {
            return TransitionFailure.IllegalTransition(state, target)
        }
        val previous = state
        state = target

        // 进入 BLOCKED / FINISHED / IDLE / EXITED 时，不保留步骤高亮
        if (target == GuideState.BLOCKED ||
            target == GuideState.FINISHED ||
            target == GuideState.IDLE ||
            target == GuideState.EXITED
        ) {
            if (target != GuideState.EXITED) currentStep = null
        }

        listener(StateChange(previous, target, currentStep))
        return null
    }
}

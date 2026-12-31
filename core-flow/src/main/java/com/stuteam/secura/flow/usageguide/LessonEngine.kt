package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.usageguide.model.StepResolution
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome

/**
 * 引导会话状态机 2.0（C-15）。
 *
 * 职责边界：
 * - 持有当前 [UsageGuide]、步骤索引、撤架/纠错所需的错误计数与暂停状态；
 * - 按 B-19 [StepOutcome] 与 A-20 动作信号（经 C-16 裁决后）驱动合法迁移；
 * - 每次状态或数据变化通过 [listener] 发出 [LessonViewState]，由 A 渲染与播报；
 * - 不直接调用 Android View、不做页面匹配（匹配由 B 的 PageStepMatcher 完成，
 *   A 把 [StepResolution] 喂进来），也不直接播放 TTS（C-19 订阅快照）。
 *
 * 风险硬锁：进入 [LessonState.SAFETY_STOPPED] 后只能退出，任何推进/回退/重试都被拒绝，
 * 保证风险抢占后不会继续下发下一步操作指令（C-22 负责语音互斥）。
 *
 * 兼容：本类为新增引擎，旧 [com.stuteam.secura.flow.GuideStateMachine] 保持不变。
 */
class LessonEngine(
    private val safetyScripts: GuideSafetyScriptResolver = GuideSafetyScriptResolver,
    private val listener: (LessonViewState) -> Unit = {}
) {
    var state: LessonState = LessonState.IDLE
        private set

    var guide: UsageGuide? = null
        private set

    var stepIndex: Int = -1
        private set

    var currentStep: UsageGuideStep? = null
        private set

    /** A 最近一次页面匹配结果（目标矩形、动作点、风险标记）；换步后清空 */
    var resolution: StepResolution? = null
        private set

    /** 当前步连续错误次数（点错/方向反/洞外误触），推进或回退时清零 */
    private val errorCounts = mutableMapOf<String, Int>()

    private var pausedFrom: LessonState? = null
    private var safetyChecklist: List<String> = emptyList()
    private var blockReason: String? = null
    private var correction: String? = null

    val currentErrorCount: Int
        get() = currentStep?.let { errorCounts[it.id] ?: 0 } ?: 0

    // ---------------------------------------------------------------------
    // 加载与开始
    // ---------------------------------------------------------------------

    /** 加载一项引导，进入 [LessonState.READY]；仅 IDLE 可加载，避免覆盖进行中的会话。 */
    fun load(guide: UsageGuide): LessonResult {
        if (state != LessonState.IDLE) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.READY))
        }
        this.guide = guide
        this.stepIndex = -1
        this.currentStep = null
        this.resolution = null
        this.errorCounts.clear()
        this.safetyChecklist = emptyList()
        this.blockReason = null
        this.correction = null
        this.pausedFrom = null
        transitionTo(LessonState.READY)
        emit()
        return LessonResult.Stayed(LessonState.READY)
    }

    /** 课前准备完成，开始第一步讲解。 */
    fun start(): LessonResult {
        if (state != LessonState.READY) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.EXPLAINING))
        }
        val steps = guide?.steps.orEmpty()
        if (steps.isEmpty()) return reject(LessonTransitionFailure.NoCurrentStep)

        stepIndex = 0
        bindStep(steps[0])
        errorCounts.remove(steps[0].id)
        transitionTo(LessonState.EXPLAINING)
        emit()
        return LessonResult.Advanced(0)
    }

    /** 讲解播报结束，进入等待用户操作。 */
    fun beginWaiting(): LessonResult {
        if (state != LessonState.EXPLAINING) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.WAITING_ACTION))
        }
        transitionTo(LessonState.WAITING_ACTION)
        emit()
        return LessonResult.Stayed(LessonState.WAITING_ACTION)
    }

    // ---------------------------------------------------------------------
    // 页面匹配与成功判定输入
    // ---------------------------------------------------------------------

    /**
     * 接收 A 每轮页面刷新后 B 产出的 [StepResolution]。
     * 风险标记优先：一旦 [StepResolution.blocked] 为真，立即锁定安全态。
     */
    fun onResolution(r: StepResolution): LessonResult {
        if (state == LessonState.SAFETY_STOPPED) {
            return reject(LessonTransitionFailure.SafetyLocked)
        }
        if (r.blocked) {
            return enterSafety(r.blockReason, emptyList())
        }
        this.resolution = r
        emit()
        return LessonResult.Stayed(state)
    }

    /**
     * 接收 B-19 [StepOutcomeEvaluator] 的判定结果并驱动状态迁移。
     * C-16 的多信号裁决器会在调用本方法前综合动作信号；本方法只做结果到迁移的映射。
     */
    fun onOutcome(outcome: StepOutcome): LessonResult = when (outcome) {
        StepOutcome.COMPLETED -> advanceToNext()
        StepOutcome.WRONG_DIRECTION ->
            recordError("方向反了，按提示再试一次")
        StepOutcome.BLOCKED ->
            enterSafety(resolution?.blockReason, emptyList())
        StepOutcome.STOP_BEFORE_CONFIRM ->
            enterSafety(null, safetyScripts.checklistFor(guide))
        StepOutcome.ALREADY_AT_TARGET -> {
            // 目标已是达成状态（如字体本来就够大）：不增加错误，停留并提示用户确认。
            correction = "这一步已经是目标状态"
            emit()
            LessonResult.Stayed(state)
        }
        StepOutcome.WAITING -> LessonResult.Stayed(state)
    }

    /**
     * C-16 多信号裁决 / C-22 风险播报发现风险时主动安全停止（如密码字段动作、
     * 支付/验证码高危页、洞外高危误触）。进入 [LessonState.SAFETY_STOPPED] 硬锁，
     * 与 [onOutcome] 的 BLOCKED/STOP_BEFORE_CONFIRM 走同一套锁定与清矩形逻辑。
     */
    fun blockWithReason(
        reason: String?,
        checklist: List<String> = emptyList()
    ): LessonResult = enterSafety(reason, checklist)

    /**
     * 记录一次错误操作（洞外误触、点错位置、长按过短等，由 C-16 裁决后调用）。
     * 停留在当前步并进入纠错态，连续错误计数 +1。
     */
    fun reportWrongTouch(reason: String = "点错位置了，跟着绿框再试一次"): LessonResult {
        if (state == LessonState.SAFETY_STOPPED) return reject(LessonTransitionFailure.SafetyLocked)
        if (state != LessonState.EXPLAINING &&
            state != LessonState.WAITING_ACTION &&
            state != LessonState.CORRECTING
        ) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.CORRECTING))
        }
        return recordError(reason)
    }

    /**
     * 用户手动确认当前步完成（自由练习模式、或 ALREADY_AT_TARGET 后由用户点下一步）。
     */
    fun confirmStepDone(): LessonResult {
        if (state == LessonState.SAFETY_STOPPED) return reject(LessonTransitionFailure.SafetyLocked)
        if (state != LessonState.WAITING_ACTION && state != LessonState.CORRECTING) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.WAITING_ACTION))
        }
        return advanceToNext()
    }

    // ---------------------------------------------------------------------
    // 重试、回退、暂停
    // ---------------------------------------------------------------------

    /** 重新讲解当前步；保留连续错误计数，供 C-17 撤架策略判断降级。 */
    fun retryCurrentStep(): LessonResult {
        if (state == LessonState.SAFETY_STOPPED) return reject(LessonTransitionFailure.SafetyLocked)
        if (state != LessonState.EXPLAINING &&
            state != LessonState.WAITING_ACTION &&
            state != LessonState.CORRECTING
        ) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.EXPLAINING))
        }
        if (state != LessonState.EXPLAINING) transitionTo(LessonState.EXPLAINING)
        emit()
        return LessonResult.Stayed(LessonState.EXPLAINING)
    }

    /**
     * 回退到上一步并重新讲解，同时清空**上一步**的连续错误计数（C-15 验收要求）。
     * 第一步不可回退。
     */
    fun goPrevious(): LessonResult {
        if (state == LessonState.SAFETY_STOPPED) return reject(LessonTransitionFailure.SafetyLocked)
        if (state != LessonState.EXPLAINING &&
            state != LessonState.WAITING_ACTION &&
            state != LessonState.CORRECTING
        ) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.EXPLAINING))
        }
        if (stepIndex <= 0) return reject(LessonTransitionFailure.AlreadyFirstStep)

        stepIndex -= 1
        val target = guide?.steps?.getOrNull(stepIndex)
            ?: return reject(LessonTransitionFailure.NoCurrentStep)
        // 回退目标步重新开始：清空它的连续错误计数。
        errorCounts.remove(target.id)
        bindStep(target)
        correction = null
        pausedFrom = null
        transitionTo(LessonState.EXPLAINING)
        emit()
        return LessonResult.Advanced(stepIndex)
    }

    /** 暂停当前引导，记录暂停前状态；暂停期间不接受推进。 */
    fun pause(): LessonResult {
        if (state != LessonState.EXPLAINING &&
            state != LessonState.WAITING_ACTION &&
            state != LessonState.CORRECTING
        ) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.PAUSED))
        }
        pausedFrom = state
        transitionTo(LessonState.PAUSED)
        emit()
        return LessonResult.Stayed(LessonState.PAUSED)
    }

    /** 从暂停恢复到暂停前状态。 */
    fun resume(): LessonResult {
        if (state != LessonState.PAUSED) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.WAITING_ACTION))
        }
        val origin = pausedFrom ?: LessonState.WAITING_ACTION
        pausedFrom = null
        transitionTo(origin)
        emit()
        return LessonResult.Stayed(origin)
    }

    /** 复习页“再练一次”：清空全部错误计数，从第一步重新开始。 */
    fun restartLesson(): LessonResult {
        if (state != LessonState.REVIEW) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.EXPLAINING))
        }
        val steps = guide?.steps.orEmpty()
        if (steps.isEmpty()) return reject(LessonTransitionFailure.NoCurrentStep)

        errorCounts.clear()
        stepIndex = 0
        bindStep(steps[0])
        correction = null
        safetyChecklist = emptyList()
        blockReason = null
        transitionTo(LessonState.EXPLAINING)
        emit()
        return LessonResult.Advanced(0)
    }

    // ---------------------------------------------------------------------
    // 退出与清理
    // ---------------------------------------------------------------------

    /**
     * 用户退出：先发一次 [LessonState.EXITED] 供 A 释放悬浮窗/停语音，
     * 随后立即 [reset] 回 IDLE 并清空引导引用、步骤、匹配缓存与计数。
     */
    fun exit() {
        if (state == LessonState.IDLE || state == LessonState.EXITED) {
            reset()
            return
        }
        transitionTo(LessonState.EXITED)
        emit()
        reset()
    }

    /** 清空全部会话数据回到初始态；退出后或需要强制复位时调用。 */
    fun reset() {
        guide = null
        stepIndex = -1
        currentStep = null
        resolution = null
        errorCounts.clear()
        pausedFrom = null
        safetyChecklist = emptyList()
        blockReason = null
        correction = null
        state = LessonState.IDLE
        emit()
    }

    // ---------------------------------------------------------------------
    // 内部实现
    // ---------------------------------------------------------------------

    private fun advanceToNext(): LessonResult {
        if (state == LessonState.SAFETY_STOPPED) return reject(LessonTransitionFailure.SafetyLocked)
        if (state != LessonState.WAITING_ACTION && state != LessonState.CORRECTING) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.EXPLAINING))
        }
        val steps = guide?.steps.orEmpty()
        if (steps.isEmpty()) return reject(LessonTransitionFailure.NoCurrentStep)

        // 已完成步的错误计数保留在 map 中，供 C-23 本机学习统计参考；
        // 进入下一步时把该步的连续错误计数重置为 0，避免旧错误影响撤架判断。
        return if (stepIndex + 1 < steps.size) {
            stepIndex += 1
            bindStep(steps[stepIndex])
            errorCounts.remove(steps[stepIndex].id)
            correction = null
            transitionTo(LessonState.EXPLAINING)
            emit()
            LessonResult.Advanced(stepIndex)
        } else {
            correction = null
            transitionTo(LessonState.REVIEW)
            emit()
            LessonResult.ReviewReached
        }
    }

    private fun recordError(reason: String): LessonResult {
        val step = currentStep ?: return reject(LessonTransitionFailure.NoCurrentStep)
        val next = (errorCounts[step.id] ?: 0) + 1
        errorCounts[step.id] = next
        correction = reason
        if (state != LessonState.CORRECTING) {
            transitionTo(LessonState.CORRECTING)
        }
        emit()
        return LessonResult.Corrected(next, reason)
    }

    private fun enterSafety(reason: String?, checklist: List<String>): LessonResult {
        if (state == LessonState.SAFETY_STOPPED) {
            blockReason = reason ?: blockReason
            if (checklist.isNotEmpty()) safetyChecklist = checklist
            emit()
            return LessonResult.SafetyStopped(blockReason, safetyChecklist)
        }
        if (state == LessonState.REVIEW || state == LessonState.IDLE || state == LessonState.READY) {
            return reject(LessonTransitionFailure.IllegalTransition(state, LessonState.SAFETY_STOPPED))
        }
        blockReason = reason
        safetyChecklist = checklist
        transitionTo(LessonState.SAFETY_STOPPED)
        emit()
        return LessonResult.SafetyStopped(reason, checklist)
    }

    private fun bindStep(step: UsageGuideStep) {
        currentStep = step
        // 换步后旧匹配结果作废，等 A 用新页面重新解析。
        resolution = null
    }

    private fun transitionTo(target: LessonState) {
        require(state.canTransitionTo(target)) {
            "非法的引导状态迁移：$state -> $target"
        }
        state = target
    }

    private fun reject(failure: LessonTransitionFailure): LessonResult =
        LessonResult.Rejected(failure)

    private fun emit() {
        val g = guide
        val step = currentStep
        val blocked = state == LessonState.SAFETY_STOPPED
        val snapshot = LessonViewState(
            guideId = g?.id,
            title = g?.title,
            category = g?.category,
            mode = g?.mode,
            stepIndex = stepIndex,
            totalSteps = g?.steps?.size ?: 0,
            state = state,
            step = step,
            hintFull = step?.hintFull,
            hintShort = step?.hintShort,
            // 安全态强制不保留任何高亮目标，避免风险页继续圈按钮。
            targetRect = if (blocked) null else resolution?.targetRect,
            actionType = step?.action?.type ?: resolution?.actionType,
            overlayTouchMode = step?.action?.overlayTouchMode,
            blocked = blocked,
            blockReason = if (blocked) blockReason else null,
            safetyChecklist = if (blocked) safetyChecklist else emptyList(),
            errorCount = currentErrorCount,
            correction = correction,
            canGoPrevious = stepIndex > 0 &&
                (state == LessonState.EXPLAINING ||
                    state == LessonState.WAITING_ACTION ||
                    state == LessonState.CORRECTING),
            isLastStep = g != null && stepIndex == g.steps.lastIndex,
            pauseOrigin = pausedFrom
        )
        listener(snapshot)
    }

    companion object {
        /** HALF 课到达安全截断点时的通用核对清单；C-22 会按课程细化为官方来源/收款人/金额等。 */
        val DEFAULT_SAFETY_CHECKLIST: List<String> = listOf(
            "先核对官方来源，不点陌生链接",
            "核对收款人、就诊人或金额无误",
            "确认前先停下来，可叫家人一起看"
        )
    }
}

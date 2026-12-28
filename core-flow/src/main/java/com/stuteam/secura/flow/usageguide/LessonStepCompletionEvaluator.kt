package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.OverlayTouchMode
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome

/**
 * C-16 多信号完成裁决的最终动作。
 */
enum class VerdictAction {
    /** B-19 确认完成，可推进到下一步 */
    ADVANCE,

    /** 停留在当前步并给一次温和纠正提示（错误计数 +1，由桥接调 reportWrongTouch） */
    STAY_HINT,

    /** 静默等待：纯页面变化事件或页面判定尚未就绪，不计数、不播报 */
    WAIT,

    /** 风险/密码/安全截断：进入 [LessonState.SAFETY_STOPPED] 硬锁，禁止推进 */
    RISK_BLOCK
}

/**
 * 裁决原因码，供 A-21 选择播报话术、埋点与 C-17/C-18 策略分流；
 * [StepVerdict.message] 只是引擎内置兜底短句，C-21 话术资源化后按原因码取句。
 */
enum class VerdictReason {
    COMPLETED,
    ALREADY_AT_TARGET,
    WAITING_PAGE_CHANGE,
    WRONG_DIRECTION,
    OUTSIDE_TOUCH,
    HOLD_TOO_SHORT,
    WRONG_GESTURE,
    MISS_TARGET,
    PASSWORD_GUARD,
    RISK_BLOCKED,
    STOP_BEFORE_CONFIRM,
    NO_EVIDENCE
}

/**
 * 一次裁决结果。
 *
 * @param targetMatched 本次手势是否命中当前目标（A 传入值优先，否则几何兜底）；洞外误触恒 false。
 * @param misadvanceStreak 连续“几何/节点表明点中目标，但 B-19 未确认完成”的次数，
 *   即“疑似误推进”连续计数；达到 [CompletionPolicy.misadvanceEscalateThreshold] 后 [escalated]=true。
 * @param wrongStreak 当前步连续无效用户动作总数（洞外、点偏、长按过短、方向反、页面无变化等）。
 * @param escalated 是否触发升级提示（连续两次误推进，或连续无效动作达到兜底阈值）；
 *   升级只改变提示强度（建议看演示/回退），**绝不允许推进**。
 */
data class StepVerdict(
    val action: VerdictAction,
    val reason: VerdictReason,
    val message: String?,
    val bOutcome: StepOutcome?,
    val targetMatched: Boolean,
    val outsideTouch: Boolean = false,
    val holdTooShort: Boolean = false,
    val misadvanceStreak: Int = 0,
    val wrongStreak: Int = 0,
    val escalated: Boolean = false
)

/**
 * 裁决阈值（纯数据，便于 C-17 调整与单测覆盖）。
 */
data class CompletionPolicy(
    /** 步骤未显式给 holdMs 时，长按要求的最低时长（毫秒），对齐系统长按阈值量级 */
    val defaultLongPressMs: Long = 500L,
    /** 实际按压时长低于要求时长的该比例，视为“明显不足/松手太早” */
    val holdShortRatio: Double = 0.7,
    /** 连续多少次“点中但页面没完成”后升级提示（分工验收：连续两次误推进防护） */
    val misadvanceEscalateThreshold: Int = 2,
    /** 连续多少次无效动作后升级提示（洞外/点偏等兜底，C-17 可接降级） */
    val wrongEscalateThreshold: Int = 3,
    /** 几何命中容差（像素），兼容长辈手滑与坐标偏移 */
    val geometryTolerancePx: Int = 12
)

/**
 * 引导版步骤完成裁决器（C-16，纯 Kotlin 无 Android 依赖，可单测）。
 *
 * 与 B-19 [StepOutcomeEvaluator] 的分工：
 * - B-19 只依据操作前后页面快照与动作证据判断页面语义结果（COMPLETED/WAITING/…）；
 * - 本类综合 B 的结果、A-20 动作信号（经 [CoreActionSignal] 桥接）、洞外误触与几何命中，
 *   做**最终推进裁决**，并维护“连续误推进/无效动作”计数。
 *
 * 防误推进铁律（分工 C-16 完成标准）：
 * 1. **唯一推进路径是 B-19 返回 COMPLETED**；坐标点对、几何命中、收到点击事件本身都不能推进，
 *    因为点对按钮后页面可能没跳转（微信卡顿、点到无响应控件）。
 * 2. 洞外误触不推进，给一次温和提示。
 * 3. 长按时长明显不足/松手太早给纠正提示（时长数据缺失时退化为动作类型不匹配提示，不编造时长）。
 * 4. 连续两次“点中但页面没变化”升级提示且始终不推进。
 * 5. 风险（BLOCKED / STOP_BEFORE_CONFIRM / 密码字段动作）优先于一切，直接安全停止。
 *
 * 计数按 stepId 隔离：检测到步骤切换（推进、回退、重启）自动清零；[reset] 用于退出引导。
 * 旧 [com.stuteam.secura.flow.ActionHitDetector] 仅在自由练习模式下作为几何辅助，
 * 其 OnTarget 同样不能直接推进。
 */
class LessonStepCompletionEvaluator(
    private val policy: CompletionPolicy = CompletionPolicy()
) {
    private var currentStepId: String? = null
    private var misadvanceStreak = 0
    private var wrongStreak = 0

    /** 退出引导或引擎复位时清空全部连续计数。 */
    fun reset() {
        currentStepId = null
        misadvanceStreak = 0
        wrongStreak = 0
    }

    /**
     * 裁决一次动作信号（或一次纯页面刷新评估，[signal] 为 null）。
     *
     * @param step 当前步骤
     * @param signal A-20 映射后的动作信号；纯快照轮询时为 null
     * @param targetRect 当前目标矩形（来自 B 的 StepResolution），无目标时为 null
     * @param bOutcome B-19 本轮评估结果；快照尚未就绪时为 null
     * @param mode 悬浮触摸模式，默认取步骤声明；自由练习模式下几何未命中只作辅助提示
     */
    fun adjudicate(
        step: UsageGuideStep,
        signal: CoreActionSignal?,
        targetRect: ScreenRect?,
        bOutcome: StepOutcome?,
        mode: OverlayTouchMode = step.action?.overlayTouchMode
            ?: OverlayTouchMode.SHIELD_OUTSIDE_HOLE
    ): StepVerdict {
        if (step.id != currentStepId) {
            currentStepId = step.id
            misadvanceStreak = 0
            wrongStreak = 0
        }

        // 1. 风险最高优先：B 判定风险/安全截断，或动作发生在密码字段。
        when (bOutcome) {
            StepOutcome.BLOCKED -> return risk(
                VerdictReason.RISK_BLOCKED,
                "这个操作有风险，已先停下",
                bOutcome
            )
            StepOutcome.STOP_BEFORE_CONFIRM -> return risk(
                VerdictReason.STOP_BEFORE_CONFIRM,
                "到确认前先停下，核对一下再继续",
                bOutcome
            )
            else -> Unit
        }
        if (signal?.passwordField == true && signal.kind.isUserGesture()) {
            return risk(VerdictReason.PASSWORD_GUARD, "密码要自己输入，安引不代操作", bOutcome)
        }

        // 2. 唯一推进路径：B-19 页面语义确认完成。
        //    它高于洞外触摸等动作级信号：洞外触摸不会落到 App，若页面确已完成，
        //    通常是上一次洞内操作的延迟结果，不应被一次洞外误触卡住。
        if (bOutcome == StepOutcome.COMPLETED) {
            misadvanceStreak = 0
            wrongStreak = 0
            return StepVerdict(
                action = VerdictAction.ADVANCE,
                reason = VerdictReason.COMPLETED,
                message = null,
                bOutcome = bOutcome,
                targetMatched = resolveMatched(signal, targetRect)
            )
        }

        // 3. 洞外阻挡窗误触：不落到 App、不推进，只给一次温和提示。
        if (signal?.kind == CoreSignalKind.SHIELD_OUTSIDE_TOUCH) {
            wrongStreak += 1
            misadvanceStreak = 0
            return stay(
                VerdictReason.OUTSIDE_TOUCH,
                "点到框外面啦，跟着高亮按钮点",
                bOutcome,
                targetMatched = false,
                outsideTouch = true
            )
        }

        // 4. 滑动方向反了（B-19 语义判定）。
        if (bOutcome == StepOutcome.WRONG_DIRECTION) {
            wrongStreak += 1
            misadvanceStreak = 0
            return stay(
                VerdictReason.WRONG_DIRECTION,
                "方向反了，按提示再滑一次",
                bOutcome,
                targetMatched = resolveMatched(signal, targetRect)
            )
        }

        // 5. 目标已是达成状态：不增加错误计数，由引擎提示用户确认。
        if (bOutcome == StepOutcome.ALREADY_AT_TARGET) {
            return StepVerdict(
                action = VerdictAction.STAY_HINT,
                reason = VerdictReason.ALREADY_AT_TARGET,
                message = "这一步已经是目标状态",
                bOutcome = bOutcome,
                targetMatched = resolveMatched(signal, targetRect),
                misadvanceStreak = misadvanceStreak,
                wrongStreak = wrongStreak,
                escalated = false
            )
        }

        // 6. 纯页面变化事件（窗口/内容刷新）不是用户手势：静默等待下一轮 B 评估。
        if (signal == null ||
            signal.kind == CoreSignalKind.WINDOW_CHANGED ||
            signal.kind == CoreSignalKind.CONTENT_CHANGED
        ) {
            return wait(VerdictReason.NO_EVIDENCE, bOutcome)
        }

        // 7. 真实用户手势（点击/长按/滑动）但 B 尚未确认完成（此时 bOutcome 为 WAITING 或 null）。
        val matched = resolveMatched(signal, targetRect)

        // 7a. 长按时长明显不足（仅当 A 提供了时长；缺失时不臆测）。
        if (signal.kind == CoreSignalKind.LONG_PRESS && signal.holdDurationMs != null) {
            val requiredMs = step.action?.holdMs ?: policy.defaultLongPressMs
            val shortThreshold = (requiredMs * policy.holdShortRatio).toLong().coerceAtLeast(1L)
            if (signal.holdDurationMs < shortThreshold) {
                wrongStreak += 1
                misadvanceStreak = 0
                return stay(
                    VerdictReason.HOLD_TOO_SHORT,
                    "按住久一点再松手",
                    bOutcome,
                    targetMatched = matched,
                    holdTooShort = true
                )
            }
        }

        // 7b. 动作类型与步骤要求不符（长按步点成单击、滑动步点了一下等）。
        val requiredAction = step.action?.type
        val gestureMismatch = when {
            requiredAction == ActionType.LONG_PRESS && signal.kind == CoreSignalKind.CLICK ->
                "这一步要长按，按住别松"
            requiredAction == ActionType.SWIPE && signal.kind == CoreSignalKind.CLICK ->
                "这一步要滑动，按住后拖动"
            requiredAction == ActionType.DRAG && signal.kind == CoreSignalKind.CLICK ->
                "按住滑块，拖到目标位置"
            else -> null
        }
        if (gestureMismatch != null) {
            wrongStreak += 1
            misadvanceStreak = 0
            return stay(
                VerdictReason.WRONG_GESTURE,
                gestureMismatch,
                bOutcome,
                targetMatched = matched
            )
        }

        // 7c. 几何/节点命中目标，但页面没有确认完成：防误推进核心场景。
        if (matched) {
            // B 快照尚未就绪（bOutcome=null）时不急于计错，等下一轮页面评估。
            if (bOutcome == null) {
                return wait(VerdictReason.NO_EVIDENCE, null, targetMatched = true)
            }
            misadvanceStreak += 1
            wrongStreak += 1
            val escalated = misadvanceStreak >= policy.misadvanceEscalateThreshold ||
                wrongStreak >= policy.wrongEscalateThreshold
            val message = if (escalated) {
                "先看一遍演示，或点上一步"
            } else {
                "好像没反应，再试一次"
            }
            return stay(
                VerdictReason.WAITING_PAGE_CHANGE,
                message,
                bOutcome,
                targetMatched = true,
                escalated = escalated
            )
        }

        // 7d. 未命中目标：自由练习模式下几何仅作辅助证据，仍不推进。
        wrongStreak += 1
        misadvanceStreak = 0
        val missMessage = if (mode == OverlayTouchMode.FREE_PRACTICE) {
            "没点到目标，跟着高亮框来"
        } else {
            "点偏了，看绿色框再试"
        }
        return stay(VerdictReason.MISS_TARGET, missMessage, bOutcome, targetMatched = false)
    }

    /**
     * 目标命中判定：A 显式给出 [CoreActionSignal.targetRectMatched] 时以它为准
     * （A 可能基于节点 bounds 计算，比坐标几何更准）；否则用信号坐标与目标矩形做容差几何判定。
     * 洞外阻挡窗信号在调用前已单独处理，这里不会走到。
     */
    private fun resolveMatched(signal: CoreActionSignal?, rect: ScreenRect?): Boolean {
        if (signal == null) return false
        signal.targetRectMatched?.let { return it }
        if (rect == null) return false
        if (rect.right <= rect.left || rect.bottom <= rect.top) return false
        val t = policy.geometryTolerancePx
        return signal.centerX in (rect.left - t)..(rect.right + t) &&
            signal.centerY in (rect.top - t)..(rect.bottom + t)
    }

    private fun CoreSignalKind.isUserGesture(): Boolean =
        this == CoreSignalKind.CLICK ||
            this == CoreSignalKind.LONG_PRESS ||
            this == CoreSignalKind.SCROLL

    private fun risk(
        reason: VerdictReason,
        message: String,
        bOutcome: StepOutcome?
    ): StepVerdict = StepVerdict(
        action = VerdictAction.RISK_BLOCK,
        reason = reason,
        message = message,
        bOutcome = bOutcome,
        targetMatched = false,
        misadvanceStreak = misadvanceStreak,
        wrongStreak = wrongStreak
    )

    private fun stay(
        reason: VerdictReason,
        message: String,
        bOutcome: StepOutcome?,
        targetMatched: Boolean,
        outsideTouch: Boolean = false,
        holdTooShort: Boolean = false,
        escalated: Boolean = false
    ): StepVerdict = StepVerdict(
        action = VerdictAction.STAY_HINT,
        reason = reason,
        message = message,
        bOutcome = bOutcome,
        targetMatched = targetMatched,
        outsideTouch = outsideTouch,
        holdTooShort = holdTooShort,
        misadvanceStreak = misadvanceStreak,
        wrongStreak = wrongStreak,
        escalated = escalated
    )

    private fun wait(
        reason: VerdictReason,
        bOutcome: StepOutcome?,
        targetMatched: Boolean = false
    ): StepVerdict = StepVerdict(
        action = VerdictAction.WAIT,
        reason = reason,
        message = null,
        bOutcome = bOutcome,
        targetMatched = targetMatched,
        misadvanceStreak = misadvanceStreak,
        wrongStreak = wrongStreak
    )
}

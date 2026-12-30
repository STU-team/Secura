package com.stuteam.secura.flow.learning

import com.stuteam.secura.flow.usageguide.LessonState
import com.stuteam.secura.flow.usageguide.LessonViewState

/**
 * 学习漏斗聚合器（纯 Kotlin，可单测）。
 *
 * 只接收步骤 ID、时间戳与计数，不接收任何页面/聊天文本。
 *
 * 计时口径：进入某步开始，换步或结束时结算本次停留；重试不重置计时（停留仍算在该步）。
 * 同一步可能因“上一步/重讲”被多次进入，[dwellMs] 与计数按访问累计，不覆盖。
 * 前进换步把离开的步标记完成；回退换步不把离开的步标记完成。
 *
 * 一次会话 [start] 后只能 [finish] 一次；结束后可再次 [start] 开始新课。
 */
class LearningFunnelTracker(
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private class Acc(
        val stepId: String,
        var dwellMs: Long = 0L,
        var retryCount: Int = 0,
        var hintCount: Int = 0,
        var errorCount: Int = 0,
        var completed: Boolean = false,
        var enteredAtMs: Long = 0L
    )

    private var guideId: String? = null
    private var startedAtMs = 0L
    private val steps = LinkedHashMap<String, Acc>()
    /** 每步上一次同步到的引擎错误总数，用于把“绝对值快照”换算成跨访问增量。 */
    private val lastErrorTotal = HashMap<String, Int>()
    private var currentId: String? = null
    private var ended = false

    val isActive: Boolean get() = guideId != null && !ended

    fun start(guideIdRaw: String?, nowMs: Long = clock()) {
        reset()
        guideId = FunnelPrivacy.sanitizeId(guideIdRaw)
        startedAtMs = nowMs
    }

    /**
     * 进入某步。
     * @param forward true=前进/自动推进（离开的上一步视为完成）；false=点“上一步”回退（不标记完成）。
     * 重复进入同一步（如同一步重讲）不结算、不重置计时。
     */
    fun enterStep(stepIdRaw: String?, nowMs: Long = clock(), forward: Boolean = true) {
        if (guideId == null || ended) return
        val stepId = FunnelPrivacy.sanitizeId(stepIdRaw)
        val prevId = currentId
        if (prevId != null && prevId != stepId) {
            val prev = steps.getValue(prevId)
            accrue(prev, nowMs)
            if (forward) prev.completed = true
        }
        val acc = steps.getOrPut(stepId) { Acc(stepId) }
        acc.enteredAtMs = nowMs
        currentId = stepId
    }

    /** 记录一次重试（用户点“再试一次”/回退重讲）；可指定步骤，默认当前步。 */
    fun retryStep(stepIdRaw: String? = null) {
        val acc = currentAcc(stepIdRaw) ?: return
        acc.retryCount++
    }

    /** 记录一次撤架提示揭示（L2/L3 帮助、手动降低难度）；初始完整讲解不计入。 */
    fun recordHint(stepIdRaw: String? = null) {
        val acc = currentAcc(stepIdRaw) ?: return
        acc.hintCount++
    }

    /**
     * 同步引擎按 stepId 累计的错误总数（绝对值快照）。
     * 同一轮内重复回调差值为 0；引擎在换步/重进时把计数重置为 0，
     * 此时把新总数当作新一轮增量累加，避免回退重进后历史错误被清零覆盖。
     */
    fun syncErrorCount(stepIdRaw: String?, total: Int) {
        val acc = currentAcc(stepIdRaw) ?: return
        val next = total.coerceAtLeast(0)
        val last = lastErrorTotal[acc.stepId] ?: 0
        acc.errorCount += if (next >= last) next - last else next
        lastErrorTotal[acc.stepId] = next
    }

    /** 结束会话并产出不可变记录；重复结束返回 null。中途退出时当前步按未完成结算。 */
    fun finish(reason: FunnelEndReason, nowMs: Long = clock()): GuideFunnelRecord? {
        val id = guideId ?: return null
        if (ended) return null
        currentAcc()?.let { acc ->
            accrue(acc, nowMs)
            // 整个会话正常完成时，最后一步随 REVIEW 一并视为完成。
            if (reason == FunnelEndReason.COMPLETED) acc.completed = true
        }
        ended = true
        return GuideFunnelRecord(
            guideId = id,
            startedAtMs = startedAtMs,
            endedAtMs = nowMs,
            endReason = reason,
            totalDurationMs = (nowMs - startedAtMs).coerceAtLeast(0),
            stepStats = steps.values.map { it.toStat() }
        )
    }

    fun reset() {
        guideId = null
        startedAtMs = 0L
        steps.clear()
        lastErrorTotal.clear()
        currentId = null
        ended = false
    }

    private fun currentAcc(stepIdRaw: String? = null): Acc? {
        val id = currentId ?: return null
        if (stepIdRaw != null && FunnelPrivacy.sanitizeId(stepIdRaw) != id) return null
        return steps[id]
    }

    private fun accrue(acc: Acc, nowMs: Long) {
        acc.dwellMs += (nowMs - acc.enteredAtMs).coerceAtLeast(0)
    }

    private fun Acc.toStat(): StepFunnelStat = StepFunnelStat(
        stepId = stepId,
        dwellMs = dwellMs,
        retryCount = retryCount,
        hintCount = hintCount,
        errorCount = errorCount,
        completed = completed
    )
}

/**
 * 把 [LessonViewState] 快照流翻译成漏斗事件的桥（纯 Kotlin）。
 *
 * - 首次 EXPLAINING：开始会话并进入第 0 步；
 * - stepIndex 增大：前进进入下一步（上一步隐式完成）；减小：回退（上一步不标完成）；
 * - WAITING/CORRECTING：同步当前步错误数；
 * - REVIEW / SAFETY_STOPPED / EXITED+IDLE：分别落 COMPLETED / SAFETY_STOPPED / EXITED；
 * - 重试与提示揭示由 Policy 在用户动作/撤架揭示处显式调用 [onRetryRequested]/[onHintSpoken]，
 *   因为快照本身不区分“同一步重讲”和“首次讲解”。
 *
 * 落库失败不得影响教学：[store] 写入用 runCatching 包裹。
 */
class FunnelViewStateBridge(
    private val tracker: LearningFunnelTracker = LearningFunnelTracker(),
    private val store: FunnelStore? = null,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private var active = false
    private var lastStepIndex = -1

    fun onView(view: LessonViewState) {
        val now = clock()
        when (view.state) {
            LessonState.EXPLAINING -> {
                if (!active) {
                    tracker.start(view.guideId, now)
                    active = true
                    lastStepIndex = -1
                }
                val idx = view.stepIndex
                if (idx != lastStepIndex) {
                    val forward = lastStepIndex < 0 || idx > lastStepIndex
                    view.step?.id?.let { tracker.enterStep(it, now, forward) }
                    lastStepIndex = idx
                }
                view.step?.id?.let { tracker.syncErrorCount(it, view.errorCount) }
            }

            LessonState.WAITING_ACTION, LessonState.CORRECTING -> {
                view.step?.id?.let { tracker.syncErrorCount(it, view.errorCount) }
            }

            LessonState.REVIEW -> terminal(FunnelEndReason.COMPLETED, now)
            LessonState.SAFETY_STOPPED -> terminal(FunnelEndReason.SAFETY_STOPPED, now)
            LessonState.EXITED, LessonState.IDLE ->
                if (active) terminal(FunnelEndReason.EXITED, now)

            else -> Unit
        }
    }

    fun onRetryRequested() {
        if (active) tracker.retryStep()
    }

    fun onHintSpoken() {
        if (active) tracker.recordHint()
    }

    /** Policy.stop() 等外部中断：仍在会话中则补一条 INTERRUPTED，避免漏斗丢失退出。 */
    fun finishActive(reason: FunnelEndReason = FunnelEndReason.INTERRUPTED) {
        if (!active) return
        terminal(reason, clock())
    }

    private fun terminal(reason: FunnelEndReason, now: Long) {
        val record = tracker.finish(reason, now)
        active = false
        lastStepIndex = -1
        if (record != null) runCatching { store?.save(record) }
    }
}

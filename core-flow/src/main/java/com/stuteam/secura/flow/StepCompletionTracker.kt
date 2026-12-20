package com.stuteam.secura.flow

import com.stuteam.secura.recognize.GuideStep

/**
 * 一次点击回传后，当前步骤的推进结论（C-2）。
 */
sealed interface StepVerdict {
    /** 点中目标，步骤完成，可推进到下一步或结束 */
    data class Completed(val step: GuideStep) : StepVerdict

    /** 点错目标但仍在相关区域，停留在当前步，失败计数 +1 */
    data class Retry(val step: GuideStep, val failures: Int, val fallbackTriggered: Boolean) : StepVerdict

    /** 点在无关区域，停留当前步，不计入失败次数 */
    data class Ignored(val step: GuideStep?) : StepVerdict

    /** 当前步骤无目标矩形，点击无法判定（纯文字提示场景） */
    data class NoTarget(val step: GuideStep?) : StepVerdict

    /** 当前不在可等待操作的引导态，点击不参与判定 */
    object NotGuarding : StepVerdict
}

/**
 * 步骤完成判定与连续失败跟踪（纯 Kotlin，可单测）。
 *
 * 职责（对应 C-2）：
 * - 接收 A 回传的点击，配合 [ActionHitDetector] 判定是否完成当前步；
 * - 点对推进、点错停留、点无关区域不算完成；
 * - 连续失败达到 [maxFailures] 触发兜底话术，之后每次失败都再兜底，不卡死；
 * - 推进到新步骤时重置失败计数。
 *
 * 边界：只做判定与计数，不碰 TTS、不直接改状态机；结论由上层编排驱动状态机。
 */
class StepCompletionTracker(
    private val detector: ActionHitDetector = ActionHitDetector(),
    private val maxFailures: Int = DEFAULT_MAX_FAILURES
) {
    /** 当前步骤已连续失败次数 */
    var failures: Int = 0
        private set

    /** 当前步是否已触发过兜底话术（同一胜步只兜底一次，之后重复失败再兜底） */
    private var fallbackFired: Boolean = false

    /**
     * 回传一次点击并给出判定结论。
     *
     * @param step 当前步骤；null 表示无步骤
     * @param tap 用户点击坐标
     * @param guarding 是否处于等待操作的引导态（GUIDING / WAITING_ACTION）
     */
    fun evaluate(step: GuideStep?, tap: TapPoint, guarding: Boolean): StepVerdict {
        if (!guarding) return StepVerdict.NotGuarding
        if (step == null) return StepVerdict.NoTarget(step)

        return when (detector.hit(step, tap)) {
            HitResult.OnTarget -> {
                failures = 0
                fallbackFired = false
                StepVerdict.Completed(step)
            }
            HitResult.MissedTarget -> {
                recordFailure()
                StepVerdict.Retry(step, failures, fallbackFired)
            }
            HitResult.OutsideArea -> StepVerdict.Ignored(step)
            HitResult.NoTargetRect -> StepVerdict.NoTarget(step)
        }
    }

    /** 手动记录一次失败（例如上层超时未操作）；返回是否触发兜底 */
    fun recordFailure(): Boolean {
        failures += 1
        if (failures >= maxFailures) {
            fallbackFired = true
            return true
        }
        return fallbackFired
    }

    /** 是否已经达到兜底阈值（上层据此决定是否播报兜底句） */
    fun shouldFallback(): Boolean = failures >= maxFailures

    /** 推进到新步骤时重置计数；调用方在切换到下一步后调用 */
    fun resetForNextStep() {
        failures = 0
        fallbackFired = false
    }

    /** 退出护航或重开引导时清空全部计数 */
    fun reset() {
        failures = 0
        fallbackFired = false
    }

    companion object {
        /** 连续失败几次后触发兜底话术 */
        const val DEFAULT_MAX_FAILURES = 2
    }
}

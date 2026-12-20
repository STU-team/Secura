package com.stuteam.secura.flow

import com.stuteam.secura.recognize.GuideStep
import kotlin.math.max
import kotlin.math.min

/**
 * 一次用户点击回传（C-2）。
 *
 * @property x 点击横坐标（屏幕像素）
 * @property y 点击纵坐标（屏幕像素）
 */
data class TapPoint(val x: Int, val y: Int)

/**
 * 点击是否落在当前步骤目标区域内的判定结果。
 */
sealed interface HitResult {
    /** 点中当前步骤的目标控件，可推进流程 */
    object OnTarget : HitResult

    /** 点在允许范围内、但未命中当前目标；停留在当前步 */
    object MissedTarget : HitResult

    /** 点在无关区域（既非目标也非引导相关控件），不计入步骤失败 */
    object OutsideArea : HitResult

    /** 当前步骤没有可定位的目标矩形（只给文字提示），点击无法做几何命中 */
    object NoTargetRect : HitResult
}

/**
 * 点击命中判定器（纯 Kotlin，可单测）。
 *
 * 职责：把 A 回传的点击坐标与当前步骤 [GuideStep.targetRect] 做几何比对，
 * 区分「点中目标 / 点错位置 / 点无关区域 / 无目标矩形」。
 *
 * 矩形约定：`[left, top, right, bottom]`，与 [GuideStep.targetRect] 一致。
 * 命中判定允许 [tolerancePx] 像素容差，兼容手滑与坐标偏移。
 *
 * 边界：只做几何判定，不修改状态、不播报；连续失败计数与兜底由 [StepCompletionTracker] 负责。
 */
class ActionHitDetector(
    private val tolerancePx: Int = DEFAULT_TOLERANCE_PX
) {
    /**
     * 判定点击 [tap] 相对当前 [step]。
     * @return 命中结果；[step] 为 null 时返回 [NoTargetRect]。
     */
    fun hit(step: GuideStep?, tap: TapPoint): HitResult {
        val rect = step?.targetRect ?: return HitResult.NoTargetRect
        if (rect.size < 4) return HitResult.NoTargetRect

        val left = rect[0]
        val top = rect[1]
        val right = rect[2]
        val bottom = rect[3]
        if (right <= left || bottom <= top) return HitResult.NoTargetRect

        val inTarget = tap.x in (left - tolerancePx)..(right + tolerancePx) &&
            tap.y in (top - tolerancePx)..(bottom + tolerancePx)
        if (inTarget) return HitResult.OnTarget

        // 点在目标外扩一圈（宽/高方向 + 容差周边）内视为点错位置；更远视为无关区域。
        val padX = (right - left) / 2 + tolerancePx
        val padY = (bottom - top) / 2 + tolerancePx
        val near = tap.x in (left - padX)..(right + padX) &&
            tap.y in (top - padY)..(bottom + padY)
        return if (near) HitResult.MissedTarget else HitResult.OutsideArea
    }

    companion object {
        /** 默认命中容差（像素），兼容长辈手滑与坐标偏移 */
        const val DEFAULT_TOLERANCE_PX = 12
    }
}

/**
 * 判定点击是否落在目标矩形内（静态便捷方法，供无状态场景调用）。
 */
fun TapPoint.inside(rect: IntArray?, tolerancePx: Int): Boolean {
    if (rect == null || rect.size < 4) return false
    val (left, top, right, bottom) = rect
    return x in (left - tolerancePx)..(right + tolerancePx) &&
        y in (top - tolerancePx)..(bottom + tolerancePx)
}

/** 取矩形坐标的安全裁剪；越界返回 null。 */
fun IntArray.clampRect(): IntArray? {
    if (size < 4) return null
    val (left, top, right, bottom) = this
    if (right <= left || bottom <= top) return null
    return intArrayOf(
        min(left, right),
        min(top, bottom),
        max(left, right),
        max(top, bottom)
    )
}

package com.stuteam.secura.recognize.usageguide.match

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.ScreenPoint
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.SliderGuideStatus
import kotlin.math.roundToInt

internal object SliderGesturePlanner {
    data class Plan(val status: SliderGuideStatus, val start: ScreenPoint? = null, val end: ScreenPoint? = null)

    private val unavailable = Plan(SliderGuideStatus.UNAVAILABLE)
    private val alreadyAtTarget = Plan(SliderGuideStatus.ALREADY_AT_TARGET)

    fun plan(node: PageNode, targetProgress: Double?, visibleBounds: ScreenRect): Plan {
        if (targetProgress == null || targetProgress !in 0.0..1.0) return unavailable
        val progress = node.sliderProgress() ?: return unavailable
        if (progress >= targetProgress) return alreadyAtTarget

        val track = node.sliderTrack ?: return unavailable
        val (minimum, maximum) = track
        if (minimum == maximum || (minimum.x != maximum.x && minimum.y != maximum.y)) return unavailable
        if (!node.bounds.contains(minimum) || !node.bounds.contains(maximum)) return unavailable

        val start = interpolate(minimum, maximum, progress)
        val end = interpolate(minimum, maximum, targetProgress)
        // 裁剪会改变实际档位，因此超出可见区时回退文字提示。
        if (!visibleBounds.contains(start) || !visibleBounds.contains(end) || start == end) return unavailable
        return Plan(SliderGuideStatus.READY, start, end)
    }

    private fun interpolate(start: ScreenPoint, end: ScreenPoint, fraction: Double) = ScreenPoint(
        (start.x + (end.x.toDouble() - start.x) * fraction).roundToInt(),
        (start.y + (end.y.toDouble() - start.y) * fraction).roundToInt()
    )

    private fun ScreenRect.contains(point: ScreenPoint): Boolean =
        point.x >= left && point.x < right && point.y >= top && point.y < bottom
}

internal fun PageNode.sliderProgress(): Double? {
    val min = rangeMin ?: return null
    val max = rangeMax ?: return null
    val current = rangeCurrent ?: return null
    val span = max - min
    if (!span.isFinite() || span <= 0.0 || current !in min..max) return null
    return (current - min) / span
}

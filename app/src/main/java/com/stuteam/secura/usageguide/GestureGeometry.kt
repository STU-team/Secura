package com.stuteam.secura.usageguide

enum class DemoGestureType { TAP, LONG_PRESS, DRAG, SCROLL }

data class GPoint(val x: Float, val y: Float)

data class GRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class GestureSpec(
    val type: DemoGestureType,
    val start: GPoint,
    val end: GPoint,
    val holdMs: Long = 800L
)

data class DemoFrame(
    val x: Float,
    val y: Float,
    val ringProgress: Float,
    val rippleScale: Float,
    val tag: String
)

/** A-19 手势轨迹纯几何计算，不依赖 Android 类，可直接单测 */
object GestureGeometry {

    fun pointOnLine(start: GPoint, end: GPoint, t: Float): GPoint {
        val k = t.coerceIn(0f, 1f)
        return GPoint(start.x + (end.x - start.x) * k, start.y + (end.y - start.y) * k)
    }

    fun holdProgress(elapsedMs: Long, holdMs: Long): Float {
        val safeHold = holdMs.coerceAtLeast(1L)
        return (elapsedMs.toFloat() / safeHold.toFloat()).coerceIn(0f, 1f)
    }

    fun scrollEndpoints(area: GRect, screenHeight: Float): Pair<GPoint, GPoint> {
        val startY = (area.bottom - (area.bottom - area.top) * 0.22f).coerceIn(screenHeight * 0.55f, screenHeight * 0.88f)
        val endY = (area.top + (area.bottom - area.top) * 0.22f).coerceIn(screenHeight * 0.12f, startY - 40f)
        val cx = area.centerX.coerceIn(area.left + 16f, (area.right - 16f).coerceAtLeast(area.left + 16f))
        return GPoint(cx, startY) to GPoint(cx, endY)
    }

    fun frameAt(spec: GestureSpec, elapsedMs: Long): DemoFrame = when (spec.type) {
        DemoGestureType.TAP -> {
            val phase = ((elapsedMs % 1200L) + 1200L) % 1200L
            val ripple = if (phase <= 650L) (phase / 650f).coerceIn(0f, 1f) else 0f
            DemoFrame(spec.start.x, spec.start.y, 0f, ripple, "")
        }
        DemoGestureType.LONG_PRESS -> {
            val hold = spec.holdMs.coerceIn(400L, 2000L)
            val cycle = hold + 1400L
            val phase = ((elapsedMs % cycle) + cycle) % cycle
            val progress = holdProgress(phase, hold)
            DemoFrame(spec.start.x, spec.start.y, progress, 0f, if (progress >= 1f) "松开发送" else "按住别松")
        }
        DemoGestureType.DRAG -> {
            val cycle = 2400L
            val phase = ((elapsedMs % cycle) + cycle) % cycle
            val raw = (phase / 1500f).coerceIn(0f, 1f)
            val eased = if (raw < 0.5f) 2f * raw * raw else 1f - (-2f * raw + 2f) * (-2f * raw + 2f) / 2f
            val p = pointOnLine(spec.start, spec.end, eased)
            DemoFrame(p.x, p.y, 0f, 0f, "跟着滑")
        }
        DemoGestureType.SCROLL -> {
            val cycle = 2000L
            val phase = ((elapsedMs % cycle) + cycle) % cycle
            val raw = (phase / 1200f).coerceIn(0f, 1f)
            val p = pointOnLine(spec.start, spec.end, raw)
            DemoFrame(p.x, p.y, 0f, 0f, "跟着滑")
        }
    }
}

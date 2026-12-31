package com.stuteam.secura.capture

import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.PageNode
import kotlin.math.abs
import kotlin.math.roundToInt

/** 只接收底部裁片的灰度值。刻度、轨道、唯一滑块缺一不可。 */
internal object WechatFontTrack {
    data class Reading(val bounds: ScreenRect, val index: Int, val maximum: Int)

    fun nodes(labels: List<PageNode>, track: Reading?, width: Int): List<PageNode> {
        val title = labels.singleOrNull { it.text == "字体大小" } ?: return emptyList()
        val done = labels.singleOrNull { it.text == "完成" } ?: return emptyList()
        val rect = done.bounds
        if (track == null || title.bounds.right >= rect.left || rect.left < width * 2 / 3 ||
            rect.right > width || rect.bottom > width / 4 || rect.top >= title.bounds.bottom ||
            rect.bottom <= title.bounds.top) return emptyList()
        val pad = width / 27
        return listOf(title, done.copy(clickable = true, bounds = ScreenRect(
            rect.left - pad, (rect.top - pad).coerceAtLeast(0), minOf(width, rect.right + pad), rect.bottom + pad
        )), PageNode("", "", true, track.bounds, className = "android.widget.SeekBar",
            rangeMin = 0.0, rangeMax = track.maximum.toDouble(), rangeCurrent = track.index.toDouble()))
    }

    // 白色圆钮叠在白底上时只能看到两侧投影。以轨道两侧的刻度和投影共同确定档位。
    private fun shadow(width: Int, y: Int, top: Int, pixels: IntArray): Reading? {
        val dy = width / 115
        val pad = width / 14
        fun spans(row: Int): List<IntRange> {
            val base = pixels[row * width + width / 60]
            val ranges = mutableListOf<IntRange>()
            var start = -1
            // 排除高亮框左右描边。
            for (x in width / 60 until width - width / 60) {
                val ink = abs(pixels[row * width + x] - base) >= 6
                if (ink && start < 0) start = x
                if (!ink && start >= 0) {
                    ranges += start until x
                    start = -1
                }
            }
            return ranges
        }
        val a = spans(y - dy)
        val b = spans(y + dy)
        if (a.size !in 6..14 || a.size != b.size) return null
        val max = a.size - 2
        val centers = a.indices.map {
            val x = (a[it].first + a[it].last) / 2
            if (abs(x - (b[it].first + b[it].last) / 2) > width / 110) return null
            x
        }
        val candidates = (0..max).mapNotNull { i ->
            val gap = centers[i + 1] - centers[i]
            if (gap !in width / 25..width / 10) return@mapNotNull null
            val mid = (centers[i] + centers[i + 1]) / 2
            val ticks = centers.toMutableList().apply { removeAt(i + 1); set(i, mid) }
            val pitch = (ticks.last() - ticks.first()).toDouble() / max
            if (pitch !in width * .06..width * .25 || gap >= pitch * .8 ||
                abs(ticks.first() + ticks.last() - width) > width / 30 ||
                ticks.indices.any { abs(ticks[it] - ticks.first() - it * pitch) > width / 90 } ||
                a.indices.any { it !in i..i+1 && a[it].last - a[it].first > width / 120 }) return@mapNotNull null
            // 轨道在圆钮中心断开，其它档位必须有线。
            val base = pixels[y * width + width / 60]
            if (abs(pixels[y * width + mid] - base) > 8 ||
                ticks.indices.any { it != i && abs(pixels[y * width + ticks[it]] - base) < 10 })
                return@mapNotNull null
            Reading(ScreenRect(0, top + y - pad, width, top + y + pad), i, max)
        }
        return candidates.singleOrNull()
    }

    fun detect(width: Int, height: Int, top: Int, pixels: IntArray): Reading? {
        if (width !in 320..4096 || height !in width / 8..width || top < 0 ||
            pixels.size != width * height) return null
        val offset = width / 45
        fun contrast(x: Int, y: Int, distance: Int): Int {
            val i = y * width + x
            val delta = distance * width
            return abs(pixels[i] - (pixels[i - delta] + pixels[i + delta]) / 2)
        }
        val margin = width / 14
        var result: Reading? = null
        for (y in margin until height - margin) {
            var hits = 0
            for (x in margin until width - margin step 4) {
                if (contrast(x, y, offset) >= 16) hits++
            }
            if (hits * 4 < width * 0.57) continue

            val shadow = shadow(width, y, top, pixels)
            if (shadow != null) {
                if (result != null && (result.index != shadow.index || result.maximum != shadow.maximum ||
                    abs(result.bounds.top - shadow.bounds.top) > width / 60)) return null
                result = shadow
                continue
            }
            // 刻度须在轨道之外还有可见的竖线；滑块会遮住一个刻度。
            val ticks = mutableListOf<Int>()
            var start = -1
            val dy = (width / 150).coerceAtLeast(2)
            for (x in 0 until width) {
                val tick = contrast(x, y + dy, offset) >= 15 || contrast(x, y - dy, offset) >= 15
                if (tick && start < 0) start = x
                if (!tick && start >= 0) {
                    if (x - start <= width / 65) ticks += (start + x - 1) / 2
                    start = -1
                }
            }
            if (ticks.size !in 4..12) continue
            val gaps = ticks.zipWithNext { a, b -> b - a }.sorted()
            val step = gaps[gaps.size / 2]
            if (step !in width / 16..width / 4) continue
            val max = ticks.size
            val pitch = step.toDouble()
            val first = (width - pitch * max) / 2
            if (first !in width * 0.035..width * 0.17) continue
            val occupied = ticks.map { ((it - first) / pitch).roundToInt() }
            if (occupied.distinct().size != ticks.size || occupied.any { it !in 0..max } ||
                ticks.indices.any { abs(ticks[it] - first - occupied[it] * pitch) > width / 80 }) continue
            val index = (0..max).singleOrNull { it !in occupied } ?: continue
            val center = (first + index * pitch).roundToInt()
            // 缺失刻度两侧必须有对称的圆钮边缘，不能把断线当作滑块。
            fun edge(sign: Int): Int? = (width / 45..minOf(width / 16, center - 2, width - center - 3))
                .firstOrNull { radius ->
                    val x = center + sign * radius
                    val i = y * width + x
                    abs(pixels[i - 2] - pixels[i + 2]) >= 15 &&
                        abs(pixels[i + dy * width - 2] - pixels[i + dy * width + 2]) >= 12
                }
            val left = edge(-1) ?: continue
            val right = edge(1) ?: continue
            if (abs(left - right) > width / 70) continue
            val previous = result
            if (previous != null && (previous.index != index || previous.maximum != max ||
                    abs(previous.bounds.top + margin - top - y) > width / 60)) return null
            result = Reading(ScreenRect(0, top + y - margin, width, top + y + margin), index, max)
        }
        return result
    }
}

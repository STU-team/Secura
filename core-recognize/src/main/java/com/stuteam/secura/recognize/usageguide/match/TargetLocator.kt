package com.stuteam.secura.recognize.usageguide.match

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.RegionHint
import com.stuteam.secura.recognize.usageguide.model.ScreenPoint
import com.stuteam.secura.recognize.usageguide.model.TargetSelector

internal object TargetLocator {
    data class Target(val node: PageNode, val bounds: ScreenRect, val confidence: Float)

    fun locate(selectors: List<TargetSelector>, nodes: List<PageNode>, screen: ScreenRect): Target? {
        val visible = nodes.mapNotNull { node ->
            val bounds = node.bounds.intersect(screen)
            if (node.enabled && !node.password && bounds != null) node to bounds else null
        }
        for (selector in selectors) {
            val candidates = visible.mapNotNull { (node, bounds) ->
                val score = score(selector, node, bounds, screen) ?: return@mapNotNull null
                Candidate(node, bounds, score)
            }
            val bestScore = candidates.maxOfOrNull { it.score } ?: continue
            val best = candidates.singleOrNull { it.score == bestScore } ?: return null
            // 这是选择器证据强度，准确率另由 B-24 统计。
            val confidence = when {
                bestScore >= 8 -> 0.95f
                bestScore >= 4 -> 0.85f
                else -> 0.65f
            }
            return Target(best.node, best.bounds, confidence)
        }
        return null
    }

    private data class Candidate(val node: PageNode, val bounds: ScreenRect, val score: Int)

    private fun score(
        selector: TargetSelector,
        node: PageNode,
        bounds: ScreenRect,
        screen: ScreenRect
    ): Int? {
        if (selector.classNames.isNotEmpty() && node.className !in selector.classNames) return null
        if (selector.parentResourceIds.isNotEmpty() && node.parentResourceId !in selector.parentResourceIds) return null
        if (selector.containerLabels.isNotEmpty() &&
            selector.containerLabels.none { it.normalized() == node.containerLabel.normalized() }
        ) return null
        if (selector.regionHint?.let { !inRegion(it, bounds.center(), screen) } == true) return null

        val idMatch = node.resourceId.isNotEmpty() && node.resourceId in selector.resourceIds
        val textMatch = selector.texts.any { it.isNotBlank() && it.normalized() == node.text.normalized() }
        val descMatch = selector.descs.any { it.isNotBlank() && it.normalized() == node.desc.normalized() }
        val hasIdentity = selector.resourceIds.isNotEmpty() || selector.texts.isNotEmpty() || selector.descs.isNotEmpty()
        if (hasIdentity && !idMatch && !textMatch && !descMatch) return null
        if (!hasIdentity && selector.classNames.isEmpty()) return null
        val score = when {
            idMatch -> 8
            textMatch && descMatch -> 6
            textMatch || descMatch -> 4
            else -> 2
        }
        return score + if (selector.preferClickable && node.clickable) 1 else 0
    }

    private fun inRegion(region: RegionHint, point: ScreenPoint, screen: ScreenRect): Boolean {
        val x = (point.x - screen.left).toDouble() / (screen.right - screen.left)
        val y = (point.y - screen.top).toDouble() / (screen.bottom - screen.top)
        return when (region) {
            RegionHint.TOP -> y < 0.5
            RegionHint.BOTTOM -> y >= 0.5
            RegionHint.LEFT -> x < 0.5
            RegionHint.RIGHT -> x >= 0.5
            RegionHint.CENTER -> x in 0.25..0.75 && y in 0.25..0.75
            RegionHint.TOP_LEFT -> x < 0.5 && y < 0.5
            RegionHint.TOP_RIGHT -> x >= 0.5 && y < 0.5
            RegionHint.BOTTOM_LEFT -> x < 0.5 && y >= 0.5
            RegionHint.BOTTOM_RIGHT -> x >= 0.5 && y >= 0.5
        }
    }
}

internal fun ScreenRect.intersect(other: ScreenRect): ScreenRect? {
    val clip = ScreenRect(
        maxOf(left, other.left), maxOf(top, other.top),
        minOf(right, other.right), minOf(bottom, other.bottom)
    )
    return clip.takeIf { it.left < it.right && it.top < it.bottom }
}

internal fun ScreenRect.center() = ScreenPoint(left + (right - left) / 2, top + (bottom - top) / 2)

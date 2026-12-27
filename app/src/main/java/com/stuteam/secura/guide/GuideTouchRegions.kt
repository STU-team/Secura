package com.stuteam.secura.guide

import android.graphics.Rect

/**
 * 引导态触摸阻挡区：灰度高亮洞以外的部分拆成上下左右四块透明窗口，
 * 洞内不盖窗口，手指点下去直接落到下方真实控件；没有目标时整块可点区域都拦掉。
 */
object GuideTouchRegions {

    /** 返回固定四个区域，顺序为上、下、左、右；空矩形表示该方向没有遮挡 */
    fun split(content: Rect, hole: Rect?): List<Rect> {
        if (content.isEmpty) return List(4) { Rect() }
        val cut = hole?.takeIf { it.width() > 0 && it.height() > 0 }
            ?.let { Rect(it).takeIf { rect -> rect.intersect(content) } }
            ?.takeIf { !it.isEmpty }
            ?: return listOf(Rect(content), Rect(), Rect(), Rect())
        return listOf(
            Rect(content.left, content.top, content.right, cut.top),
            Rect(content.left, cut.bottom, content.right, content.bottom),
            Rect(content.left, cut.top, cut.left, cut.bottom),
            Rect(cut.right, cut.top, content.right, cut.bottom)
        )
    }
}
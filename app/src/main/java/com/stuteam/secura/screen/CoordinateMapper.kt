package com.stuteam.secura.screen

import android.graphics.Rect

/** 屏幕坐标与引导层坐标的换算，分屏、刘海带来的窗口偏移都在这里消掉 */
object CoordinateMapper {

    fun toWindow(target: Rect, offsetX: Int, offsetY: Int): Rect = Rect(
        target.left - offsetX,
        target.top - offsetY,
        target.right - offsetX,
        target.bottom - offsetY
    )

    /** 收进可用区，控件被状态栏或导航栏压住时只保留可见部分，不整体位移 */
    fun intersectSafeArea(rect: Rect, width: Int, height: Int, topInset: Int, bottomInset: Int): Boolean {
        val bottom = (height - bottomInset).coerceAtLeast(topInset)
        return rect.intersect(0, topInset, width, bottom)
    }
}

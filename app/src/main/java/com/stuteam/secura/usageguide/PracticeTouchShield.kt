package com.stuteam.secura.usageguide

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.stuteam.secura.guide.GuideTouchRegions

/** 先添加半透明拦截区，再添加退出栏。没有可靠目标、暂停或离开目标包时立即放行。 */
internal class PracticeTouchShield(
    private val service: AccessibilityService,
    private val manager: WindowManager
) {
    private val blocks = mutableListOf<Pair<View, WindowManager.LayoutParams>>()

    // getBoundsInScreen 始终以物理左上角为原点，随布局方向镜像会让触摸孔偏移。
    @android.annotation.SuppressLint("RtlHardcoded")
    fun attach() {
        if (blocks.isNotEmpty()) return
        try {
            repeat(5) {
                val view = View(service).apply {
                    setBackgroundColor(android.graphics.Color.parseColor("#991C221E"))
                    isClickable = true
                    visibility = View.GONE
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
                val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                val lp = WindowManager.LayoutParams(1, 1,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT)
                // 挖孔屏默认会把从 y=0 开始的上方拦截区整体下移，盖住目标中心。
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
                if (android.os.Build.VERSION.SDK_INT >= 30) lp.setFitInsetsTypes(0)
                lp.gravity = Gravity.TOP or Gravity.LEFT
                manager.addView(view, lp)
                blocks.add(view to lp)
            }
        } catch (e: RuntimeException) {
            release()
            throw e
        }
    }

    fun show(target: StepResolutionSnapshot?, track: com.stuteam.secura.recognize.ScreenRect? = null) {
        if (target == null || blocks.isEmpty()) return hide()
        val dm = service.resources.displayMetrics
        val area = if (android.os.Build.VERSION.SDK_INT >= 30) manager.currentWindowMetrics.bounds
            else Rect(0, 0, dm.widthPixels, dm.heightPixels)
        val hole = Rect(target.targetLeft,target.targetTop,target.targetRight,target.targetBottom)
        if (!hole.intersect(area) || hole.isEmpty) return hide()
        val pieces = GuideTouchRegions.split(area, hole).toMutableList()
        // 字号已调整后，保留底部滑块的触摸通道，只分割「完成」下方的遮罩。
        val below = pieces[1]
        if (track != null && track.left <= area.left && track.right >= area.right &&
            track.top > below.top && track.bottom in (track.top + 1)..below.bottom) {
            pieces.add(Rect(area.left, track.bottom, area.right, below.bottom))
            below.bottom = track.top
        } else pieces.add(Rect())
        for ((index, block) in blocks.withIndex()) {
            val (v,lp) = block
            val r = pieces[index]
            if (r.isEmpty) {
                v.visibility = View.GONE
                continue
            }
            if (lp.x != r.left || lp.y != r.top || lp.width != r.width() || lp.height != r.height()) {
                lp.x = r.left
                lp.y = r.top
                lp.width = r.width()
                lp.height = r.height()
                if (runCatching { manager.updateViewLayout(v,lp) }.isFailure) return release()
            }
            v.visibility = View.VISIBLE
        }
    }

    fun hide() { blocks.forEach { it.first.visibility = View.GONE } }

    fun release() {
        hide()
        blocks.forEach { runCatching { manager.removeView(it.first) } }
        blocks.clear()
    }
}

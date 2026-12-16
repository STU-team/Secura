package com.stuteam.secura.edge

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.stuteam.secura.R
import kotlin.math.abs

/**
 * 屏幕右侧的极细感应条：本身不画按钮，只负责收内滑手势。
 * 演示构建下画一条很淡的竖线，方便看出感应区在哪；正式构建下完全透明。
 */
class EdgeSwipeStripView(context: Context) : View(context) {

    interface Callback {
        /** 从边缘往屏幕内划 */
        fun onSwipeIn()

        /** 手势导航下系统会先吃掉边缘滑动，所以边缘点一下也要能唤起 */
        fun onTap()
    }

    var callback: Callback? = null

    private val density = resources.displayMetrics.density
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val swipeThreshold = (SWIPE_DP * density)
    private val tapSlop = (TAP_SLOP_DP * density)

    private var downX = 0f
    private var maxOffset = 0f
    private var fired = false
    private var guarding = false

    init {
        // 让系统返回手势给感应条让路，否则边缘内滑会被系统先吃掉
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects = listOf(Rect(0, 0, (STRIP_DP * density).toInt(), height))
        }
        applyColor()
    }

    fun setGuarding(value: Boolean) {
        if (guarding == value) return
        guarding = value
        applyColor()
    }

    /** 心跳：护航态下感应条亮起来，提示正处在引导中 */
    fun pulse(phase: Float) {
        if (!guarding) return
        linePaint.alpha = (60 + 120 * abs(phase)).toInt()
        invalidate()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects = listOf(Rect(0, 0, right - left, bottom - top))
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (!isInEditMode && !DEMO_VISIBLE && !guarding) return
        val barWidth = (BAR_DP * density)
        val x = width - barWidth
        canvas.drawRoundRect(
            x,
            height * 0.18f,
            width.toFloat(),
            height * 0.82f,
            barWidth / 2f,
            barWidth / 2f,
            linePaint
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                maxOffset = 0f
                fired = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                maxOffset = maxOf(maxOffset, downX - event.rawX)
                if (!fired && downX - event.rawX >= swipeThreshold) {
                    fired = true
                    callback?.onSwipeIn()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!fired && maxOffset < tapSlop) callback?.onTap()
                fired = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                fired = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun applyColor() {
        linePaint.color = ContextCompat.getColor(
            context,
            if (guarding) R.color.floating_guard else R.color.floating_idle
        )
        linePaint.alpha = if (guarding) 120 else DEMO_ALPHA
        invalidate()
    }

    companion object {
        const val STRIP_DP = 10
        private const val BAR_DP = 3
        private const val SWIPE_DP = 24
        private const val TAP_SLOP_DP = 12
        private const val DEMO_VISIBLE = true
        private const val DEMO_ALPHA = 40
    }
}

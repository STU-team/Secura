package com.stuteam.secura.floating

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.stuteam.secura.R
import kotlin.math.hypot

/** 悬浮求助按钮，自绘圆形避免为单个按钮新建布局与图片资源 */
class FloatingEntryView(context: Context) : View(context) {

    interface Callback {
        fun onTap()
        fun onDragBy(dx: Float, dy: Float)
        fun onDragEnd()
    }

    var callback: Callback? = null

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            26f,
            resources.displayMetrics
        )
    }

    private var guarding = false
    private var haloRatio = 0f
    private var pulse: ValueAnimator? = null

    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    init {
        isClickable = true
        applyColor()
    }

    fun setGuarding(value: Boolean) {
        if (guarding == value) return
        guarding = value
        applyColor()
        if (value) startPulse() else stopPulse()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val diameter = (DIAMETER_DP * density).toInt()
        setMeasuredDimension(diameter, diameter)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        if (guarding) {
            haloPaint.alpha = (80 * (1f - haloRatio)).toInt()
            canvas.drawCircle(cx, cy, cx * (0.92f + 0.28f * haloRatio), haloPaint)
        }
        canvas.drawCircle(cx, cy, cx - 2f * density, bodyPaint)
        val baseline = cy - (labelPaint.descent() + labelPaint.ascent()) / 2f
        canvas.drawText(context.getString(R.string.floating_entry_label), cx, baseline, labelPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                lastX = downX
                lastY = downY
                dragging = false
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging && hypot(event.rawX - downX, event.rawY - downY) > touchSlop) {
                    dragging = true
                }
                if (dragging) {
                    val dx = event.rawX - lastX
                    val dy = event.rawY - lastY
                    lastX = event.rawX
                    lastY = event.rawY
                    callback?.onDragBy(dx, dy)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    callback?.onDragEnd()
                } else {
                    callback?.onTap()
                }
                dragging = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun applyColor() {
        val color = ContextCompat.getColor(
            context,
            if (guarding) R.color.floating_guard else R.color.floating_idle
        )
        bodyPaint.color = color
        haloPaint.color = color
        invalidate()
    }

    private fun startPulse() {
        stopPulse()
        pulse = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1400L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener {
                haloRatio = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopPulse() {
        pulse?.cancel()
        pulse = null
        haloRatio = 0f
        invalidate()
    }

    companion object {
        const val DIAMETER_DP = 64
    }
}

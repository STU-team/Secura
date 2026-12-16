package com.stuteam.secura.guide

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.View

/** 引导层：半透明遮罩挖出高亮洞，配一条老人看得清的大字提示 */
class GuideOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private val maskPaint = Paint().apply { color = Color.parseColor("#99000000") }
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = Color.parseColor("#FFB300")
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1A1A1A")
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            22f,
            resources.displayMetrics
        )
    }

    private val hole = RectF()
    private var hasHole = false
    private var hintText = ""

    private val padding = 18f * density
    private val holeRadius = 12f * density

    fun setStep(target: Rect?, hint: String) {
        hintText = hint
        hasHole = target != null && target.width() > 0 && target.height() > 0
        if (hasHole && target != null) {
            hole.set(
                target.left.toFloat(),
                target.top.toFloat(),
                target.right.toFloat(),
                target.bottom.toFloat()
            )
        } else {
            hole.setEmpty()
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val width = width.toFloat()
        val height = height.toFloat()
        if (width <= 0f || height <= 0f) return

        canvas.saveLayer(0f, 0f, width, height, null)
        canvas.drawRect(0f, 0f, width, height, maskPaint)
        if (hasHole) canvas.drawRoundRect(hole, holeRadius, holeRadius, clearPaint)
        canvas.restore()

        if (hasHole) canvas.drawRoundRect(hole, holeRadius, holeRadius, borderPaint)
        drawHint(canvas, width, height)
    }

    private fun drawHint(canvas: Canvas, width: Float, height: Float) {
        if (hintText.isEmpty()) return

        val maxTextWidth = (width - 2 * (24f * density) - 2 * padding).toInt().coerceAtLeast(1)
        val layout = StaticLayout.Builder
            .obtain(hintText, 0, hintText.length, textPaint, maxTextWidth)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(4f * density, 1f)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()

        val bubbleWidth = layout.width + padding * 2
        val bubbleHeight = layout.height + padding * 1.6f
        val margin = 24f * density

        var top = if (hasHole) hole.bottom + margin else height / 2f
        if (hasHole && top + bubbleHeight > height - margin) top = hole.top - margin - bubbleHeight
        if (top < margin) top = margin

        val left = ((width - bubbleWidth) / 2f).coerceIn(margin, (width - bubbleWidth - margin).coerceAtLeast(margin))
        val bubble = RectF(left, top, left + bubbleWidth, top + bubbleHeight)
        canvas.drawRoundRect(bubble, 16f * density, 16f * density, bubblePaint)

        canvas.save()
        canvas.translate(left + padding, top + padding * 0.8f)
        layout.draw(canvas)
        canvas.restore()

        if (hasHole) drawArrow(canvas, bubble)
    }

    // 箭头只指向高亮区，不碰任何可点控件，避免被误认为要点击
    private fun drawArrow(canvas: Canvas, bubble: RectF) {
        val above = bubble.top > hole.bottom
        val tipY = if (above) hole.bottom else hole.top
        val baseY = if (above) bubble.top else bubble.bottom
        if (kotlin.math.abs(baseY - tipY) < 6f * density) return

        val size = 9f * density
        val direction = if (above) -1f else 1f
        val path = Path().apply {
            moveTo(hole.centerX(), tipY)
            lineTo(hole.centerX() - size, baseY + direction * size * 2f)
            lineTo(hole.centerX() + size, baseY + direction * size * 2f)
            close()
        }
        canvas.drawPath(path, arrowPaint)
    }
}

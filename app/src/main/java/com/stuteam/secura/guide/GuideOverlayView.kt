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
import android.util.Log
import android.util.TypedValue
import android.view.View
import com.stuteam.secura.screen.CoordinateMapper
import kotlin.math.ceil

/** 引导层：半透明遮罩挖出高亮洞，配一条老人看得清的大字提示 */
class GuideOverlayView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density

    private val maskPaint = Paint().apply { color = Color.parseColor("#B31C221E") }
    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = Color.parseColor("#A98A72")
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F5FFFFFF") }
    private val bubbleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        color = Color.parseColor("#C9DBDFD6")
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F2FFFFFF") }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2B322E")
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            23f,
            resources.displayMetrics
        )
    }

    private val screenTarget = Rect()
    private val hole = RectF()
    private var hasTarget = false
    private var hasHole = false
    private var hintText = ""
    private var statusText = ""

    private val statusPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            17f,
            resources.displayMetrics
        )
    }
    private val statusBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E66F857A")
    }
    private var statusHeight = 0f

    private var offsetX = 0
    private var offsetY = 0
    private var safeTop = 0
    private var safeBottom = 0
    private var screenHeight = 0

    private val padding = 20f * density
    private val holeRadius = 16f * density

    fun setStep(target: Rect?, hint: String) {
        val valid = target != null && target.width() > 0 && target.height() > 0
        if (hintText == hint && hasTarget == valid && (!valid || screenTarget == target)) return
        hintText = hint
        hasTarget = valid
        if (hasTarget && target != null) screenTarget.set(target) else screenTarget.setEmpty()
        invalidate()
    }

    /** 顶部状态条，告诉老人它已经在看当前页面了 */
    fun setStatus(text: String) {
        if (statusText == text) return
        statusText = text
        invalidate()
    }

    fun setSafeArea(topInset: Int, bottomInset: Int, fullScreenHeight: Int) {
        safeTop = topInset
        safeBottom = bottomInset
        screenHeight = fullScreenHeight
        invalidate()
    }

    private fun localTopInset(): Int = (safeTop - offsetY).coerceIn(0, height)

    private fun localBottomInset(): Int {
        val alreadyExcluded = if (screenHeight > 0) {
            (screenHeight - offsetY - height).coerceAtLeast(0)
        } else 0
        return (safeBottom - alreadyExcluded).coerceIn(0, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val location = IntArray(2)
        getLocationOnScreen(location)
        if (location[0] != offsetX || location[1] != offsetY) {
            offsetX = location[0]
            offsetY = location[1]
            Log.d(TAG, "overlay-offset $offsetX,$offsetY")
        }
    }

    override fun onDraw(canvas: Canvas) {
        val width = width.toFloat()
        val height = height.toFloat()
        if (width <= 0f || height <= 0f) return

        val holeRect = computeHole()
        hasHole = holeRect != null
        if (holeRect != null) {
            hole.set(holeRect.left.toFloat(), holeRect.top.toFloat(), holeRect.right.toFloat(), holeRect.bottom.toFloat())
        }

        canvas.saveLayer(0f, 0f, width, height, null)
        canvas.drawRect(0f, 0f, width, height, maskPaint)
        if (hasHole) canvas.drawRoundRect(hole, holeRadius, holeRadius, clearPaint)
        canvas.restore()

        if (hasHole) canvas.drawRoundRect(hole, holeRadius, holeRadius, borderPaint)
        drawStatus(canvas, width)
        drawHint(canvas, width, height)
    }

    /** 高亮洞在引导窗口内的位置，空矩形或没有目标时返回 null */
    fun holeInWindow(): Rect? = computeHole()

    /** 引导窗口内可拦截触摸的区域，避开状态栏与导航栏 */
    fun contentInWindow(): Rect {
        val top = localTopInset()
        val bottom = (height - localBottomInset()).coerceAtLeast(top)
        return Rect(0, top, width, bottom)
    }

    private fun computeHole(): Rect? {
        if (!hasTarget || width <= 0 || height <= 0) return null
        val mapped = CoordinateMapper.toWindow(screenTarget, offsetX, offsetY)
        return if (CoordinateMapper.intersectSafeArea(
                mapped,
                width,
                height,
                localTopInset(),
                localBottomInset()
            )
        ) mapped else null
    }

    private fun drawStatus(canvas: Canvas, width: Float) {
        if (statusText.isEmpty()) {
            statusHeight = 0f
            return
        }
        val horizontalPadding = 18f * density
        val verticalPadding = 10f * density
        val textWidth = statusPaint.measureText(statusText)
        val barWidth = textWidth + horizontalPadding * 2
        val barHeight = statusPaint.textSize + verticalPadding * 2
        statusHeight = barHeight
        val left = (width - barWidth) / 2f
        val top = localTopInset() + 10f * density
        val bar = RectF(left, top, left + barWidth, top + barHeight)
        canvas.drawRoundRect(bar, barHeight / 2f, barHeight / 2f, statusBgPaint)
        val baseline = top + verticalPadding + statusPaint.textSize * 0.8f
        canvas.drawText(statusText, left + horizontalPadding, baseline, statusPaint)
    }

    private fun drawHint(canvas: Canvas, width: Float, height: Float) {
        if (hintText.isEmpty()) return

        val sideMargin = 24f * density
        val maxTextWidth = (width - 2 * sideMargin - 2 * padding).toInt().coerceAtLeast(1)
        // 短句按实际字宽收窄，避免气泡被拉成一整条
        val textWidth = ceil(textPaint.measureText(hintText).toDouble()).toInt()
            .coerceIn(1, maxTextWidth)
        val layout = StaticLayout.Builder
            .obtain(hintText, 0, hintText.length, textPaint, textWidth)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(4f * density, 1f)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()

        val bubbleWidth = layout.width + padding * 2
        val bubbleHeight = layout.height + padding * 1.6f

        // 有状态条时提示气泡往下让开，避免两条压在一起
        val limitTop = localTopInset() + sideMargin + statusHeight + 10f * density
        val limitBottom = height - localBottomInset() - sideMargin

        var top = if (hasHole) hole.bottom + sideMargin else height / 2f
        if (hasHole && top + bubbleHeight > limitBottom) top = hole.top - sideMargin - bubbleHeight
        top = top.coerceIn(limitTop, (limitBottom - bubbleHeight).coerceAtLeast(limitTop))

        val centerX = if (hasHole) hole.centerX() else width / 2f
        val left = (centerX - bubbleWidth / 2f)
            .coerceIn(sideMargin, (width - bubbleWidth - sideMargin).coerceAtLeast(sideMargin))
        val bubble = RectF(left, top, left + bubbleWidth, top + bubbleHeight)
        canvas.drawRoundRect(bubble, 22f * density, 22f * density, bubblePaint)
        canvas.drawRoundRect(bubble, 22f * density, 22f * density, bubbleStrokePaint)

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

    private companion object {
        const val TAG = "Secura"
    }
}

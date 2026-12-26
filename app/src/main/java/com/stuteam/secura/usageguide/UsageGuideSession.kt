package com.stuteam.secura.usageguide

import android.accessibilityservice.AccessibilityService
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.stuteam.secura.R
import com.stuteam.secura.guard.GuardController

data class UsageStep(val hint: String, val keywords: List<String>)

/** 首批可直接跟练的步骤：关键字按真实界面文字找节点，找不到时保留短指令并允许手动下一步 */
object UsageGuideSteps {
    private val fontSize = listOf(
        UsageStep("下滑找到字体大小", listOf("字体大小", "字体", "字号", "Font size", "Display size", "Font")),
        UsageStep("点进字体大小选项", listOf("字体大小", "字号", "Font size", "Display size")),
        UsageStep("拖动滑块把字调大", listOf("预览", "字体大小", "字号"))
    )
    private val wxVideo = listOf(
        UsageStep("点底部通讯录", listOf("通讯录")),
        UsageStep("点搜索框找家人", listOf("搜索")),
        UsageStep("输入名字点开聊天", listOf("取消", "搜索")),
        UsageStep("点加号选视频通话", listOf("视频通话", "语音通话", "更多"))
    )
    private val wxVoice = listOf(
        UsageStep("点底部通讯录", listOf("通讯录")),
        UsageStep("点搜索框找家人", listOf("搜索")),
        UsageStep("点开家人的聊天框", listOf("取消", "搜索")),
        UsageStep("按住说话松开发送", listOf("按住 说话", "按住说话", "语音"))
    )
    private val wifi = listOf(
        UsageStep("点进 WLAN 选项", listOf("WLAN", "Wi-Fi", "无线网", "Network")),
        UsageStep("点家里无线网名字", listOf("搜索", "可用网络", "Wi-Fi", "WLAN")),
        UsageStep("输入密码点连接", listOf("密码", "连接"))
    )
    private val phoneCall = listOf(
        UsageStep("点底部拨号或联系人", listOf("拨号", "电话", "联系人", "Phone")),
        UsageStep("点家人名字打电话", listOf("搜索", "拨号")),
        UsageStep("点绿色圆钮拨打", listOf("拨号", "呼叫"))
    )

    fun stepsFor(guideId: String, fallbackSummary: String): List<UsageStep> = when (guideId) {
        "sys_font_size" -> fontSize
        "wx_video_call" -> wxVideo
        "wx_voice_message" -> wxVoice
        "sys_wifi" -> wifi
        "phone_call" -> phoneCall
        else -> listOf(UsageStep(fallbackSummary.take(12), emptyList()))
    }
}

/** 运行在无障碍服务里的实时跟练会话：挖洞高亮 + 单句短指令 + 上一步/下一步/退出 */
class UsageGuideSession(private val service: AccessibilityService) {

    private val windowManager =
        service.getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val density = service.resources.displayMetrics.density

    var isActive: Boolean = false
        private set

    private var steps: List<UsageStep> = emptyList()
    private var stepIndex = 0
    private var missTicks = 0
    private var lastAdvanceAt = 0L
    private var lastTarget: Rect? = null

    private var canvasView: UsageGuideCanvasView? = null
    private var canvasLp: WindowManager.LayoutParams? = null
    private var barView: LinearLayout? = null
    private var barLp: WindowManager.LayoutParams? = null
    private var nextButton: TextView? = null
    private var prevButton: TextView? = null

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isActive) return
            refreshFrame()
            handler.postDelayed(this, TICK_MS)
        }
    }

    fun start(guideId: String, summary: String) {
        GuardController.exit()
        steps = UsageGuideSteps.stepsFor(guideId, summary)
        stepIndex = 0
        missTicks = 0
        lastAdvanceAt = 0L
        isActive = true
        ensureWindows()
        canvasView?.visibility = View.VISIBLE
        barView?.visibility = View.VISIBLE
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(tickRunnable, INITIAL_DELAY_MS)
    }

    fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!isActive) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg == service.packageName) return
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val clicked = Rect()
            event.source?.let { node ->
                node.getBoundsInScreen(clicked)
            }
            val target = lastTarget
            if (!clicked.isEmpty && target != null) {
                val expanded = Rect(
                    target.left - dp(20), target.top - dp(20),
                    target.right + dp(20), target.bottom + dp(20)
                )
                if (Rect.intersects(expanded, clicked)) {
                    advanceNext()
                    return
                }
            }
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            scheduleSoon()
        }
    }

    fun release() {
        isActive = false
        handler.removeCallbacksAndMessages(null)
        removeWindows()
    }

    private fun scheduleSoon() {
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(tickRunnable, 420L)
    }

    private fun advanceNext() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastAdvanceAt < 650L) return
        lastAdvanceAt = now
        if (stepIndex >= steps.lastIndex) {
            finishGuide()
            return
        }
        stepIndex++
        missTicks = 0
        nextButton?.text = if (stepIndex >= steps.lastIndex) "完成" else "下一步"
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(tickRunnable, 350L)
    }

    private fun advancePrev() {
        if (stepIndex <= 0) return
        stepIndex--
        missTicks = 0
        nextButton?.text = "下一步"
        handler.removeCallbacks(tickRunnable)
        handler.postDelayed(tickRunnable, 120L)
    }

    private fun finishGuide() {
        release()
        Toast.makeText(service, "这次练习完成", Toast.LENGTH_SHORT).show()
    }

    private fun refreshFrame() {
        val root = service.rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        // 回到安引自己的页面时先藏起教学层，切回目标 App 自动恢复
        if (pkg == service.packageName) {
            canvasView?.visibility = View.GONE
            barView?.visibility = View.GONE
            return
        }
        canvasView?.visibility = View.VISIBLE
        barView?.visibility = View.VISIBLE

        val step = steps.getOrNull(stepIndex) ?: return
        val target = findTarget(root, step.keywords)
        if (target == null && stepIndex < steps.lastIndex) {
            val nextVisible = findTarget(root, steps[stepIndex + 1].keywords)
            missTicks = if (nextVisible != null) missTicks + 1 else 0
            if (missTicks >= 2) {
                advanceNext()
                return
            }
        } else {
            missTicks = 0
        }

        lastTarget = target
        val chosenBarTop = positionBar(target)
        val barH = if ((barView?.height ?: 0) > 0) barView!!.height else dp(60)
        canvasView?.setStep(target, step.hint, chosenBarTop, chosenBarTop + barH)
    }

    private fun ensureWindows() {
        if (canvasView == null) {
            val overlay = UsageGuideCanvasView(service)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            )
            windowManager.addView(overlay, lp)
            canvasView = overlay
            canvasLp = lp
        }
        if (barView == null) {
            val bar = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(service, R.drawable.bg_guide_card)
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }
            prevButton = makeBarButton("上一步", false) { advancePrev() }.also { bar.addView(it, barButtonLp()) }
            nextButton = makeBarButton("下一步", true) { advanceNext() }.also { bar.addView(it, barButtonLp()) }
            bar.addView(makeBarButton("退出", false) { release() }, barButtonLp())
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.START
            windowManager.addView(bar, lp)
            barView = bar
            barLp = lp
        }
    }

    private fun makeBarButton(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        TextView(service).apply {
            text = label
            textSize = 17f
            maxLines = 1
            gravity = Gravity.CENTER
            minWidth = dp(76)
            minHeight = dp(46)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(
                ContextCompat.getColor(
                    service,
                    if (primary) R.color.text_on_brand else R.color.brand_deep
                )
            )
            background = ContextCompat.getDrawable(
                service,
                if (primary) R.drawable.btn_primary else R.drawable.btn_secondary
            )
            isClickable = true
            isFocusable = false
            setOnClickListener { onClick() }
        }

    private fun barButtonLp(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(dp(4), 0, dp(4), 0)
        return lp
    }

    private fun positionBar(target: Rect?): Int {
        val bar = barView ?: return (service.resources.displayMetrics.heightPixels - dp(170)).coerceAtLeast(dp(60))
        val lp = barLp ?: return (service.resources.displayMetrics.heightPixels - dp(170)).coerceAtLeast(dp(60))
        val screenW = service.resources.displayMetrics.widthPixels
        val screenH = service.resources.displayMetrics.heightPixels
        val estimateW = if (bar.width > 0) bar.width else dp(280)
        val estimateH = if (bar.height > 0) bar.height else dp(60)
        val x = ((screenW - estimateW) / 2).coerceAtLeast(dp(8))
        val bottomY = (screenH - estimateH - dp(110)).coerceAtLeast(dp(60))
        val topY = (statusBarHeight() + dp(14))
        val chosenY = if (target != null && overlapsVertically(target, bottomY, bottomY + estimateH, estimateW, screenW)) {
            topY
        } else {
            bottomY
        }
        if (lp.x != x || lp.y != chosenY) {
            lp.x = x
            lp.y = chosenY
            runCatching { windowManager.updateViewLayout(bar, lp) }
        }
        return chosenY
    }

    private fun overlapsVertically(
        target: Rect,
        barTop: Int,
        barBottom: Int,
        barW: Int,
        screenW: Int
    ): Boolean {
        val barLeft = ((screenW - barW) / 2 - dp(16)).coerceAtLeast(0)
        val barRight = barLeft + barW + dp(32)
        val expanded = Rect(
            target.left - dp(20), target.top - dp(20),
            target.right + dp(20), target.bottom + dp(20)
        )
        return Rect.intersects(expanded, Rect(barLeft, barTop, barRight, barBottom))
    }

    private fun removeWindows() {
        canvasView?.let { runCatching { windowManager.removeView(it) } }
        barView?.let { runCatching { windowManager.removeView(it) } }
        canvasView = null
        barView = null
        canvasLp = null
        barLp = null
        nextButton = null
        prevButton = null
        lastTarget = null
    }

    private fun findTarget(root: AccessibilityNodeInfo?, keywords: List<String>): Rect? {
        if (root == null || keywords.isEmpty()) return null
        val screenW = service.resources.displayMetrics.widthPixels
        val screenH = service.resources.displayMetrics.heightPixels
        val matches = mutableListOf<Rect>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node.packageName?.toString() == service.packageName) return
            val text = node.text?.toString().orEmpty()
            val desc = node.contentDescription?.toString().orEmpty()
            if (keywords.any { k -> text.contains(k, true) || desc.contains(k, true) }) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (!r.isEmpty && r.width() > dp(12) && r.height() > dp(12) &&
                    r.width() < screenW * 0.95f && r.height() < screenH * 0.35f &&
                    r.top >= 0 && r.bottom <= screenH
                ) {
                    matches.add(r)
                }
            }
            for (i in 0 until node.childCount) visit(node.getChild(i))
        }
        visit(root)
        return matches.minByOrNull { it.width().toLong() * it.height().toLong() }
    }

    private fun statusBarHeight(): Int {
        val id = service.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) service.resources.getDimensionPixelSize(id) else dp(24)
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    private companion object {
        const val INITIAL_DELAY_MS = 900L
        const val TICK_MS = 1100L
    }
}

/** 半透明遮罩挖洞并画单行短指令；窗口 FLAG_NOT_TOUCHABLE，洞内洞外点击都能落到真实 App */
private class UsageGuideCanvasView(context: android.content.Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val maskPaint = Paint().apply { color = Color.parseColor("#AD1C221E") }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        color = Color.parseColor("#2F6B52")
    }
    private val outerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.WHITE
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FCFFFFFF")
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22332B")
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 21f, resources.displayMetrics)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private var target: Rect? = null
    private var hint: String = ""
    private var barTopScreen: Int = 0
    private var barBottomScreen: Int = 0

    fun setStep(newTarget: Rect?, newHint: String, barTopY: Int, barBottomY: Int) {
        target = newTarget?.let { Rect(it) }
        hint = newHint
        barTopScreen = barTopY
        barBottomScreen = barBottomY
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val t = target?.let {
            val pad = 8f * density
            RectF(
                it.left - loc[0] - pad,
                it.top - loc[1] - pad,
                it.right - loc[0] + pad,
                it.bottom - loc[1] + pad
            )
        }

        if (t != null) {
            if (t.top > 0f) canvas.drawRect(0f, 0f, w, t.top, maskPaint)
            if (t.bottom < h) canvas.drawRect(0f, t.bottom, w, h, maskPaint)
            if (t.left > 0f) canvas.drawRect(0f, t.top, t.left, t.bottom, maskPaint)
            if (t.right < w) canvas.drawRect(t.right, t.top, w, t.bottom, maskPaint)
        } else {
            canvas.drawRect(0f, 0f, w, h, maskPaint)
        }
        if (t != null) {
            canvas.drawRoundRect(t, 16f * density, 16f * density, borderPaint)
            canvas.drawRoundRect(t, 16f * density, 16f * density, outerBorderPaint)
        }

        drawBubble(canvas, w, h, t)
    }

    private fun drawBubble(canvas: Canvas, w: Float, h: Float, hole: RectF?) {
        if (hint.isEmpty()) return
        val padH = 20f * density
        val padV = 14f * density
        val maxTextW = (w - padH * 2 - 48f * density).toInt().coerceAtLeast(100)
        val textW = textPaint.measureText(hint).toInt().coerceIn(1, maxTextW)
        val layout = StaticLayout.Builder
            .obtain(hint, 0, hint.length, textPaint, textW)
            .setMaxLines(1)
            .setLineSpacing(0f, 1f)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val bw = layout.width + padH * 2
        val bh = layout.height + padV * 2

        val gap = 16f * density
        val canvasTopOffset = run { val a = IntArray(2); getLocationOnScreen(a); a[1] }
        val barAtTop = barTopScreen - canvasTopOffset < h / 2f
        val limitTop = if (barAtTop) (barBottomScreen - canvasTopOffset + gap) else 70f * density
        val rawLimitBottom = if (barAtTop) (h - 70f * density) else (barTopScreen - canvasTopOffset - gap)
        val limitBottom = rawLimitBottom.coerceAtLeast(limitTop + 60f * density)
        var top = if (hole != null) hole.bottom + 18f * density else limitTop + 40f * density
        if (hole != null && top + bh > limitBottom) top = hole.top - 18f * density - bh
        top = top.coerceIn(limitTop, (limitBottom - bh).coerceAtLeast(limitTop))
        val centerX = if (hole != null) hole.centerX() else w / 2f
        val minLeft = 24f * density
        val maxLeft = (w - bw - 24f * density).coerceAtLeast(minLeft)
        val left = (centerX - bw / 2f).coerceIn(minLeft, maxLeft)
        val bubble = RectF(left, top, left + bw, top + bh)
        canvas.drawRoundRect(bubble, 24f * density, 24f * density, bubblePaint)
        canvas.save()
        canvas.translate(left + padH, top + padV)
        layout.draw(canvas)
        canvas.restore()
    }
}

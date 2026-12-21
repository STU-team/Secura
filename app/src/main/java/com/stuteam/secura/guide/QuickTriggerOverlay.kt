package com.stuteam.secura.guide

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.stuteam.secura.flow.GuideState
import com.stuteam.secura.guard.GuardController
import com.stuteam.secura.screen.ScreenEnvironment

/**
 * 屏幕右侧常驻的安引悬浮球：ColorOS 不允许无障碍服务过滤音量键，
 * 语音不方便喊时，点一下悬浮球就能手动进入引导。引导期间自动隐藏。
 */
class QuickTriggerOverlay(
    private val context: Context,
    private var screen: ScreenEnvironment?
) : GuardController.Listener {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density
    private var ball: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var downRawY = 0f
    private var startY = 0
    private var moved = false

    init {
        GuardController.addListener(this)
    }

    fun attach() {
        if (GuardController.state == GuideState.IDLE) show()
    }

    fun updateScreen(environment: ScreenEnvironment) {
        screen = environment
        position()
    }

    fun release() {
        GuardController.removeListener(this)
        hide()
    }

    override fun onGuardStateChanged(state: GuideState, trigger: GuardController.Trigger) {
        if (state == GuideState.IDLE) show() else hide()
    }

    private fun show() {
        if (ball != null || GuardController.state != GuideState.IDLE) return
        val size = (52 * density).toInt()
        val view = TextView(context).apply {
            text = "安引"
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(230, 47, 122, 98))
                setStroke((1.5f * density).toInt(), Color.argb(220, 255, 255, 255))
            }
            alpha = 0.92f
            contentDescription = "打开安引引导"
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }
        val lp = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val screenWidth = screen?.widthPx ?: context.resources.displayMetrics.widthPixels
        val screenHeight = screen?.heightPx ?: context.resources.displayMetrics.heightPixels
        val navBar = screen?.navBarHeightPx ?: 0
        val statusBar = screen?.statusBarHeightPx ?: 0
        lp.x = (screenWidth - size - (4 * density).toInt()).coerceAtLeast(0)
        lp.y = (screenHeight * 0.58f).toInt().coerceIn(statusBar, (screenHeight - navBar - size - statusBar).coerceAtLeast(statusBar))

        val touchSlop = (8 * density).toInt()
        view.setOnTouchListener { _, event ->
            val lpNow = params ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawY = event.rawY
                    startY = lpNow.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = (event.rawY - downRawY).toInt()
                    if (kotlin.math.abs(dy) > touchSlop) moved = true
                    if (moved) {
                        val screenHeight = screen?.heightPx ?: context.resources.displayMetrics.heightPixels
                        val navBar = screen?.navBarHeightPx ?: 0
                        val statusBar = screen?.statusBarHeightPx ?: 0
                        lpNow.y = (startY + dy).coerceIn(statusBar, (screenHeight - navBar - size - statusBar).coerceAtLeast(statusBar))
                        runCatching { windowManager.updateViewLayout(view, lpNow) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && GuardController.state == GuideState.IDLE) {
                        GuardController.enter(GuardController.Trigger.MANUAL)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> true
                else -> false
            }
        }

        runCatching { windowManager.addView(view, lp) }
            .onSuccess {
                ball = view
                params = lp
            }
            .onFailure { Log.w(TAG, "quick trigger add failed", it) }
    }

    private fun position() {
        val view = ball ?: return
        val lp = params ?: return
        val width = view.width.takeIf { it > 0 } ?: view.measuredWidth
        val height = view.height.takeIf { it > 0 } ?: view.measuredHeight
        if (width <= 0 || height <= 0) return
        val screenWidth = screen?.widthPx ?: context.resources.displayMetrics.widthPixels
        val screenHeight = screen?.heightPx ?: context.resources.displayMetrics.heightPixels
        val navBar = screen?.navBarHeightPx ?: 0
        val statusBar = screen?.statusBarHeightPx ?: 0
        lp.x = (screenWidth - width - (4 * density).toInt()).coerceAtLeast(0)
        lp.y = lp.y.coerceIn(statusBar, (screenHeight - navBar - height - statusBar).coerceAtLeast(statusBar))
        runCatching { windowManager.updateViewLayout(view, lp) }
    }

    private fun hide() {
        val view = ball ?: return
        runCatching { windowManager.removeView(view) }
        ball = null
        params = null
    }

    private companion object {
        const val TAG = "Secura"
    }
}
package com.stuteam.secura.floating

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Toast
import com.stuteam.secura.R
import com.stuteam.secura.flow.GuideState
import com.stuteam.secura.guard.GuardController
import kotlin.math.roundToInt

/** 把悬浮按钮挂到无障碍层，负责拖动、吸边、位置记忆与护航态外观 */
class FloatingEntryManager(private val context: Context) : GuardController.Listener {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val density = context.resources.displayMetrics.density

    private var entry: FloatingEntryView? = null
    private var params: WindowManager.LayoutParams? = null
    private var snapAnimator: ValueAnimator? = null

    private var screenWidth = 0
    private var screenHeight = 0
    private var size = 0
    private var margin = 0

    val isShown: Boolean
        get() = entry != null

    fun show() {
        if (entry != null) return
        refreshMetrics()

        val view = FloatingEntryView(context)
        view.callback = object : FloatingEntryView.Callback {
            override fun onTap() {
                GuardController.toggle(GuardController.Trigger.FLOATING_BUTTON)
            }

            override fun onDragBy(dx: Float, dy: Float) = moveBy(dx, dy)

            override fun onDragEnd() = snapToEdge()
        }

        val lp = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(KEY_X, screenWidth - size - margin)
            y = prefs.getInt(KEY_Y, screenHeight / 2)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
        }
        clamp(lp)

        try {
            windowManager.addView(view, lp)
        } catch (e: Exception) {
            return
        }

        entry = view
        params = lp
        view.setGuarding(GuardController.isGuarding)
        GuardController.addListener(this)
    }

    fun hide() {
        GuardController.removeListener(this)
        snapAnimator?.cancel()
        val view = entry ?: return
        runCatching { windowManager.removeView(view) }
        entry = null
        params = null
    }

    /** 旋转或分屏后重新贴边，避免按钮留在屏幕外 */
    fun onScreenChanged() {
        refreshMetrics()
        val view = entry ?: return
        val lp = params ?: return
        clamp(lp)
        runCatching { windowManager.updateViewLayout(view, lp) }
    }

    override fun onGuardStateChanged(state: GuideState, trigger: GuardController.Trigger) {
        entry?.setGuarding(state == GuideState.GUIDING)
        if (state == GuideState.GUIDING || state == GuideState.IDLE) {
            val text = if (state == GuideState.GUIDING) {
                R.string.floating_enter_hint
            } else {
                R.string.floating_exit_hint
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshMetrics() {
        val metrics = context.resources.displayMetrics
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        size = (FloatingEntryView.DIAMETER_DP * density).toInt()
        margin = (8 * density).toInt()
    }

    private fun moveBy(dx: Float, dy: Float) {
        val view = entry ?: return
        val lp = params ?: return
        lp.x = (lp.x + dx).roundToInt()
        lp.y = (lp.y + dy).roundToInt()
        clamp(lp)
        runCatching { windowManager.updateViewLayout(view, lp) }
    }

    private fun clamp(lp: WindowManager.LayoutParams) {
        val maxX = (screenWidth - size - margin).coerceAtLeast(margin)
        val maxY = (screenHeight - size - margin).coerceAtLeast(margin)
        lp.x = lp.x.coerceIn(margin, maxX)
        lp.y = lp.y.coerceIn(margin, maxY)
    }

    private fun snapToEdge() {
        val view = entry ?: return
        val lp = params ?: return
        val target = if (lp.x + size / 2 < screenWidth / 2) {
            margin
        } else {
            screenWidth - size - margin
        }

        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(lp.x, target).apply {
            duration = SNAP_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                lp.x = it.animatedValue as Int
                clamp(lp)
                runCatching { windowManager.updateViewLayout(view, lp) }
            }
            start()
        }
        prefs.edit().putInt(KEY_X, target).putInt(KEY_Y, lp.y).apply()
    }

    private companion object {
        const val PREFS = "floating_entry"
        const val KEY_X = "last_x"
        const val KEY_Y = "last_y"
        const val SNAP_MS = 180L
    }
}

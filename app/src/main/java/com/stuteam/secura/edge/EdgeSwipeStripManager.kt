package com.stuteam.secura.edge

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.Toast
import com.stuteam.secura.R
import com.stuteam.secura.flow.GuideState
import com.stuteam.secura.guard.GuardController

/** 把极细感应条挂到无障碍层，负责右侧内滑唤起与护航态下的外观 */
class EdgeSwipeStripManager(private val context: Context) : GuardController.Listener {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = context.resources.displayMetrics.density

    private var strip: EdgeSwipeStripView? = null
    private var params: WindowManager.LayoutParams? = null
    private var pulse: ValueAnimator? = null

    private var screenWidth = 0
    private var screenHeight = 0
    private var stripWidth = 0
    private var stripHeight = 0

    val isShown: Boolean
        get() = strip != null

    fun show() {
        if (strip != null) return
        refreshMetrics()

        val view = EdgeSwipeStripView(context)
        view.callback = object : EdgeSwipeStripView.Callback {
            override fun onSwipeIn() {
                GuardController.toggle(GuardController.Trigger.EDGE_SWIPE)
            }

            override fun onTap() {
                GuardController.toggle(GuardController.Trigger.EDGE_SWIPE)
            }
        }

        val lp = WindowManager.LayoutParams(
            stripWidth,
            stripHeight,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth - stripWidth
            y = (screenHeight - stripHeight) / 2
        }

        try {
            windowManager.addView(view, lp)
        } catch (e: Exception) {
            return
        }

        strip = view
        params = lp
        view.setGuarding(GuardController.isGuarding)
        GuardController.addListener(this)
        if (GuardController.isGuarding) startPulse()
    }

    fun hide() {
        GuardController.removeListener(this)
        stopPulse()
        val view = strip ?: return
        runCatching { windowManager.removeView(view) }
        strip = null
        params = null
    }

    fun onScreenChanged() {
        refreshMetrics()
        val view = strip ?: return
        val lp = params ?: return
        lp.width = stripWidth
        lp.height = stripHeight
        lp.x = screenWidth - stripWidth
        lp.y = (screenHeight - stripHeight) / 2
        runCatching { windowManager.updateViewLayout(view, lp) }
    }

    override fun onGuardStateChanged(state: GuideState, trigger: GuardController.Trigger) {
        val view = strip ?: return
        val guarding = state == GuideState.GUIDING
        view.setGuarding(guarding)
        if (guarding) startPulse() else stopPulse()
        if (trigger == GuardController.Trigger.EDGE_SWIPE ||
            trigger == GuardController.Trigger.VOLUME_KEY
        ) {
            val text = if (guarding) R.string.wake_enter_hint else R.string.wake_exit_hint
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshMetrics() {
        val metrics = context.resources.displayMetrics
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        stripWidth = (EdgeSwipeStripView.STRIP_DP * density).toInt()
        stripHeight = (screenHeight * STRIP_HEIGHT_RATIO).toInt()
    }

    private fun startPulse() {
        stopPulse()
        pulse = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener { strip?.pulse(it.animatedValue as Float) }
            start()
        }
    }

    private fun stopPulse() {
        pulse?.cancel()
        pulse = null
    }

    private companion object {
        const val STRIP_HEIGHT_RATIO = 0.64f
    }
}

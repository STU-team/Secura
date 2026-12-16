package com.stuteam.secura.guide

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.view.WindowManager
import com.stuteam.secura.R
import com.stuteam.secura.flow.GuideState
import com.stuteam.secura.guard.GuardController

/** 把引导层挂到无障碍层，随护航态出现与消失 */
class GuideOverlayManager(private val context: Context) : GuardController.Listener {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var view: GuideOverlayView? = null
    private var params: WindowManager.LayoutParams? = null

    init {
        GuardController.addListener(this)
    }

    val isShown: Boolean
        get() = view != null

    fun show(hint: String, target: Rect?) {
        val existing = view
        if (existing != null) {
            existing.setStep(target, hint)
            return
        }

        val overlay = GuideOverlayView(context)
        overlay.setStep(target, hint)

        // 不接收触摸，老人仍然能点到下面的真实按钮
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        try {
            windowManager.addView(overlay, lp)
        } catch (e: Exception) {
            return
        }
        view = overlay
        params = lp
    }

    fun update(hint: String, target: Rect?) {
        view?.setStep(target, hint)
    }

    fun hide() {
        val overlay = view ?: return
        runCatching { windowManager.removeView(overlay) }
        view = null
        params = null
    }

    fun release() {
        hide()
        GuardController.removeListener(this)
    }

    override fun onGuardStateChanged(state: GuideState, trigger: GuardController.Trigger) {
        if (state == GuideState.GUIDING) {
            show(context.getString(R.string.guide_demo_hint), demoRect())
        } else {
            hide()
        }
    }

    // 识别模块接入前的示例高亮，位置取屏幕中部，长度随屏幕宽度变化
    private fun demoRect(): Rect {
        val metrics = context.resources.displayMetrics
        val halfWidth = (metrics.widthPixels * 0.24f).toInt()
        val halfHeight = (metrics.widthPixels * 0.10f).toInt()
        val centerY = metrics.heightPixels / 2
        return Rect(
            metrics.widthPixels / 2 - halfWidth,
            centerY - halfHeight,
            metrics.widthPixels / 2 + halfWidth,
            centerY + halfHeight
        )
    }
}

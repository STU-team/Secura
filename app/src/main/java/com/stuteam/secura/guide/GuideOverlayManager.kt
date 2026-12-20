package com.stuteam.secura.guide

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import com.stuteam.secura.R
import com.stuteam.secura.flow.GuideState
import com.stuteam.secura.guard.GuardController
import com.stuteam.secura.screen.ScreenEnvironment

/** 把引导层挂到无障碍层，随护航态出现与消失 */
class GuideOverlayManager(
    private val context: Context,
    private var screen: ScreenEnvironment? = null
) : GuardController.Listener {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var view: GuideOverlayView? = null
    private var params: WindowManager.LayoutParams? = null

    // 退出按钮单独一个窗口，尺寸只占按钮本身，页面其它位置照样能点
    private var exitView: View? = null
    private var exitParams: WindowManager.LayoutParams? = null

    private var lastHint = ""
    private var lastTarget: Rect? = null

    private val density = context.resources.displayMetrics.density
    // 与顶部状态条同一条带子，右侧留同样宽的边
    private val sideMargin = (16 * density).toInt()
    private val topMargin = (8 * density).toInt()

    init {
        GuardController.addListener(this)
    }

    val isShown: Boolean
        get() = view != null

    fun show(hint: String, target: Rect?) {
        lastHint = hint
        lastTarget = target

        val existing = view
        if (existing != null) {
            existing.setStep(target, hint)
            showExit()
            return
        }

        val overlay = GuideOverlayView(context)
        applySafeArea(overlay)
        overlay.setStatus(context.getString(R.string.guide_status_checking))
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
        showExit()
    }

    fun update(hint: String, target: Rect?) {
        lastHint = hint
        lastTarget = target
        view?.setStep(target, hint)
    }

    /** 顶部状态条文字，认出这一页之前和之后都靠它说明现在在做什么 */
    /** 截图瞬间不把 Secura 自身遮罩和文字写入识别输入。 */
    fun setCaptureVisible(visible: Boolean) {
        val alpha = if (visible) 1f else 0f
        view?.alpha = alpha
        exitView?.alpha = alpha
    }

    fun updateStatus(status: String) {
        view?.setStatus(status)
    }

    /** 旋转、分屏或状态栏变化后重新取安全区，正在显示的引导同步刷新 */
    fun updateScreen(environment: ScreenEnvironment) {
        screen = environment
        val existing = view
        if (existing != null) {
            applySafeArea(existing)
            existing.setStep(lastTarget, lastHint)
        }
        // 退出按钮跟着挪，横屏后不会停在屏幕外
        val button = exitView
        val lp = exitParams
        if (button != null && lp != null) {
            lp.x = (environment.widthPx - button.width - sideMargin).coerceAtLeast(0)
            lp.y = topMargin
            runCatching { windowManager.updateViewLayout(button, lp) }
        }
    }

    fun hide() {
        val overlay = view ?: return
        runCatching { windowManager.removeView(overlay) }
        view = null
        params = null
        hideExit()
    }

    fun release() {
        hide()
        GuardController.removeListener(this)
    }

    override fun onGuardStateChanged(state: GuideState, trigger: GuardController.Trigger) {
        if (state == GuideState.GUIDING) {
            show("", null)
        } else {
            hide()
        }
    }

    private fun showExit() {
        if (exitView != null) return

        val themed = ContextThemeWrapper(context, R.style.Theme_Secura)
        val button = LayoutInflater.from(themed).inflate(R.layout.overlay_exit, null)
        button.findViewById<Button>(R.id.guideExit).setOnClickListener {
            GuardController.exit()
        }

        // 放在顶部右侧，跟状态条同一行：键盘弹出时不会压到键盘上，也不跟系统三键抢位置
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START

        try {
            windowManager.addView(button, lp)
        } catch (e: Exception) {
            return
        }
        exitView = button
        exitParams = lp

        // 加进窗口后才有真实宽度，这时再按屏幕宽度对齐到右边；纵向与状态条同高
        val width = screen?.widthPx ?: context.resources.displayMetrics.widthPixels
        lp.x = (width - button.width - sideMargin).coerceAtLeast(0)
        lp.y = topMargin
        runCatching { windowManager.updateViewLayout(button, lp) }
    }

    private fun hideExit() {
        val button = exitView ?: return
        runCatching { windowManager.removeView(button) }
        exitView = null
        exitParams = null
    }

    private fun applySafeArea(overlay: GuideOverlayView) {
        val environment = screen
        overlay.setSafeArea(
            environment?.statusBarHeightPx ?: 0,
            environment?.navBarHeightPx ?: 0,
            environment?.heightPx ?: 0
        )
    }
}

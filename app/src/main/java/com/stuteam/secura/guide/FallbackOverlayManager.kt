package com.stuteam.secura.guide

import android.content.Context
import android.graphics.PixelFormat
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import com.stuteam.secura.R
import com.stuteam.secura.guard.GuardController

/** 兜底提示：认不出这一页时只给文字和退出路径，不画任何高亮 */
class FallbackOverlayManager(private val context: Context) {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var view: View? = null
    private var params: WindowManager.LayoutParams? = null

    fun show(message: String? = null) {
        val text = message ?: context.getString(R.string.fallback_message)
        val existing = view
        if (existing != null) {
            existing.findViewById<TextView>(R.id.fallbackMessage).text = text
            return
        }

        // 兜底态先退出引导，避免遮罩和高亮同时留在屏幕上
        GuardController.exit()

        val themed = ContextThemeWrapper(context, R.style.Theme_Secura)
        val root = LayoutInflater.from(themed).inflate(R.layout.overlay_fallback, null)
        root.findViewById<TextView>(R.id.fallbackMessage).text = text
        root.findViewById<Button>(R.id.fallbackOk).setOnClickListener { hide() }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )

        try {
            windowManager.addView(root, lp)
        } catch (e: Exception) {
            return
        }
        view = root
        params = lp
    }

    fun showWaiting() {
        show(context.getString(R.string.fallback_waiting))
    }

    fun hide() {
        val root = view ?: return
        runCatching { windowManager.removeView(root) }
        view = null
        params = null
    }
}

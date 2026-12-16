package com.stuteam.secura.guide

import android.content.Context
import android.graphics.PixelFormat
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import com.stuteam.secura.R
import com.stuteam.secura.flow.GuideState
import com.stuteam.secura.guard.GuardController

/** 风险态：整页拦住，只留说明、求助、退出，不出现任何点击引导 */
class RiskOverlayManager(private val context: Context) : GuardController.Listener {

    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    private var view: View? = null
    private var params: WindowManager.LayoutParams? = null

    init {
        GuardController.addListener(this)
    }

    fun show(reason: String) {
        val existing = view
        if (existing != null) {
            existing.findViewById<TextView>(R.id.riskReason).text = reason
            return
        }

        val themed = ContextThemeWrapper(context, R.style.Theme_Secura)
        val root = LayoutInflater.from(themed).inflate(R.layout.overlay_risk, null)
        root.findViewById<TextView>(R.id.riskReason).text = reason
        root.findViewById<Button>(R.id.riskExit).setOnClickListener {
            GuardController.exit()
        }
        root.findViewById<Button>(R.id.riskHelp).setOnClickListener {
            Toast.makeText(context, R.string.risk_help_hint, Toast.LENGTH_SHORT).show()
        }

        // 可触摸，直接把下面的页面挡住，避免老人误触付款按钮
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

    fun hide() {
        val root = view ?: return
        runCatching { windowManager.removeView(root) }
        view = null
        params = null
    }

    fun release() {
        hide()
        GuardController.removeListener(this)
    }

    override fun onGuardStateChanged(state: GuideState, trigger: GuardController.Trigger) {
        if (state == GuideState.BLOCKED) {
            show(GuardController.blockReason ?: context.getString(R.string.risk_default_reason))
        } else {
            hide()
        }
    }
}

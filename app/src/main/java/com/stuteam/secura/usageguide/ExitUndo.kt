package com.stuteam.secura.usageguide

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

internal data class ExitWindow(val app: String, val id: Int, val start: Long) {
    fun accepts(pkg: String?, window: Int?, now: Long, unlocked: Boolean) =
        unlocked && id >= 0 && app.isNotBlank() && pkg == app && window == id &&
            now - start in 0L until 15_000L
}

/** Only the lesson in the same unlocked window can be resumed. No text or coordinates saved. */
internal class ExitUndo(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(WindowManager::class.java)
    private var bar: LinearLayout? = null
    val active get() = bar != null

    fun clear() {
        handler.removeCallbacksAndMessages(null)
        bar?.let { runCatching { wm.removeViewImmediate(it) } }
        bar = null
    }

    fun offer(allowed: Set<String>, resume: () -> Unit, end: () -> Unit) {
        clear()
        val root = service.rootInActiveWindow ?: return end()
        val pkg = root.packageName?.toString() ?: return end()
        if (pkg !in allowed) return end()
        val ticket = ExitWindow(pkg, root.windowId, SystemClock.elapsedRealtime())
        fun valid(): Boolean {
            val current = service.rootInActiveWindow
            return ticket.accepts(current?.packageName?.toString(), current?.windowId,
                SystemClock.elapsedRealtime(), service.getSystemService(PowerManager::class.java).isInteractive &&
                    !service.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        }
        if (!valid()) return end()
        val density = service.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val row = LinearLayout(service)
        fun button(label: String, primary: Boolean, action: () -> Unit) {
            val text = TextView(service).apply {
                this.text = label
                textSize = 20f
                gravity = Gravity.CENTER
                minHeight = dp(56)
                setPadding(dp(6), dp(6), dp(6), dp(6))
                setTextColor(if (primary) Color.WHITE else Color.rgb(22, 69, 50))
                background = GradientDrawable().apply {
                    cornerRadius = dp(22).toFloat()
                    setColor(if (primary) Color.rgb(22, 76, 55) else Color.WHITE)
                    setStroke(dp(1), Color.rgb(22, 76, 55))
                }
                setOnClickListener {
                    if (bar === row) {
                        clear()
                        if (primary && valid()) action() else end()
                    }
                }
            }
            row.addView(text, LinearLayout.LayoutParams(0, -2, if (primary) 1.6f else 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            })
        }
        button("继续跟练", true, resume)
        button("结束", false, end)
        val params = WindowManager.LayoutParams(
            minOf(dp(320), service.resources.displayMetrics.widthPixels - dp(16)),
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = dp(12) }
        if (runCatching { wm.addView(row, params) }.isFailure) return end()
        bar = row
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (bar !== row) return
                if (!valid()) {
                    clear()
                    end()
                } else handler.postDelayed(this, 500L)
            }
        }, 500L)
    }
}

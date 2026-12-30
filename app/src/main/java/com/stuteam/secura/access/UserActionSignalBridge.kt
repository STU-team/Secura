package com.stuteam.secura.access

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

/** 把系统无障碍事件与阻挡窗误触统一转为脱敏 UserActionSignal */
class UserActionSignalBridge(private val ownPackage: String) {
    private val engine = UserActionSignalEngine(ownPackage)
    private val recent = ArrayList<UserActionSignal>()
    var onSignal: ((UserActionSignal) -> Unit)? = null

    val recentSignals: List<UserActionSignal>
        get() = synchronized(recent) { recent.toList() }

    fun averageLatencyMs(): Double = engine.averageLatencyMs()

    fun clear() {
        synchronized(recent) { recent.clear() }
        engine.reset()
    }

    fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val info = event ?: return
        val pkg = info.packageName?.toString().orEmpty()
        if (pkg == ownPackage) return
        val kind = when (info.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> ActionSignalKind.CLICK
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> ActionSignalKind.LONG_PRESS
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> ActionSignalKind.SCROLL
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> ActionSignalKind.WINDOW_CHANGED
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> ActionSignalKind.CONTENT_CHANGED
            else -> return
        }
        var cx = 0
        var cy = 0
        var cls = info.className?.toString().orEmpty()
        var text = ""
        var desc = ""
        var password = false
        runCatching {
            val src = info.source ?: return@runCatching
            val r = Rect()
            src.getBoundsInScreen(r)
            if (!r.isEmpty) {
                cx = r.centerX()
                cy = r.centerY()
            }
            if (src.className != null) cls = src.className.toString()
            password = src.isPassword
            val editable = src.isEditable
            val sensitive = com.stuteam.secura.permission.GuidePrivacyPolicy.isSensitiveInput(
                src.isPassword, editable, cls, src.viewIdResourceName.orEmpty(),
                src.hintText?.toString().orEmpty()
            )
            password = password || sensitive
            if (!password) {
                // A-24：普通可编辑输入框也不读取 src.text（可能是验证码或身份证号），只取非敏感描述
                text = if (editable) "" else src.text?.toString().orEmpty()
                desc = if (editable) "" else src.contentDescription?.toString().orEmpty()
            }
        }
        val now = SystemClock.uptimeMillis()
        val signal = engine.process(
            RawActionEvent(
                kind = kind, packageName = pkg, windowId = info.windowId, className = cls,
                text = text, contentDescription = desc, password = password,
                centerX = cx, centerY = cy, eventTimeMs = info.eventTime, receivedAtMs = now
            ),
            now
        ) ?: return
        dispatch(signal)
    }

    fun onShieldTouch(x: Int, y: Int, eventTimeMs: Long) {
        val now = SystemClock.uptimeMillis()
        val signal = engine.process(
            RawActionEvent(
                kind = ActionSignalKind.SHIELD_OUTSIDE_TOUCH, packageName = "", windowId = -1,
                className = "ShieldWindow", text = "", contentDescription = "", password = false,
                centerX = x, centerY = y, eventTimeMs = eventTimeMs, receivedAtMs = now
            ),
            now
        ) ?: return
        dispatch(signal)
    }

    private fun dispatch(signal: UserActionSignal) {
        synchronized(recent) {
            recent.add(signal)
            while (recent.size > 30) recent.removeAt(0)
        }
        onSignal?.invoke(signal)
    }
}

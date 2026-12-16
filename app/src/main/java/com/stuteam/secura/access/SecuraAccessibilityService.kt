package com.stuteam.secura.access

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.stuteam.secura.R
import com.stuteam.secura.capture.PageSnapshotCollector
import com.stuteam.secura.capture.RecognitionRequester
import com.stuteam.secura.capture.RecognitionResultJson
import com.stuteam.secura.floating.FloatingEntryManager
import com.stuteam.secura.guard.GuardController
import com.stuteam.secura.guide.FallbackOverlayManager
import com.stuteam.secura.guide.GuideOverlayManager
import com.stuteam.secura.guide.RiskOverlayManager
import com.stuteam.secura.screen.ScreenEnvironment
import com.stuteam.secura.screen.ScreenEnvironmentReader

/** 无障碍服务：承载悬浮按钮、按键唤起，并把页面快照交给识别层 */
class SecuraAccessibilityService : AccessibilityService() {

    private var floating: FloatingEntryManager? = null
    private var overlay: GuideOverlayManager? = null
    private var risk: RiskOverlayManager? = null
    private var fallback: FallbackOverlayManager? = null
    private var volumeKey: VolumeKeyTrigger? = null
    private var recognizer: RecognitionRequester? = null

    private var screen: ScreenEnvironment? = null
    private var lastPackage = ""
    private var lastTurnAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        screen = ScreenEnvironmentReader.read(this)
        floating = FloatingEntryManager(this).also { it.show() }
        overlay = GuideOverlayManager(this, screen)
        risk = RiskOverlayManager(this)
        fallback = FallbackOverlayManager(this)
        volumeKey = VolumeKeyTrigger(this)
        Log.d(TAG, "screen " + screen?.toJson())
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val info = event ?: return
        if (info.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val pkg = info.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName) return

        // 同一页面的连续事件合并，避免刷屏
        val now = SystemClock.uptimeMillis()
        if (pkg == lastPackage && now - lastTurnAt < THROTTLE_MS) return
        lastPackage = pkg
        lastTurnAt = now

        val current = ScreenEnvironmentReader.read(this)
        screen = current
        val snapshot = PageSnapshotCollector.collect(rootInActiveWindow, pkg)
        Log.d(TAG, "page " + snapshot.toJson())

        val result = recognizer?.recognize(snapshot, current)
        Log.d(TAG, "result " + RecognitionResultJson.of(result))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val current = ScreenEnvironmentReader.read(this)
        screen = current
        floating?.onScreenChanged()
        overlay?.updateScreen(current)
        Log.d(TAG, "screen-changed " + current.toJson())
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = volumeKey?.onKeyEvent(event) ?: false

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        release()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    val latestScreen: ScreenEnvironment?
        get() = screen

    val isFloatingVisible: Boolean
        get() = floating?.isShown == true

    fun setFloatingVisible(visible: Boolean) {
        val manager = floating ?: return
        if (visible) manager.show() else manager.hide()
    }

    fun setRecognizer(requester: RecognitionRequester?) {
        recognizer = requester
    }

    /** 识别层接入前的风险态自检入口 */
    fun previewRisk() {
        GuardController.block(getString(R.string.risk_preview_reason))
    }

    /** 兜底态自检入口 */
    fun previewFallback() {
        fallback?.show()
    }

    private fun release() {
        fallback?.hide()
        fallback = null
        risk?.release()
        risk = null
        overlay?.release()
        overlay = null
        floating?.hide()
        floating = null
        volumeKey = null
        recognizer = null
        instance = null
    }

    companion object {
        private const val TAG = "Secura"
        private const val THROTTLE_MS = 300L

        @Volatile
        var instance: SecuraAccessibilityService? = null
            private set
    }
}

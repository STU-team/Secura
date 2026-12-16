package com.stuteam.secura.access

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.stuteam.secura.floating.FloatingEntryManager

/** 无障碍服务：承载悬浮按钮与音量键唤起，A-4 起在此读取页面控件 */
class SecuraAccessibilityService : AccessibilityService() {

    private var floating: FloatingEntryManager? = null
    private var volumeKey: VolumeKeyTrigger? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        floating = FloatingEntryManager(this).also { it.show() }
        volumeKey = VolumeKeyTrigger(this)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = volumeKey?.onKeyEvent(event) ?: false

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        floating?.onScreenChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        release()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    val isFloatingVisible: Boolean
        get() = floating?.isShown == true

    fun setFloatingVisible(visible: Boolean) {
        val manager = floating ?: return
        if (visible) manager.show() else manager.hide()
    }

    private fun release() {
        floating?.hide()
        floating = null
        volumeKey = null
        instance = null
    }

    companion object {
        @Volatile
        var instance: SecuraAccessibilityService? = null
            private set
    }
}

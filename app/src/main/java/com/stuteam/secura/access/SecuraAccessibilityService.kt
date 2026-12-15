package com.stuteam.secura.access

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/** 无障碍服务占位，A-4 起在此接入页面控件读取，当前只用于权限检测 */
class SecuraAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit
}

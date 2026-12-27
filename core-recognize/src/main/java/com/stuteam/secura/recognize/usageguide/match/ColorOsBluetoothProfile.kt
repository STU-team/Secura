package com.stuteam.secura.recognize.usageguide.match

import com.stuteam.secura.recognize.PageNode

internal object ColorOsBluetoothProfile {
    private const val settingsPackage = "com.coloros.wirelesssettings"
    private const val switchId = "$settingsPackage:id/switchWidget"

    fun withSwitchState(activePackage: String, node: PageNode): PageNode {
        if (activePackage != settingsPackage || node.resourceId != switchId ||
            node.className != "android.widget.Switch" || node.checkable || node.password
        ) return node

        // 某些 ColorOS 版本不提供 checkable，但会通过无障碍描述报告开关状态。
        val labels = setOf(node.text.normalized(), node.desc.normalized())
        val off = "关闭" in labels
        val on = "开启" in labels
        if (off == on) return node
        return node.copy(checkable = true, checked = on)
    }
}

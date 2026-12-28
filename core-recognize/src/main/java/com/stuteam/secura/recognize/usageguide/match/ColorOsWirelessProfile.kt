package com.stuteam.secura.recognize.usageguide.match

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.ScreenRect

/** 两项设置复用同一页面和同一个开关 ID，必须先核对页面标题。 */
object ColorOsWirelessProfile {
    const val PACKAGE = "com.coloros.wirelesssettings"
    const val SWITCH = "$PACKAGE:id/switchWidget"
    const val WIFI = "sys_wifi"
    const val BLUETOOTH = "sys_bluetooth"

    fun handles(id: String) = id == WIFI || id == BLUETOOTH

    fun rowIcon(id: String): String = when (id) {
        WIFI -> "$PACKAGE:id/signal"
        BLUETOOTH -> "android:id/icon"
        else -> error("非无线设置课程")
    }

    // 只围住连续可见的行。列表中间有其它按钮时不把它们合并到高亮区。
    fun choices(rows: List<ScreenRect>, screen: ScreenRect): ScreenRect? {
        val visible = rows.mapNotNull { it.intersect(screen) }.distinct().sortedBy { it.top }
        val first = visible.firstOrNull() ?: return null
        if (visible.zipWithNext().any { (a, b) -> b.top != a.bottom }) return null
        return ScreenRect(visible.maxOf { it.left }, first.top, visible.minOf { it.right }, visible.last().bottom)
            .takeIf { it.left < it.right }
    }

    fun withSwitchState(activePackage: String, node: PageNode): PageNode {
        if (activePackage != PACKAGE || node.resourceId != SWITCH ||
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

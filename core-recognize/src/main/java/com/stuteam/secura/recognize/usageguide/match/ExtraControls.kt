package com.stuteam.secura.recognize.usageguide.match

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.StepResolution

/** 对独立模式给出操作提示，不把录像算作完成拍照，也不读取媒体文件。 */
internal object ExtraControls {
    private val counter = Regex("""(?:\d{1,2}:)?\d{2}:\d{2}""")

    fun camera(snapshot: PageSnapshot, screen: ScreenRect, base: StepResolution): StepResolution? {
        if (snapshot.packageName != "com.oppo.camera") return null
        val nodes = activeNodes(snapshot).filter { it.enabled && !it.password && it.bounds.intersect(screen) != null }
        fun PageNode.label() = text.ifBlank { desc }.trim()
        val video = nodes.any { it.label() in setOf("视频","录像") && (it.selected || it.className == "android.view.View") }
        val stop = nodes.filter { it.label() in setOf("停止录像", "结束录像", "停止录制") && it.clickable }
        val ticking = nodes.any { counter.matches(it.label()) }
        val recording = ticking || nodes.any { it.label() in setOf("暂停录像","继续录像","录制中") }
        if (!video && !(recording && stop.isNotEmpty())) return null
        if (nodes.map { it.window }.distinct().size != 1) return null
        val control = if (recording) stop.singleOrNull() else nodes.singleOrNull {
            it.clickable && it.label() in setOf("开始录像", "开始录制")
        }
        val rect = control?.bounds?.intersect(screen)
        val hint = when {
            recording && rect != null -> "录好后点停止录像"
            recording -> "录像中，录好后请停止"
            rect != null -> "征得同意后点开始录像"
            else -> "录像模式，拍照请切回照片"
        }
        return base.copy(targetFound = rect != null, targetRect = rect, actionHint = hint,
            actionType = ActionType.TAP, actionPoint = rect?.center())
    }

    fun timeWheel(snapshot: PageSnapshot, screen: ScreenRect, base: StepResolution): StepResolution? {
        val nodes = activeNodes(snapshot).filter { it.enabled && !it.password && it.bounds.intersect(screen) != null }
        if (nodes.map { it.window }.distinct().size != 1 ||
            nodes.none { it.text.trim() in setOf("选择时间","开始时间","设置时间") }) return null
        fun wheel(name: String) = nodes.singleOrNull {
            it.className.endsWith("NumberPicker") && it.resourceId.substringAfterLast('/') == name && it.scrollable
        }?.bounds?.intersect(screen)
        val hour = wheel("hour") ?: return null
        val minute = wheel("minute") ?: return null
        if (hour.intersect(minute) != null || maxOf(hour.top,minute.top) >= minOf(hour.bottom,minute.bottom)) return null
        return base.copy(pageMatched = true, targetFound = true, actionType = ActionType.SWIPE,
            targetRect = ScreenRect(minOf(hour.left,minute.left), minOf(hour.top,minute.top),
                maxOf(hour.right,minute.right), maxOf(hour.bottom,minute.bottom)),
            actionHint = "上下滑动选择小时和分钟")
    }
}

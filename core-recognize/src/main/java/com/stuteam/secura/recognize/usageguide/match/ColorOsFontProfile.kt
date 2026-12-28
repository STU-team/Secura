package com.stuteam.secura.recognize.usageguide.match

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.usageguide.model.PageCondition
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.TargetSelector
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep

/** 字体页特征与 RMX3121 / ColorOS 11.1 实测一致时启用。 */
internal object ColorOsFontProfile {
    const val packageName = "com.android.settings"
    private const val fontValueId = "$packageName:id/current_font_value"
    private const val applyId = "$packageName:id/apply_change"
    private const val fontSliderId = "$packageName:id/font_seek_bar"

    fun matches(step: UsageGuideStep, slider: PageNode): Boolean =
        step.id == "increase_font_size" && slider.parentResourceId == fontSliderId &&
            slider.className == "com.color.support.widget.seekbar.ColorSectionSeekBar"

    private val displayPage = PageCondition(
        packages = listOf(packageName),
        allTexts = listOf("显示与亮度"),
        anyMarkers = listOf("自动息屏", "自动调节亮度", "屏幕色温调节"),
        forbiddenTexts = listOf("预览")
    )

    fun returnedToDisplay(page: PageSnapshot, screen: ScreenRect): Boolean =
        PageStepMatcher.matchingNodes(displayPage, page, screen) != null

    fun pendingApply(nodes: List<PageNode>, screen: ScreenRect): TargetLocator.Target? {
        if (fontLabel(nodes).isNullOrBlank()) return null
        return TargetLocator.locate(
            listOf(TargetSelector(resourceIds = listOf(applyId), classNames = listOf("android.widget.Button"))),
            nodes.filter { it.clickable && it.text.normalized() == "应用" },
            screen
        )
    }

    private fun fontLabel(nodes: List<PageNode>): String? =
        nodes.singleOrNull { it.resourceId == fontValueId }?.text?.normalized()
}

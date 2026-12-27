package com.stuteam.secura.usageguide

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.ColorOsWirelessProfile
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.outcome.ObservedAction
import com.stuteam.secura.recognize.usageguide.outcome.StepActionEvidence
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcomeEvaluator

/** 仅采集页标题、开关状态、连接状态和图标所在行的范围。不取网络名、设备名和输入内容。 */
internal class WirelessPractice(private val guide: UsageGuide) {
    private val profile = ColorOsWirelessProfile
    private var waiting: PageSnapshot? = null
    private var activeRows = emptyList<ScreenRect>()
    private var selectedAt: Long? = null

    fun onClick(source: AccessibilityNodeInfo?, time: Long) {
        if (source == null || source.isEditable || source.isPassword ||
            source.packageName?.toString() != profile.PACKAGE
        ) return
        val hit = Rect().also { source.getBoundsInScreen(it) }
        if (hit.isEmpty) return
        selectedAt = time.takeIf {
            activeRows.any { row ->
                hit.centerX() in row.left until row.right && hit.top >= row.top && hit.bottom <= row.bottom
            }
        }
    }

    data class Prompt(val hint: String, val bounds: Rect?, val done: Boolean = false)

    fun inspect(root: AccessibilityNodeInfo, screen: ScreenRect): Prompt? {
        if (root.packageName?.toString() != profile.PACKAGE) return null
        val nodes = mutableListOf<PageNode>()
        val rows = mutableListOf<ScreenRect>()
        val arrows = mutableListOf<ScreenRect>()
        var switchRow: ScreenRect? = null
        var sensitive = false
        var budget = 400
        fun collect(node: AccessibilityNodeInfo, parentRow: ScreenRect?, depth: Int) {
            if (sensitive || budget-- <= 0 || node.packageName?.toString() != profile.PACKAGE) return
            if (depth > 32) {
                sensitive = true
                return
            }
            if (node.isPassword || node.isEditable) {
                if (node.isVisibleToUser) sensitive = true
                return
            }
            val id = node.viewIdResourceName.orEmpty()
            val box = Rect().also { node.getBoundsInScreen(it) }
            val bounds = ScreenRect(box.left, box.top, box.right, box.bottom)
            val row = if (node.isClickable && box.width() > screen.right / 2 &&
                box.height() in 1..(screen.bottom / 6)
            ) bounds else parentRow
            if (node.isVisibleToUser && node.isEnabled && !box.isEmpty) {
                val type = node.className?.toString().orEmpty()
                when (id) {
                    profile.SWITCH -> {
                        val state = node.contentDescription?.toString().orEmpty()
                            .takeIf { it == "开启" || it == "关闭" }.orEmpty()
                        val text = node.text?.toString().orEmpty()
                            .takeIf { it == "开启" || it == "关闭" }.orEmpty()
                        nodes.add(PageNode(text, state, node.isClickable, bounds, id, className = type,
                            checkable = node.isCheckable, checked = node.isChecked))
                        switchRow = row
                    }
                    "" -> if (type == "android.widget.TextView" && row == null) {
                        val heading = node.text?.toString()
                        if (heading == "WLAN" || heading == "蓝牙") {
                            nodes.add(PageNode(heading, "", false, bounds, className = type))
                        }
                    }
                    "android:id/summary" -> if (node.text?.toString() == "已连接") {
                        nodes.add(PageNode("已连接", "", false, bounds, id, className = type))
                    }
                    profile.rowIcon(guide.id) -> if (row != null && type == "android.widget.ImageView") rows.add(row)
                    "${profile.PACKAGE}:id/pref_item_arrow_layout" -> arrows.add(bounds)
                }
            }
            for (i in 0 until node.childCount) {
                if (sensitive || budget <= 0) break
                node.getChild(i)?.let { collect(it, row, depth + 1) }
            }
        }
        collect(root, null, 0)
        if (sensitive || budget <= 0) return null
        val page = PageSnapshot(profile.PACKAGE, nodes)
        val entry = PageStepMatcher.resolveEntry(guide, page, screen) ?: return null
        if (entry.blocked || entry.unknownReason != null) return null
        if (entry.targetFound) {
            waiting = null
            selectedAt = null
            activeRows = emptyList()
            return Prompt(guide.steps.first().hintShort, (switchRow ?: entry.targetRect)?.androidRect())
        }
        val choose = guide.steps.last()
        val before = waiting
        val action = selectedAt?.takeIf { android.os.SystemClock.uptimeMillis() - it in 0L..choose.timeoutMs }
            ?.let { StepActionEvidence(ObservedAction.CLICK, profile.PACKAGE, true) }
        if (before != null && StepOutcomeEvaluator.evaluate(choose, before, page, screen, action) ==
            StepOutcome.COMPLETED
        ) {
            return Prompt("", null, done = true)
        }
        if (nodes.any { it.text == "已连接" }) {
            selectedAt = null
            activeRows = emptyList()
            waiting = null
            return Prompt("已连接，可点退出", null)
        }
        val safeRows = rows.map { row ->
            val edge = arrows.filter { it.top < row.bottom && it.bottom > row.top }.minOfOrNull { it.left }
            if (edge == null) row else row.copy(right = edge)
        }
        val choices = profile.choices(safeRows, screen)
        activeRows = if (choices == null) emptyList() else safeRows
        if (choices != null && before == null) waiting = page
        return if (choices == null) Prompt("等待列表，可点退出", null)
        else Prompt(choose.hintShort, choices.androidRect())
    }

    private fun ScreenRect.androidRect() = Rect(left, top, right, bottom)
}

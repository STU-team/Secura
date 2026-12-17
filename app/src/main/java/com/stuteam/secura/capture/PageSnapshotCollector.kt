package com.stuteam.secura.capture

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/** 遍历当前窗口节点，只保留有文字或有描述的节点，避免一次抓全树 */
object PageSnapshotCollector {

    private const val MAX_NODES = 200
    private const val MAX_DEPTH = 8

    fun collect(root: AccessibilityNodeInfo?, packageName: String): PageSnapshot {
        if (root == null) return PageSnapshot(packageName, emptyList())

        val nodes = mutableListOf<PageNode>()
        walk(root, 0, false, nodes)
        return PageSnapshot(packageName, nodes)
    }

    private fun walk(
        node: AccessibilityNodeInfo,
        depth: Int,
        insideClickable: Boolean,
        out: MutableList<PageNode>
    ) {
        if (out.size >= MAX_NODES || depth > MAX_DEPTH) return

        val isPassword = node.isPassword
        val isEditable = node.isEditable
        val text = if (!isPassword && !isEditable) node.text?.toString().orEmpty() else ""
        val desc = when {
            isPassword -> ""
            isEditable -> node.hintText?.toString().orEmpty()
            else -> node.contentDescription?.toString().orEmpty()
        }
        // 整行条目常常只有外层可点、文字在子节点上，把父层的可点状态带下来
        val clickableHere = insideClickable || node.isClickable

        if ((text.isNotEmpty() || desc.isNotEmpty()) && !isPassword) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            out.add(
                PageNode(
                    text = text,
                    desc = desc,
                    className = node.className?.toString().orEmpty(),
                    clickable = clickableHere,
                    bounds = bounds
                )
            )
        }

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            walk(child, depth + 1, clickableHere, out)
            if (out.size >= MAX_NODES) return
        }
    }
}

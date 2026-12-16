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
        walk(root, 0, nodes)
        return PageSnapshot(packageName, nodes)
    }

    private fun walk(node: AccessibilityNodeInfo, depth: Int, out: MutableList<PageNode>) {
        if (out.size >= MAX_NODES || depth > MAX_DEPTH) return

        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val isPassword = node.isPassword

        if ((text.isNotEmpty() || desc.isNotEmpty()) && !isPassword) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            out.add(
                PageNode(
                    text = text,
                    desc = desc,
                    className = node.className?.toString().orEmpty(),
                    clickable = node.isClickable,
                    bounds = bounds
                )
            )
        }

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            walk(child, depth + 1, out)
            if (out.size >= MAX_NODES) return
        }
    }
}

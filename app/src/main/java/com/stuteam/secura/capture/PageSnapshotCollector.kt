package com.stuteam.secura.capture

import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.stuteam.secura.BuildConfig

/** 采集文本、描述和有资源 ID 的可点击控件，保留纯图片按钮的结构信息。 */
object PageSnapshotCollector {

    private const val MAX_TEXT_NODES = 200
    private const val MAX_STRUCTURAL_NODES = 100
    private const val MAX_DEPTH = 32
    private const val MAX_VISITED_NODES = 2500

    fun collect(
        root: AccessibilityNodeInfo?,
        packageName: String,
        isGameCategory: Boolean = false
    ): PageSnapshot {
        if (root == null) return PageSnapshot(packageName, emptyList(), isGameCategory)

        val nodes = mutableListOf<PageNode>()
        val structuralNodes = mutableListOf<PageNode>()
        walk(root, 0, false, nodes, structuralNodes, MAX_VISITED_NODES, 0, "", false)
        return PageSnapshot(packageName, nodes + structuralNodes, isGameCategory)
    }

    private fun walk(
        node: AccessibilityNodeInfo,
        depth: Int,
        insideClickable: Boolean,
        out: MutableList<PageNode>,
        structuralNodes: MutableList<PageNode>,
        remaining: Int,
        offsetY: Int,
        parentResourceId: String,
        maskedParent: Boolean
    ): Int {
        if (depth > MAX_DEPTH || remaining <= 0 ||
            (out.size >= MAX_TEXT_NODES && structuralNodes.size >= MAX_STRUCTURAL_NODES)
        ) return remaining
        var budget = remaining - 1

        val isPassword = node.isPassword
        val isEditable = node.isEditable
        val sensitiveInput = com.stuteam.secura.permission.GuidePrivacyPolicy.isSensitiveInput(
            isPassword, isEditable, node.className?.toString().orEmpty(),
            node.viewIdResourceName.orEmpty(), node.hintText?.toString().orEmpty()
        )
        val masked = maskedParent || sensitiveInput
        val clean = com.stuteam.secura.permission.GuidePrivacyPolicy.sanitizeInputText(
            isPassword, isEditable,
            if (masked || isEditable) null else node.text?.toString(),
            if (masked) null else node.hintText?.toString(),
            if (masked || isEditable) null else node.contentDescription?.toString()
        )
        val text = if (masked || isEditable) "" else clean.first
        val desc = if (masked) "" else clean.second
        // 整行条目常常只有外层可点、文字在子节点上，把父层的可点状态带下来
        val clickableHere = insideClickable || node.isClickable

        val resourceId = node.viewIdResourceName.orEmpty()
        val className = node.className?.toString().orEmpty()
        val hasText = text.isNotEmpty() || desc.isNotEmpty()
        val isSurface = className.contains("SurfaceView") || className.contains("UnityPlayer") ||
            className.contains("GameView")
        // 游戏或拍摄画面常只有 SurfaceView 这类无文字容器，保留下来给识别层做辅助判断
        val range = if (!masked && !isEditable) node.rangeInfo else null
        val hasStructuralControl = node.isVisibleToUser && !isEditable &&
            ((node.isClickable && resourceId.isNotEmpty()) || resourceId == "com.oppo.launcher:id/clear_all_panel" ||
                resourceId == "com.coloros.gallery3d:id/picture_root_view" || isSurface || node.isCheckable ||
                range != null || className.endsWith("SeekBar") || className.endsWith("NumberPicker"))
        val destination = when {
            !node.isVisibleToUser -> null
            isPassword && !maskedParent && structuralNodes.size < MAX_STRUCTURAL_NODES -> structuralNodes
            masked -> null
            hasText && out.size < MAX_TEXT_NODES -> out
            hasStructuralControl && structuralNodes.size < MAX_STRUCTURAL_NODES -> structuralNodes
            else -> null
        }
        if (destination != null) {
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            bounds.offset(0, offsetY)
            destination.add(
                PageNode(
                    text = text,
                    desc = desc,
                    className = className,
                    clickable = clickableHere && !masked,
                    bounds = bounds,
                    packageName = node.packageName?.toString().orEmpty(),
                    resourceId = if (masked) "" else resourceId,
                    parentResourceId = if (masked) "" else parentResourceId,
                    enabled = node.isEnabled && !masked,
                    checkable = node.isCheckable && !masked,
                    checked = node.isChecked && !masked,
                    selected = node.isSelected && !masked,
                    scrollable = node.isScrollable && !masked,
                    password = isPassword,
                    rangeMin = range?.min?.toDouble(),
                    rangeMax = range?.max?.toDouble(),
                    rangeCurrent = range?.current?.toDouble()
                )
            )
        }

        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val childOffset = offsetY + webViewOffsetY(node, child)
            budget = walk(child, depth + 1, clickableHere, out, structuralNodes, budget, childOffset, resourceId, masked)
            if (budget <= 0 ||
                (out.size >= MAX_TEXT_NODES && structuralNodes.size >= MAX_STRUCTURAL_NODES)
            ) break
        }
        return budget
    }

    /**
     * realme/ColorOS 内置浏览器的 KKWebView 可能将自身顶部偏移重复加到虚拟 WebView
     * 及其子节点坐标上。仅在已验证的包装类、边界形状和重复偏移特征同时成立时纠正。
     */
    private fun webViewOffsetY(parent: AccessibilityNodeInfo, child: AccessibilityNodeInfo): Int {
        if (parent.packageName?.toString() != "com.heytap.browser" ||
            child.className?.toString() != "android.webkit.WebView"
        ) return 0

        val container = Rect()
        val webView = Rect()
        parent.getBoundsInScreen(container)
        child.getBoundsInScreen(webView)
        if (BuildConfig.DEBUG) {
            Log.d("Secura", "browser webview parent=${parent.className} container=$container webview=$webView")
        }
        if (parent.className?.toString() != "com.heytap.webview.kernel.KKWebView") return 0
        val sameWidth = container.left == webView.left && container.right == webView.right
        val duplicatedOffset = container.top > 0 && webView.top - container.top == container.top
        val correctedBottom = webView.bottom - container.top
        val fitsContainer = correctedBottom <= container.bottom && correctedBottom > container.top
        return if (sameWidth && duplicatedOffset && fitsContainer && !webView.isEmpty) {
            -container.top
        } else {
            0
        }
    }
}

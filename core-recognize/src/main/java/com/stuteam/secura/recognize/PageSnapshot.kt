package com.stuteam.secura.recognize

/** 识别器使用的页面快照，未采集到节点时 nodes 为空。 */
data class PageSnapshot(
    val packageName: String,
    val nodes: List<PageNode>,
    val isGameCategory: Boolean = false
)

data class PageNode(
    val text: String,
    val desc: String,
    val clickable: Boolean,
    val bounds: ScreenRect,
    val resourceId: String = "",
    val parentResourceId: String = "",
    val className: String = "",
    val packageName: String = ""
)

/** 屏幕像素坐标，对应采集端矩形的四条边。 */
data class ScreenRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

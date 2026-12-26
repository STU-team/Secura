package com.stuteam.secura.capture

import android.graphics.Rect
import org.json.JSONArray
import org.json.JSONObject

/** 页面节点摘要，A 只把可见文字与位置交给 B，不读输入框内容 */
data class PageNode(
    val text: String,
    val desc: String,
    val className: String,
    val clickable: Boolean,
    val bounds: Rect,
    // 部件自己的包名可能和当前窗口不同，挑目标时要能排除
    val packageName: String = "",
    val resourceId: String = "",
    val parentResourceId: String = ""
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("t", text)
        put("d", desc)
        put("c", className)
        put("k", clickable)
        put("r", intArrayOf(bounds.left, bounds.top, bounds.right, bounds.bottom).toJson())
        put("p", packageName)
        put("id", resourceId)
        put("parentId", parentResourceId)
    }
}

fun IntArray.toJson(): JSONArray {
    val array = JSONArray()
    forEach { array.put(it) }
    return array
}

/** 当前页面的节点快照，包名用于场景规则判断 */
data class PageSnapshot(
    val packageName: String,
    val nodes: List<PageNode>,
    val isGameCategory: Boolean = false
) {

    fun toJson(): JSONObject = JSONObject().apply {
        put("pkg", packageName)
        put("gameCategory", isGameCategory)
        put("count", nodes.size)
        put("nodes", JSONArray().apply { nodes.forEach { put(it.toJson()) } })
    }
}

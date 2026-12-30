package com.stuteam.secura.usageguide

import com.stuteam.secura.recognize.PageSnapshot

internal object TransitLabels {
    private val allowed = listOf("通讯录", "我", "发现", "小程序", "乘车码", "切换城市",
        "当前城市", "选择城市", "请对准扫码区", "刷新二维码", "请将二维码对准")

    private fun keep(label: String): String {
        val normalized = label.filterNot { it.isWhitespace() }
        return allowed.firstOrNull { it == normalized }
            ?: allowed.filter { it.length > 1 && it in normalized }.joinToString(" ")
    }

    fun minimize(page: PageSnapshot): PageSnapshot = page.copy(nodes = page.nodes.mapNotNull { node ->
        val text = keep(node.text)
        val desc = keep(node.desc)
        if (text.isEmpty() && desc.isEmpty()) null
        else node.copy(text = text, desc = desc, resourceId = "", parentResourceId = "", containerLabel = "")
    })
}

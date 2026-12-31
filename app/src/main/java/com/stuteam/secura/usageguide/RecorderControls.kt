package com.stuteam.secura.usageguide

import com.stuteam.secura.recognize.PageSnapshot

/** 只用录音机的操作控件，不留文件名、时长和列表正文。 */
internal object RecorderControls {
    fun minimize(page: PageSnapshot): PageSnapshot {
        if (page.packageName != "com.coloros.soundrecorder") return page
        val nodes = page.nodes
        val prefix = "com.coloros.soundrecorder:id/"
        val saving = nodes.any { it.resourceId == prefix + "menu_save" }
        val recording = nodes.any { it.resourceId == prefix + "right_stop_control" }
        return page.copy(nodes = nodes.mapNotNull { node ->
            if (node.password) return@mapNotNull node.copy(text = "", desc = "")
            val label = when {
                saving && node.resourceId == prefix + "menu_save" -> "保存录音"
                recording && !saving && node.resourceId == prefix + "right_stop_control" -> "停止录音"
                !saving && !recording && node.resourceId == prefix + "middle_control" &&
                    node.desc == "开始录音" -> "开始录音"
                !saving && !recording && node.resourceId == prefix + "list_item_content" -> "录音列表"
                else -> return@mapNotNull null
            }
            node.copy(text = "", desc = label)
        })
    }
}

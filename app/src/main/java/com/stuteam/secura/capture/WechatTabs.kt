package com.stuteam.secura.capture

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.ScreenRect

/** 只接受四个同排、顺序和间距都符合微信底栏的文字。 */
internal object WechatTabs {
    val labels = listOf("微信", "通讯录", "发现", "我")
    val steps = setOf("open_contacts", "wx_font_size_me", "wx_font_size_settings", "wx_font_size_general", "wx_font_size_font", "transit_qr_discover")
    enum class Menu(val title: String, val target: String, val anchors: Set<String>) {
        SETTINGS("设置", "通用", setOf("新消息通知", "个人信息与权限", "朋友权限", "聊天", "插件", "账号与安全", "关怀模式")),
        GENERAL("通用", "字体大小", setOf("多语言", "深色模式", "发现页管理", "聊天背景", "存储空间"))
    }

    fun settings(rows: List<PageNode>, menu: Menu, width: Int, height: Int): List<PageNode> {
        val target = rows.singleOrNull { it.text == menu.target } ?: return emptyList()
        val anchor = rows.firstOrNull { it.text in menu.anchors && it.bounds.top != target.bounds.top &&
            kotlin.math.abs(it.bounds.left - target.bounds.left) < width / 10 } ?: return emptyList()
        val mid = (target.bounds.top + target.bounds.bottom) / 2
        if (mid !in height / 8..height * 9 / 10) return emptyList()
        // 页名由已核验的 Activity 提供，目标必须来自真实文字框。
        return listOf(anchor.copy(text = menu.title, clickable = false), target.copy(
            bounds = ScreenRect(width / 90, mid - width / 16, width * 89 / 90, mid + width / 16)))
    }

    val menuLabels = setOf("收藏", "表情", "朋友圈", "设置")

    fun profile(menu: List<PageNode>, width: Int, height: Int): List<PageNode> {
        val settings = menu.singleOrNull { it.text == "设置" } ?: return emptyList()
        val anchor = menu.firstOrNull { it.text in menuLabels && it.text != "设置" &&
            it.bounds.bottom < settings.bounds.top &&
            kotlin.math.abs(it.bounds.left - settings.bounds.left) <= width / 12
        } ?: return emptyList()
        if (settings.bounds.bottom > height * 93 / 100) return emptyList()
        val mid = (settings.bounds.top + settings.bounds.bottom) / 2
        return listOf(anchor, settings.copy(bounds = ScreenRect(width / 40, mid - width / 16,
            width * 39 / 40, mid + width / 16)))
    }

    fun match(words: List<PageNode>, width: Int, height: Int): List<PageNode> {
        if (width <= 0 || height <= width) return emptyList()
        val row = labels.mapIndexed { i, label ->
            val word = words.singleOrNull { it.text == label } ?: return emptyList()
            val r = word.bounds
            if (r.left < i * width / 4 || r.right > (i + 1) * width / 4 ||
                r.top < height * 9 / 10 || r.bottom > height || r.top >= r.bottom || r.left >= r.right)
                return emptyList()
            word
        }
        if (row.maxOf { it.bounds.top } >= row.minOf { it.bounds.bottom }) return emptyList()
        return row.mapIndexed { i, word ->
            val r = word.bounds
            PageNode(word.text, "", true, ScreenRect(
                i * width / 4 + width / 64, (r.top - width / 13).coerceAtLeast(height * 9 / 10),
                (i + 1) * width / 4 - width / 64, (r.bottom + width / 160).coerceAtMost(height)
            ))
        }
    }
}

package com.stuteam.secura.usageguide

import com.stuteam.secura.capture.WechatTabs
import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.ScreenRect
import org.junit.Assert.*
import org.junit.Test

class WechatTabsTest {
    private val row = WechatTabs.labels.mapIndexed { i, label ->
        PageNode(label, "", false, ScreenRect(68 + 180*i, 1566, 112 + 180*i, 1586))
    }
    private fun match(nodes: List<PageNode>) = WechatTabs.match(nodes, 720, 1600)

    @Test fun navigationUsesActualTextAndKeepsAdjacentTabsSeparate() {
        val tabs = match(row.reversed())
        assertEquals(WechatTabs.labels, tabs.map { it.text })
        assertTrue(tabs.zipWithNext().all { (a,b) -> a.bounds.right < b.bounds.left })
        assertTrue(tabs.all { it.bounds.top <= 1528 && it.bounds.bottom >= 1586 })
    }

    @Test fun profileNeedsUniqueAlignedMenuEntriesInOrder() {
        val settings = PageNode("设置", "", false, ScreenRect(118, 1220, 200, 1250))
        val favorite = PageNode("收藏", "", false, ScreenRect(118, 640, 200, 670))
        fun check(vararg rows: PageNode) = WechatTabs.profile(rows.toList(), 720, 1600)
        assertTrue(check(settings).isEmpty())
        assertTrue(check(favorite, settings, settings).isEmpty())
        assertTrue(check(favorite, settings.copy(bounds = ScreenRect(430, 600, 511, 641))).isEmpty())
        assertEquals(2, check(favorite, settings).size)
        assertEquals("朋友圈", check(favorite.copy(text = "朋友圈"), settings).first().text)
        assertTrue(check(favorite.copy(text = "陌生内容"), settings).isEmpty())
    }

    @Test fun settingsNeedPageSpecificAnchorAndUniqueTarget() {
        val general = PageNode("通用", "", false, ScreenRect(32, 630, 100, 664))
        val chat = PageNode("聊天", "", false, ScreenRect(32, 700, 100, 730))
        fun matchMenu(vararg rows: PageNode) =
            WechatTabs.settings(rows.toList(), WechatTabs.Menu.SETTINGS, 720, 1600)
        assertTrue(matchMenu(general).isEmpty())
        assertTrue(matchMenu(general, general, chat).isEmpty())
        assertTrue(matchMenu(general, chat.copy(text = "深色模式")).isEmpty())
        assertEquals("通用", matchMenu(general, chat).last().text)
    }

    @Test fun rejectMissingRepeatedWrongColumnOrUnalignedTabs() {
        assertTrue(match(row.dropLast(1)).isEmpty())
        assertTrue(match(row + row.first()).isEmpty())
        assertTrue(match(row.reversed().mapIndexed { i, n -> n.copy(text = row[i].text) }).isEmpty())
        assertTrue(match(row.dropLast(1) + row.last().copy(bounds = ScreenRect(590, 1450, 640, 1470))).isEmpty())
        assertTrue(WechatTabs.match(row, 1600, 720).isEmpty())
    }
}

package com.stuteam.secura.recognize

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSnapshotTest {
    private val bounds = ScreenRect(10, 20, 90, 60)

    @Test
    fun legacyNodesHaveCompatibleDefaults() {
        val node = PageNode("字体大小", "打开字体大小", true, bounds)
        assertEquals("字体大小", node.text)
        assertEquals("打开字体大小", node.desc)
        assertTrue(node.enabled)
        assertFalse(node.checkable)
        assertFalse(node.checked)
        assertFalse(node.selected)
        assertFalse(node.scrollable)
        assertFalse(node.password)
        assertNull(node.rangeMin)
        assertNull(node.rangeMax)
        assertNull(node.rangeCurrent)
        assertNull(node.window)
    }

    @Test
    fun preservesSwitchSelectionAndSliderValues() {
        val before = PageNode(
            "字体大小", "", true, bounds, className = "android.widget.SeekBar",
            rangeMin = 1.0, rangeMax = 5.0, rangeCurrent = 2.0
        )
        val after = before.copy(rangeCurrent = 4.0)
        assertEquals(1.0, after.rangeMin)
        assertEquals(5.0, after.rangeMax)
        assertEquals(2.0, before.rangeCurrent)
        assertEquals(4.0, after.rangeCurrent)
        val toggle = PageNode(
            "手电筒", "", true, bounds, enabled = false, checkable = true, checked = true,
            selected = true, scrollable = true
        )
        assertFalse(toggle.enabled)
        assertTrue(toggle.checkable && toggle.checked && toggle.selected && toggle.scrollable)
    }

    @Test
    fun stripsPasswordTextAndDescriptionBeforeStoringNode() {
        val node = PageNode("test-password", "test-description", true, bounds, password = true)
        assertTrue(node.password)
        assertEquals("", node.text)
        assertEquals("", node.desc)
        assertEquals(bounds, node.bounds)
        assertFalse(node.toString().contains("test-"))
        assertThrows(IllegalArgumentException::class.java) { node.copy(text = "secret") }
        assertThrows(IllegalArgumentException::class.java) { node.copy(desc = "secret") }
    }

    @Test
    fun distinguishesAppAndPermissionWindowRegardlessOfNodePackage() {
        val settings = PageWindowSource(1, "com.android.settings", PageWindowType.APPLICATION)
        val permission = PageWindowSource(2, "com.android.permissioncontroller", PageWindowType.SYSTEM)
        val snapshot = PageSnapshot(
            settings.packageName,
            listOf(
                PageNode("字体大小", "", true, bounds, window = settings),
                PageNode("允许", "", true, bounds, packageName = "android", window = permission)
            )
        )
        assertEquals("com.android.settings", snapshot.packageName)
        assertEquals(listOf(settings, permission), snapshot.nodes.map { it.window })
        assertEquals("android", snapshot.nodes[1].packageName)
    }
}

package com.stuteam.secura.recognize.usageguide.model

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactGuideAssetsTest {
    private val ids = listOf(
        "wx_video_call", "wx_voice_message", "wx_voice_call", "wx_location", "phone_call"
    )
    private val screen = ScreenRect(0, 0, 720, 1600)
    private val matcher = PageStepMatcher

    @Test
    fun allFiveContactGuidesLoadAndPassCatalogValidation() {
        val sources = ids.associate { "contact/$it.json" to resource("/contact/$it.json") }
        val loaded = UsageGuideLoader.loadCatalog(sources)
        assertTrue(loaded.toString(), loaded is GuideLoadResult.Loaded)
        val catalog = (loaded as GuideLoadResult.Loaded).value
        assertEquals(ids.toSet(), catalog.map { it.id }.toSet())
        catalog.forEach { guide ->
            assertEquals(UsageGuideCategory.CONTACT, guide.category)
            assertEquals(TeachingMode.FULL, guide.mode)
            assertTrue(guide.steps.all { it.hintShort.codePointCount(0, it.hintShort.length) <= 14 })
            guide.steps.filter { it.action?.type == ActionType.INPUT_SELF }.forEach { step ->
                assertTrue(step.targets.isEmpty())
                assertEquals(OverlayTouchMode.FREE_PRACTICE, step.action?.overlayTouchMode)
                assertTrue(step.success is SuccessCondition.PageMatch)
            }
        }
    }

    @Test
    fun wechatVideoStepsResolveExpectedTargetsWithoutAmbiguity() {
        val guide = loadGuide("wx_video_call")
        val home = snapshot(
            "com.tencent.mm",
            node("微信", l = 0, t = 1480, r = 180, b = 1560, clickable = true),
            node("通讯录", l = 180, t = 1480, r = 360, b = 1560, clickable = true),
            node("发现", l = 360, t = 1480, r = 540, b = 1560, clickable = true),
            node("我", l = 540, t = 1480, r = 720, b = 1560, clickable = true)
        )
        val r0 = matcher.resolve(guide.id, guide.steps[0], home, screen)
        assertTrue(r0.pageMatched)
        assertTrue(r0.targetFound)
        assertEquals(270, r0.targetRect!!.let { (it.left + it.right) / 2 })

        val contactsTab = snapshot(
            "com.tencent.mm",
            node("新的朋友", l = 0, t = 200, r = 720, b = 270),
            node("群聊", l = 0, t = 270, r = 720, b = 340),
            node("", desc = "搜索", l = 580, t = 30, r = 650, b = 100, clickable = true)
        )
        val r1 = matcher.resolve(guide.id, guide.steps[1], contactsTab, screen)
        assertTrue(r1.pageMatched)
        assertTrue(r1.targetFound)
        assertEquals(615, r1.targetRect!!.let { (it.left + it.right) / 2 })

        val searchPage = snapshot(
            "com.tencent.mm",
            node("取消", l = 600, t = 40, r = 700, b = 100, clickable = true),
            node("", desc = "搜索联系人", l = 20, t = 40, r = 580, b = 100, cls = "android.widget.EditText")
        )
        val inputStep = guide.steps[2]
        assertEquals(ActionType.INPUT_SELF, inputStep.action?.type)
        val r2 = matcher.resolve(guide.id, inputStep, searchPage, screen)
        assertTrue(r2.pageMatched)
        assertNull(r2.targetRect)

        val chatPage = snapshot(
            "com.tencent.mm",
            node("妈妈", l = 120, t = 30, r = 240, b = 100),
            node("", l = 20, t = 1460, r = 580, b = 1540, cls = "android.widget.EditText"),
            node("", desc = "更多功能按钮", l = 640, t = 30, r = 710, b = 100, clickable = true)
        )
        val r3 = matcher.resolve(guide.id, guide.steps[3], chatPage, screen)
        assertTrue(r3.pageMatched)
        assertTrue(r3.targetFound)
        assertEquals(675, r3.targetRect!!.let { (it.left + it.right) / 2 })

        val panel = chatPage.copy(nodes = chatPage.nodes + listOf(
            node("视频通话", l = 40, t = 1150, r = 180, b = 1230),
            node("语音通话", l = 200, t = 1150, r = 340, b = 1230),
            node("相册", l = 360, t = 1150, r = 500, b = 1230)
        ))
        val r4 = matcher.resolve(guide.id, guide.steps[4], panel, screen)
        assertTrue(r4.pageMatched)
        assertTrue(r4.targetFound)
        assertEquals(110, r4.targetRect!!.let { (it.left + it.right) / 2 })
    }

    @Test
    fun voiceLocationAndPhoneGuidesLocateTargetsAndBlockPasswords() {
        val voice = loadGuide("wx_voice_message")
        val holdBar = snapshot(
            "com.tencent.mm",
            node("按住 说话", l = 40, t = 1460, r = 680, b = 1540, clickable = true)
        )
        val holdResult = matcher.resolve(voice.id, voice.steps.last(), holdBar, screen)
        assertTrue(holdResult.pageMatched)
        assertTrue(holdResult.targetFound)
        assertEquals(ActionType.LONG_PRESS, holdResult.actionType)

        val location = loadGuide("wx_location")
        val menu = snapshot("com.tencent.mm", node("位置", l = 20, t = 1180, r = 150, b = 1240))
        assertTrue(matcher.resolve(location.id, location.steps[4], menu, screen).targetFound)

        val phone = loadGuide("phone_call")
        val dialerPkgs = phone.steps[0].page.packages
        val dialer = snapshot(dialerPkgs.first(), node("拨号", l = 240, t = 1480, r = 480, b = 1560, clickable = true))
        assertTrue(matcher.resolve(phone.id, phone.steps[0], dialer, screen).targetFound)

        val passwordNode = node("", desc = "", l = 20, t = 300, r = 700, b = 380, cls = "android.widget.EditText")
            .let { PageNode(password = true, text = "", desc = "", clickable = true, bounds = it.bounds, className = it.className, packageName = it.packageName) }
        val locked = matcher.resolve(phone.id, phone.steps[2], snapshot("com.android.dialer", passwordNode), screen)
        assertTrue(locked.blocked)
        assertNotNull(locked.blockReason)
        assertFalse(matcher.resolve(phone.id, phone.steps[0], snapshot("com.tencent.mm", node("拨号")), screen).pageMatched)
    }

    private fun loadGuide(id: String): UsageGuide {
        val result = UsageGuideLoader.load("contact/$id.json", resource("/contact/$id.json"))
        assertTrue("load $id failed: $result", result is GuideLoadResult.Loaded)
        return (result as GuideLoadResult.Loaded).value
    }

    private fun resource(path: String) =
        checkNotNull(javaClass.getResource(path)).readText(Charsets.UTF_8)

    private fun snapshot(pkg: String, vararg items: PageNode) = PageSnapshot(pkg, items.toList())

    private fun node(
        text: String,
        desc: String = "",
        l: Int = 0,
        t: Int = 100,
        r: Int = 720,
        b: Int = 180,
        clickable: Boolean = false,
        cls: String = "android.widget.TextView"
    ) = PageNode(
        text = text,
        desc = desc,
        clickable = clickable,
        bounds = ScreenRect(l, t, r, b),
        className = cls,
        password = false,
        rangeMin = null,
        rangeMax = null,
        rangeCurrent = null
    )
}

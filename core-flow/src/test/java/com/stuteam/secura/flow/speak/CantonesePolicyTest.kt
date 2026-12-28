package com.stuteam.secura.flow.speak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CantoneseLocalePolicyTest {

    @Test
    fun `explicit yue tag means cantonese tts`() {
        val report = TtsLocaleReport(availableTags = setOf("yue-HK", "zh-CN"))
        assertEquals(
            TtsCantoneseSupport.CANTONESE_TTS,
            CantoneseLocalePolicy.detect(report)
        )
        assertEquals("yue-HK", CantoneseLocalePolicy.resolveTag(
            TtsCantoneseSupport.CANTONESE_TTS, report
        ))
    }

    @Test
    fun `mandarin only tag`() {
        val report = TtsLocaleReport(availableTags = setOf("zh-CN"), mandarinAvailable = true)
        val support = CantoneseLocalePolicy.detect(report)
        assertEquals(TtsCantoneseSupport.MANDARIN_ONLY, support)
        assertEquals("zh-CN", CantoneseLocalePolicy.resolveTag(support, report))
    }

    @Test
    fun `empty report is engine unavailable`() {
        val support = CantoneseLocalePolicy.detect(TtsLocaleReport())
        assertEquals(TtsCantoneseSupport.ENGINE_UNAVAILABLE, support)
        assertNull(CantoneseLocalePolicy.resolveTag(support, TtsLocaleReport()))
    }

    @Test
    fun `explicit cantonese flag wins even without tags`() {
        val report = TtsLocaleReport(cantoneseAvailable = true)
        assertEquals(
            TtsCantoneseSupport.CANTONESE_TTS,
            CantoneseLocalePolicy.detect(report)
        )
    }

    @Test
    fun `zh-HK is not assumed cantonese by default`() {
        // 部分引擎 zh-HK 用普通话合成，不能冒认粤语；应按中文（普通话兜底）处理。
        val report = TtsLocaleReport(availableTags = setOf("zh-HK"))
        val support = CantoneseLocalePolicy.detect(report)
        assertEquals(TtsCantoneseSupport.MANDARIN_ONLY, support)
    }

    @Test
    fun `preferred cantonese tag is honored`() {
        val report = TtsLocaleReport(
            availableTags = setOf("yue-HK"),
            cantoneseAvailable = true,
            preferredCantoneseTag = "yue"
        )
        assertEquals("yue", CantoneseLocalePolicy.resolveTag(
            TtsCantoneseSupport.CANTONESE_TTS, report
        ))
    }

    @Test
    fun `tag matching is case insensitive and recognizes yue variants`() {
        assertTrue("YUE-hk".isCantoneseTag())
        assertTrue("yue".isCantoneseTag())
        assertFalse("zh-HK".isCantoneseTag())
        assertTrue("zh-TW".isChineseTag())
    }
}

class CantonesePhraseLibraryTest {

    @Test
    fun `lookup by key`() {
        val phrase = CantonesePhraseLibrary.byKey("common.next")
        assertNotNull(phrase)
        assertEquals("下一步", phrase!!.mandarin)
        assertNull(CantonesePhraseLibrary.byKey("not.exist"))
    }

    @Test
    fun `match exact text ignores punctuation and spaces`() {
        assertEquals("common.next", CantonesePhraseLibrary.match("下一步。")?.key)
        assertEquals("common.next", CantonesePhraseLibrary.match("  下一步 ")?.key)
        assertEquals("common.wait", CantonesePhraseLibrary.match("请稍等！")?.key)
    }

    @Test
    fun `match aliases`() {
        assertEquals("action.tap_this", CantonesePhraseLibrary.match("点这里")?.key)
        assertEquals("wake.reply", CantonesePhraseLibrary.match("我在呢")?.key)
        assertEquals("risk.stop", CantonesePhraseLibrary.match("先别点")?.key)
    }

    @Test
    fun `dynamic long sentence does not match a recording`() {
        assertNull(CantonesePhraseLibrary.match("进入设置页面后，找到声音与振动选项"))
    }

    @Test
    fun `normalize strips punctuation but keeps chinese and digits`() {
        assertEquals("下一步", CantonesePhraseLibrary.normalize("下 一 步。"))
        assertEquals("步骤3", CantonesePhraseLibrary.normalize("步骤 3！"))
        assertNull(CantonesePhraseLibrary.normalize("   "))
        assertNull(CantonesePhraseLibrary.normalize("。。。"))
    }

    @Test
    fun `catalog is self consistent and assets are unique`() {
        val keys = CantonesePhraseLibrary.phrases.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        val assets = CantonesePhraseLibrary.phrases.map { it.audioAsset }
        assertEquals(assets.size, assets.toSet().size)
        CantonesePhraseLibrary.phrases.forEach { p ->
            assertTrue(p.mandarin.isNotBlank())
            assertTrue(p.cantonese.isNotBlank())
            assertTrue(p.audioAsset.startsWith("cantonese/"))
            assertTrue(p.audioAsset.endsWith(".m4a"))
            // 每条内置普通话原文都必须能被自己的匹配规则命中。
            assertEquals(p.key, CantonesePhraseLibrary.match(p.mandarin)?.key)
        }
    }
}

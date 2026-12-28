package com.stuteam.secura.flow.speak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CantoneseSpeechPlannerTest {

    private val yueReport = TtsLocaleReport(
        availableTags = setOf("yue-HK", "zh-CN"),
        mandarinAvailable = true,
        cantoneseAvailable = true
    )
    private val mandarinOnlyReport = TtsLocaleReport(
        availableTags = setOf("zh-CN"),
        mandarinAvailable = true
    )
    private val noReport = TtsLocaleReport()

    private val planner = CantoneseSpeechPlanner()

    private fun plan(
        text: String?,
        pref: SpeechLanguagePreference = SpeechLanguagePreference.CANTONESE,
        support: TtsCantoneseSupport = TtsCantoneseSupport.MANDARIN_ONLY,
        report: TtsLocaleReport = mandarinOnlyReport,
        muted: Boolean = false,
        scriptKey: String? = null,
        cantoneseText: String? = null,
        systemLocaleTag: String? = null
    ) = planner.plan(
        text, pref, support, report, muted, scriptKey, cantoneseText, systemLocaleTag
    )

    @Test
    fun `cantonese tts with translation speaks cantonese`() {
        val d = plan(
            text = "进入声音设置",
            support = TtsCantoneseSupport.CANTONESE_TTS,
            report = yueReport,
            cantoneseText = "入去声音设置"
        )
        assertEquals(SpeechPlaybackMode.CANTONESE_TTS, d.mode)
        assertEquals("入去声音设置", d.speakText)
        assertEquals("yue-HK", d.ttsLanguageTag)
        assertTrue(d.subtitleCantonese)
    }

    @Test
    fun `high frequency phrase uses recording even without cantonese tts`() {
        val d = plan(text = "请稍等") // 默认 MANDARIN_ONLY
        assertEquals(SpeechPlaybackMode.RECORDED_PHRASE, d.mode)
        assertEquals("cantonese/common_wait.m4a", d.audioAsset)
        assertNull(d.speakText)
        assertNull(d.ttsLanguageTag)
        assertEquals("唔该等一阵", d.subtitle)
        assertTrue(d.subtitleCantonese)
        assertEquals("common.wait", d.phraseKey)
    }

    @Test
    fun `long sentence falls back to mandarin tts with cantonese subtitle`() {
        val d = plan(
            text = "在声音页面把媒体音量调到合适大小",
            cantoneseText = "喺声音页面将媒体音量校到合适"
        )
        assertEquals(SpeechPlaybackMode.MANDARIN_TTS, d.mode)
        assertEquals("在声音页面把媒体音量调到合适大小", d.speakText)
        assertEquals("zh-CN", d.ttsLanguageTag)
        assertEquals("喺声音页面将媒体音量校到合适", d.subtitle)
        assertTrue(d.subtitleCantonese)
        assertTrue(d.reason.contains("回退"))
    }

    @Test
    fun `long sentence without translation uses mandarin subtitle`() {
        val d = plan(text = "在声音页面把媒体音量调到合适大小")
        assertEquals(SpeechPlaybackMode.MANDARIN_TTS, d.mode)
        assertEquals("在声音页面把媒体音量调到合适大小", d.subtitle)
        assertFalse(d.subtitleCantonese)
    }

    @Test
    fun `recording works when tts engine unavailable`() {
        val d = plan(
            text = "请稍等",
            support = TtsCantoneseSupport.ENGINE_UNAVAILABLE,
            report = noReport
        )
        assertEquals(SpeechPlaybackMode.RECORDED_PHRASE, d.mode)
        assertEquals("cantonese/common_wait.m4a", d.audioAsset)
    }

    @Test
    fun `unavailable engine and long sentence falls back to subtitle only`() {
        val d = plan(
            text = "这是一句比较长的动态引导话术",
            support = TtsCantoneseSupport.ENGINE_UNAVAILABLE,
            report = noReport
        )
        assertEquals(SpeechPlaybackMode.SUBTITLE_ONLY, d.mode)
        assertNull(d.speakText)
        assertNull(d.audioAsset)
        assertEquals("这是一句比较长的动态引导话术", d.subtitle)
        assertTrue(d.reason.isNotBlank())
    }

    @Test
    fun `mandarin preference never uses cantonese recording`() {
        val d = plan(
            text = "请稍等",
            pref = SpeechLanguagePreference.MANDARIN,
            support = TtsCantoneseSupport.CANTONESE_TTS,
            report = yueReport
        )
        assertEquals(SpeechPlaybackMode.MANDARIN_TTS, d.mode)
        assertEquals("请稍等", d.speakText)
        assertEquals("zh-CN", d.ttsLanguageTag)
        assertFalse(d.subtitleCantonese)
    }

    @Test
    fun `mandarin preference with no engine is subtitle only`() {
        val d = plan(
            text = "你好",
            pref = SpeechLanguagePreference.MANDARIN,
            support = TtsCantoneseSupport.ENGINE_UNAVAILABLE,
            report = noReport
        )
        assertEquals(SpeechPlaybackMode.SUBTITLE_ONLY, d.mode)
    }

    @Test
    fun `follow cantonese system uses recordings and cantonese tts`() {
        val phrase = plan(
            text = "请稍等",
            pref = SpeechLanguagePreference.FOLLOW_SYSTEM,
            support = TtsCantoneseSupport.CANTONESE_TTS,
            report = yueReport,
            systemLocaleTag = "yue-HK"
        )
        assertEquals(SpeechPlaybackMode.RECORDED_PHRASE, phrase.mode)

        val long = plan(
            text = "点击屏幕右上角的加号按钮",
            pref = SpeechLanguagePreference.FOLLOW_SYSTEM,
            support = TtsCantoneseSupport.CANTONESE_TTS,
            report = yueReport,
            cantoneseText = "点屏幕右上角个加号",
            systemLocaleTag = "zh-HK"
        )
        assertEquals(SpeechPlaybackMode.CANTONESE_TTS, long.mode)
        assertEquals("yue-HK", long.ttsLanguageTag)
    }

    @Test
    fun `follow cantonese system without cantonese tts still plays recordings and falls back long sentences`() {
        val phrase = plan(
            text = "请稍等",
            pref = SpeechLanguagePreference.FOLLOW_SYSTEM,
            support = TtsCantoneseSupport.MANDARIN_ONLY,
            report = mandarinOnlyReport,
            systemLocaleTag = "zh-HK"
        )
        assertEquals(SpeechPlaybackMode.RECORDED_PHRASE, phrase.mode)

        val long = plan(
            text = "点击屏幕右上角的加号按钮",
            pref = SpeechLanguagePreference.FOLLOW_SYSTEM,
            support = TtsCantoneseSupport.MANDARIN_ONLY,
            report = mandarinOnlyReport,
            cantoneseText = "点屏幕右上角个加号",
            systemLocaleTag = "zh-HK"
        )
        assertEquals(SpeechPlaybackMode.MANDARIN_TTS, long.mode)
        assertEquals("zh-CN", long.ttsLanguageTag)
        assertTrue(long.subtitleCantonese)
    }

    @Test
    fun `follow simplified chinese system stays mandarin even with cantonese engine`() {
        val phrase = plan(
            text = "请稍等",
            pref = SpeechLanguagePreference.FOLLOW_SYSTEM,
            support = TtsCantoneseSupport.CANTONESE_TTS,
            report = yueReport,
            systemLocaleTag = "zh-CN"
        )
        assertEquals(SpeechPlaybackMode.MANDARIN_TTS, phrase.mode)
        assertEquals("请稍等", phrase.speakText)
        assertFalse(phrase.subtitleCantonese)
    }

    @Test
    fun `muted keeps subtitle but makes no sound`() {
        val d = plan(text = "请稍等", muted = true)
        assertEquals(SpeechPlaybackMode.MUTED, d.mode)
        assertNull(d.speakText)
        assertNull(d.audioAsset)
        assertEquals("唔该等一阵", d.subtitle)
        assertTrue(d.subtitleCantonese)
    }

    @Test
    fun `empty text produces no playback`() {
        val d = plan(text = "   ")
        assertEquals(SpeechPlaybackMode.SUBTITLE_ONLY, d.mode)
        assertEquals("", d.subtitle)
        assertNull(d.speakText)
    }

    @Test
    fun `mandarin preference with only cantonese engine uses it as fallback tag`() {
        val onlyYue = TtsLocaleReport(
            availableTags = setOf("yue-HK"),
            cantoneseAvailable = true
        )
        val d = plan(
            text = "你好",
            pref = SpeechLanguagePreference.MANDARIN,
            support = TtsCantoneseSupport.CANTONESE_TTS,
            report = onlyYue
        )
        assertEquals(SpeechPlaybackMode.MANDARIN_TTS, d.mode)
        assertEquals("yue-HK", d.ttsLanguageTag)
        assertTrue(d.reason.contains("粤语引擎"))
    }

    @Test
    fun `every plan carries non blank reason for settings page`() {
        val cases = listOf(
            plan("请稍等"),
            plan("动态长句内容比较长一些"),
            plan("动态长句", support = TtsCantoneseSupport.ENGINE_UNAVAILABLE, report = noReport),
            plan("请稍等", muted = true),
            plan("你好", pref = SpeechLanguagePreference.MANDARIN)
        )
        cases.forEach { assertTrue(it.reason.isNotBlank()) }
    }
}

class SpeechLanguageSettingsTest {

    @Test
    fun `default follows system and persists across instances`() {
        val store = InMemorySpeechLanguageSettingsStore()
        val settings = SpeechLanguageSettings(store)
        assertEquals(SpeechLanguagePreference.FOLLOW_SYSTEM, settings.preference)

        settings.setPreference(SpeechLanguagePreference.CANTONESE)
        // 模拟重启：同一存储新建设置对象，从持久化恢复。
        val reloaded = SpeechLanguageSettings(store)
        assertEquals(SpeechLanguagePreference.CANTONESE, reloaded.preference)
        assertEquals(
            SpeechLanguagePreference.CANTONESE,
            store.readPreference()
        )
    }

    @Test
    fun `reset returns to follow system`() {
        val store = InMemorySpeechLanguageSettingsStore(SpeechLanguagePreference.MANDARIN)
        val settings = SpeechLanguageSettings(store)
        settings.resetToDefault()
        assertEquals(SpeechLanguagePreference.FOLLOW_SYSTEM, settings.preference)
        assertEquals(SpeechLanguagePreference.FOLLOW_SYSTEM, store.readPreference())
    }
}

package com.stuteam.secura.flow.speak

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechPlanDispatcherTest {

    private class FakeSink : SpeechAudioSink {
        val tts = mutableListOf<Pair<String, String?>>()
        val recordings = mutableListOf<String>()
        val subtitles = mutableListOf<Pair<String, Boolean>>()
        val events = mutableListOf<String>()
        var stopCount = 0

        override fun speakTts(text: String, languageTag: String?) {
            tts.add(text to languageTag)
            events.add("tts:$text")
        }

        override fun playRecording(audioAsset: String) {
            recordings.add(audioAsset)
            events.add("rec:$audioAsset")
        }

        override fun showSubtitle(text: String, cantonese: Boolean) {
            subtitles.add(text to cantonese)
            events.add("sub:$text")
        }

        override fun stopAll() {
            stopCount++
            events.add("stop")
        }
    }

    private fun ttsPlan(text: String, tag: String? = "zh-CN") = SpeechPlan(
        SpeechPlaybackMode.MANDARIN_TTS,
        speakText = text,
        ttsLanguageTag = tag,
        audioAsset = null,
        subtitle = text,
        subtitleCantonese = false,
        reason = "test"
    )

    private fun recordPlan() = SpeechPlan(
        SpeechPlaybackMode.RECORDED_PHRASE,
        speakText = null,
        ttsLanguageTag = null,
        audioAsset = "cantonese/common_wait.m4a",
        subtitle = "唔该等一阵",
        subtitleCantonese = true,
        phraseKey = "common.wait",
        reason = "test"
    )

    @Test
    fun `tts plan stops previous and speaks once with subtitle`() {
        val sink = FakeSink()
        val dispatcher = SpeechPlanDispatcher(sink)

        val token = dispatcher.dispatch(ttsPlan("你好"))

        assertEquals(1, token)
        assertEquals(1, sink.stopCount)
        assertEquals(listOf("你好" to "zh-CN"), sink.tts)
        assertEquals(1, sink.subtitles.size)
        assertTrue(sink.recordings.isEmpty())
    }

    @Test
    fun `new dispatch interrupts previous so only latest plays`() {
        val sink = FakeSink()
        val dispatcher = SpeechPlanDispatcher(sink)

        dispatcher.dispatch(ttsPlan("第一句"))
        val secondToken = dispatcher.dispatch(ttsPlan("第二句"))

        assertEquals(2, secondToken)
        assertEquals(2, sink.stopCount) // 每次新指令先 stopAll
        // 第二次播放前先打断第一句，且最后一次 TTS/字幕都是第二句。
        assertEquals(
            listOf(
                "stop", "sub:第一句", "tts:第一句",
                "stop", "sub:第二句", "tts:第二句"
            ),
            sink.events
        )
        assertEquals("第二句", sink.tts.last().first)
        assertEquals("第二句", sink.subtitles.last().first)
    }

    @Test
    fun `recording plan plays audio and cantonese subtitle without tts`() {
        val sink = FakeSink()
        val dispatcher = SpeechPlanDispatcher(sink)

        dispatcher.dispatch(recordPlan())

        assertEquals(listOf("cantonese/common_wait.m4a"), sink.recordings)
        assertTrue(sink.tts.isEmpty())
        assertEquals("唔该等一阵" to true, sink.subtitles.first())
    }

    @Test
    fun `muted plan stops sound and only shows subtitle`() {
        val sink = FakeSink()
        val dispatcher = SpeechPlanDispatcher(sink)

        dispatcher.dispatch(ttsPlan("先播一句"))
        sink.tts.clear()
        val muted = SpeechPlan(
            SpeechPlaybackMode.MUTED, null, null, null,
            subtitle = "唔该等一阵", subtitleCantonese = true, reason = "muted"
        )
        dispatcher.dispatch(muted)

        assertEquals(2, sink.stopCount)
        assertTrue(sink.tts.isEmpty())
        assertTrue(sink.recordings.isEmpty())
        assertEquals("唔该等一阵" to true, sink.subtitles.last())
    }

    @Test
    fun `subtitle only plan never invokes audio`() {
        val sink = FakeSink()
        val dispatcher = SpeechPlanDispatcher(sink)

        dispatcher.dispatch(
            SpeechPlan(
                SpeechPlaybackMode.SUBTITLE_ONLY, null, null, null,
                subtitle = "仅字幕", subtitleCantonese = false, reason = "no engine"
            )
        )
        assertTrue(sink.tts.isEmpty())
        assertTrue(sink.recordings.isEmpty())
        assertEquals("仅字幕" to false, sink.subtitles.first())
    }

    @Test
    fun `interrupt stops all and invalidates token`() {
        val sink = FakeSink()
        val dispatcher = SpeechPlanDispatcher(sink)

        val token = dispatcher.dispatch(ttsPlan("你好"))
        dispatcher.interrupt()

        assertEquals(token + 1, dispatcher.currentToken)
        assertEquals(2, sink.stopCount)
        // interrupt 不清空最近方案，便于 UI 仍显示当前字幕。
        assertEquals("你好", dispatcher.lastPlan?.speakText)
    }
}

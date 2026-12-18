package com.stuteam.secura.flow.speak

import android.media.AudioManager
import android.media.ToneGenerator

/**
 * 缓和提示音器（Android 绑定层）。【当前已停用，保留备用】
 *
 * 用 [ToneGenerator] 合成一段柔和短音，不依赖音频素材文件；
 * 音高偏低、时长短，避免突然吓到长辈。是否响由 [ChimeGate] 的间隔规则决定。
 * 现播报链路 [SpeechSpeaker] 不再调用本类；若后续要恢复播报前提示音，
 * 在 speakNext 前接入 playIfNeeded 即可。
 */
class ChimePlayer(
    private val gate: ChimeGate = ChimeGate(),
    private val toneFactory: () -> ToneGenerator? = {
        runCatching {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, VOLUME)
        }.getOrNull()
    }
) {
    private var tone: ToneGenerator? = null

    /**
     * 播报前调用。按间隔规则判断：需要响则播一声柔和提示音。
     * @return 本次是否实际响了提示音。
     */
    fun playIfNeeded(): Boolean {
        if (!gate.shouldChime()) return false
        if (tone == null) tone = toneFactory()
        val generator = tone ?: return false
        generator.startTone(ToneGenerator.TONE_PROP_BEEP, DURATION_MILLIS)
        return true
    }

    /** 打断/退出时复位间隔计时；释放音效生成器 */
    fun shutdown() {
        gate.reset()
        tone?.release()
        tone = null
    }

    companion object {
        private const val VOLUME = 60          // 0–100，中等偏轻
        private const val DURATION_MILLIS = 180
    }
}

package com.stuteam.secura.flow.speak

/**
 * 语音播放底层能力（由 Android 绑定层实现：TTS、自录音频、字幕视图）。
 * core 层只依赖该接口，不直接持有 `TextToSpeech`/`MediaPlayer`。
 */
interface SpeechAudioSink {
    /** 用 TTS 朗读；[languageTag] 为 `yue-HK`/`zh-CN`，可为 null 表示用引擎默认。 */
    fun speakTts(text: String, languageTag: String?)

    /** 播放自录粤语短句资源（[audioAsset] 为 [CantonesePhrase.audioAsset]）。 */
    fun playRecording(audioAsset: String)

    /** 更新大字字幕；[cantonese] 标识是否粤语，供字幕样式区分。 */
    fun showSubtitle(text: String, cantonese: Boolean)

    /** 立即停止 TTS 与录音（切换步骤/退出/静音时调用）。 */
    fun stopAll()
}

/**
 * 把 [SpeechPlan] 分发到 [SpeechAudioSink] 的纯逻辑编排（C-19）。
 *
 * 互斥与打断保证（完成标准：同一时刻最多一条语音，切换步骤立即打断上一条）：
 * - 每次 [dispatch] 先 [SpeechAudioSink.stopAll]，再播放新方案，因此不会叠播；
 * - [interrupt] 用于步骤切换/退出，停止当前声音并使旧回调失效；
 * - 返回的 generation token 供 Android 层在异步 onDone/onError 回调里校验，
 *   过期回调不得推进队列或重播。
 *
 * 与 C-3 [SpeechSpeaker]/[SpeakQueue] 的关系：若 A 侧仍由 SpeakQueue 断句排队，
 * 则对每个切出的短句先 `planner.plan(...)` 再 `dispatcher.dispatch(...)`；
 * 本类是可选的互斥/打断参考实现，不替代队列的断句与重播能力。
 */
class SpeechPlanDispatcher(
    private val sink: SpeechAudioSink
) {
    private var generation = 0

    /** 最近一次分发的方案；尚未分发时为 null。 */
    var lastPlan: SpeechPlan? = null
        private set

    /** 当前代数 token，每次 dispatch/interrupt 递增。 */
    val currentToken: Int get() = generation

    fun dispatch(plan: SpeechPlan): Int {
        val token = ++generation
        // 新指令先打断上一条，确保同一时刻只有一条声音。
        sink.stopAll()
        lastPlan = plan

        when (plan.mode) {
            SpeechPlaybackMode.MUTED,
            SpeechPlaybackMode.SUBTITLE_ONLY ->
                sink.showSubtitle(plan.subtitle, plan.subtitleCantonese)

            SpeechPlaybackMode.RECORDED_PHRASE -> {
                sink.showSubtitle(plan.subtitle, true)
                val asset = plan.audioAsset
                if (!asset.isNullOrBlank()) sink.playRecording(asset)
            }

            SpeechPlaybackMode.CANTONESE_TTS,
            SpeechPlaybackMode.MANDARIN_TTS -> {
                sink.showSubtitle(plan.subtitle, plan.subtitleCantonese)
                val text = plan.speakText
                if (!text.isNullOrBlank()) sink.speakTts(text, plan.ttsLanguageTag)
            }
        }
        return token
    }

    /** 立即打断当前播报并使在途回调失效（切换步骤、退出练习）。 */
    fun interrupt() {
        generation++
        sink.stopAll()
    }
}

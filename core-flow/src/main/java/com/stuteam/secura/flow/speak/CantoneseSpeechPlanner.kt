package com.stuteam.secura.flow.speak

/**
 * 单句播报的实际播放方式（C-19）。
 */
enum class SpeechPlaybackMode(val label: String) {
    /** 粤语 TTS 朗读（有地道粤语文案且系统支持粤语） */
    CANTONESE_TTS("粤语语音朗读"),

    /** 普通话 TTS 朗读（主动选择普通话，或粤语不可用/无译文时的长句回退） */
    MANDARIN_TTS("普通话语音朗读"),

    /** 播放团队自录高频粤语短句，同时显示粤语大字字幕 */
    RECORDED_PHRASE("粤语真人短句"),

    /** 没有任何可用 TTS：仅显示大字字幕，保证不崩溃、不静默 */
    SUBTITLE_ONLY("仅显示字幕（语音引擎不可用）"),

    /** 用户静音：不出声，仅保留字幕 */
    MUTED("已静音")
}

/**
 * 一句话术的播报方案。A 绑定层据此调用 TTS / 录音播放器 / 字幕视图。
 *
 * @property speakText 喂给 TTS 的文本；录音、仅字幕、静音时为 null
 * @property ttsLanguageTag TTS 语言 tag（`yue-HK`/`zh-CN`）；不朗读时为 null
 * @property audioAsset 自录粤语音频资源标识；非录音方式为 null
 * @property subtitle 大字字幕文本
 * @property subtitleCantonese 字幕是否为粤语（用于字幕样式/字号区分）
 * @property phraseKey 命中的粤语短句 key，便于埋点与资源核对
 * @property reason 降级/选择原因，供设置页“当前语音方式”展示与排查
 */
data class SpeechPlan(
    val mode: SpeechPlaybackMode,
    val speakText: String?,
    val ttsLanguageTag: String?,
    val audioAsset: String?,
    val subtitle: String,
    val subtitleCantonese: Boolean,
    val phraseKey: String? = null,
    val reason: String
)

/**
 * 粤语/普通话播报规划器（纯 Kotlin，无 Android 依赖）。
 *
 * 决策顺序（每句一次，SpeakQueue 已按句切分）：
 * 1. 空文本不播；静音只出字幕；
 * 2. 粤语系偏好（显式粤语，或跟随系统且系统语言为粤语区）下，高频固定短句优先真人录音，
 *    录音不依赖 TTS，因此粤语引擎缺失也能出声；
 * 3. 有地道粤语文案且系统支持粤语 TTS：粤语 TTS；
 * 4. 其余情况：有中文 TTS 就普通话朗读（粤语引擎不可用时动态长句回退普通话，
 *    若有粤语文案则字幕仍显示粤语）；完全无 TTS 则仅字幕兜底。
 *
 * 普通话偏好下不使用粤语录音与粤语字幕。`FOLLOW_SYSTEM` 跟随的是系统语言环境
 * （[systemLocaleTag]，如 `zh-CN`/`yue-HK`/`zh-HK`），不是“设备是否装了粤语 TTS”：
 * 简体中文系统即使有粤语引擎也默认普通话，避免主动对普通话用户说粤语。
 */
class CantoneseSpeechPlanner(
    private val library: CantonesePhraseLibrary = CantonesePhraseLibrary
) {

    fun plan(
        text: String?,
        preference: SpeechLanguagePreference,
        support: TtsCantoneseSupport,
        report: TtsLocaleReport = TtsLocaleReport(),
        muted: Boolean = false,
        scriptKey: String? = null,
        cantoneseText: String? = null,
        systemLocaleTag: String? = null
    ): SpeechPlan {
        val plain = text?.trim().orEmpty()
        val cantoneseCopy = cantoneseText?.trim()?.takeIf { it.isNotEmpty() }

        if (plain.isEmpty()) {
            return SpeechPlan(
                SpeechPlaybackMode.SUBTITLE_ONLY, null, null, null,
                subtitle = "", subtitleCantonese = false, reason = "没有需要播报的内容"
            )
        }

        val systemCantonese = systemLocaleTag?.isCantoneseSystemLocale() ?: false
        val wantsCantonese = when (preference) {
            SpeechLanguagePreference.CANTONESE -> true
            SpeechLanguagePreference.MANDARIN -> false
            SpeechLanguagePreference.FOLLOW_SYSTEM -> systemCantonese
        }

        if (muted) {
            val phrase = if (wantsCantonese) {
                library.byKey(scriptKey) ?: library.match(plain)
            } else null
            val subtitle = phrase?.cantonese ?: cantoneseCopy ?: plain
            return SpeechPlan(
                SpeechPlaybackMode.MUTED, null, null, null,
                subtitle = subtitle,
                subtitleCantonese = phrase != null || cantoneseCopy != null,
                phraseKey = phrase?.key,
                reason = "已静音，仅显示字幕"
            )
        }

        // 1. 高频粤语短句：真人录音优先。
        if (wantsCantonese) {
            val phrase = library.byKey(scriptKey) ?: library.match(plain)
            if (phrase != null) {
                return SpeechPlan(
                    SpeechPlaybackMode.RECORDED_PHRASE,
                    speakText = null,
                    ttsLanguageTag = null,
                    audioAsset = phrase.audioAsset,
                    subtitle = phrase.cantonese,
                    subtitleCantonese = true,
                    phraseKey = phrase.key,
                    reason = "命中高频粤语短句，播放真人录音并显示粤语字幕"
                )
            }
        }

        // 2. 地道粤语文案 + 粤语 TTS。
        if (wantsCantonese && cantoneseCopy != null &&
            support == TtsCantoneseSupport.CANTONESE_TTS
        ) {
            val tag = CantoneseLocalePolicy.resolveTag(support, report)
            return SpeechPlan(
                SpeechPlaybackMode.CANTONESE_TTS,
                speakText = cantoneseCopy,
                ttsLanguageTag = tag,
                audioAsset = null,
                subtitle = cantoneseCopy,
                subtitleCantonese = true,
                reason = "使用粤语 TTS 朗读"
            )
        }

        // 3. 完全没有 TTS：字幕兜底，绝不静默、不崩溃。
        if (support == TtsCantoneseSupport.ENGINE_UNAVAILABLE) {
            val subtitle = cantoneseCopy ?: plain
            return SpeechPlan(
                SpeechPlaybackMode.SUBTITLE_ONLY,
                speakText = null,
                ttsLanguageTag = null,
                audioAsset = null,
                subtitle = subtitle,
                subtitleCantonese = cantoneseCopy != null,
                reason = "语音引擎不可用，仅显示大字字幕"
            )
        }

        // 4. 普通话 TTS（主动选择，或粤语不可用/无粤语译文的长句回退）。
        val (tag, usedCantoneseEngine) = resolveMandarinTag(support, report)
        val showCantoneseSubtitle = wantsCantonese && cantoneseCopy != null
        val subtitle = if (showCantoneseSubtitle) cantoneseCopy!! else plain
        val reason = when {
            preference == SpeechLanguagePreference.MANDARIN && usedCantoneseEngine ->
                "按设置使用普通话朗读（当前仅粤语引擎，用其朗读原文）"
            preference == SpeechLanguagePreference.MANDARIN ->
                "按设置使用普通话朗读"
            support == TtsCantoneseSupport.MANDARIN_ONLY && cantoneseCopy != null ->
                "粤语引擎不可用，动态长句回退普通话朗读，字幕显示粤语"
            cantoneseCopy == null ->
                "暂无粤语译文，用普通话朗读原文"
            else -> "普通话朗读"
        }
        return SpeechPlan(
            SpeechPlaybackMode.MANDARIN_TTS,
            speakText = plain,
            ttsLanguageTag = tag,
            audioAsset = null,
            subtitle = subtitle,
            subtitleCantonese = showCantoneseSubtitle,
            reason = reason
        )
    }

    /**
     * 选普通话朗读 tag：优先非粤语的中文 tag（zh-CN/zh-Hans/zh*）；
     * 若设备只有粤语引擎，则用粤语 tag 兜底并标记 [usedCantoneseEngine]=true。
     */
    private fun resolveMandarinTag(
        support: TtsCantoneseSupport,
        report: TtsLocaleReport
    ): Pair<String?, Boolean> {
        val standardZh = report.availableTags.firstOrNull { tag ->
            tag.isChineseTag() && !tag.isCantoneseTag()
        }
        if (standardZh != null) return standardZh to false

        if (support == TtsCantoneseSupport.CANTONESE_TTS) {
            return CantoneseLocalePolicy.resolveTag(
                TtsCantoneseSupport.CANTONESE_TTS, report
            ) to true
        }
        return CantoneseLocalePolicy.MANDARIN_TAG to false
    }
}

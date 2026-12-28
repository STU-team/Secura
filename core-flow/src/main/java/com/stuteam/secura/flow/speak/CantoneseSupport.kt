package com.stuteam.secura.flow.speak

/**
 * 系统 TTS 对粤语的支持能力。
 *
 * 由 Android 绑定层（A 侧）用 `TextToSpeech.isLanguageAvailable` 探测后，
 * 通过 [TtsLocaleReport] 传入；core 层不直接依赖 `android.speech.tts`，便于 JVM 单测。
 */
enum class TtsCantoneseSupport {
    /** 存在显式粤语 locale（`yue*`），可尝试粤语朗读 */
    CANTONESE_TTS,

    /** 只有普通话/中文数据，没有粤语 */
    MANDARIN_ONLY,

    /** TTS 引擎缺失，或连中文数据都没有 */
    ENGINE_UNAVAILABLE
}

/**
 * TTS 语言探测结果。
 *
 * @param availableTags 引擎实际可用的 locale tag 集合，如 `yue-HK`、`zh-CN`
 * @param mandarinAvailable 绑定层显式判定的普通话可用标志（与 [availableTags] 取或）
 * @param cantoneseAvailable 绑定层显式判定的粤语可用标志；个别引擎把 `zh-HK` 实现为粤语时由 A 显式上报
 * @param preferredCantoneseTag 绑定层指定的粤语 tag（默认优先 `yue-HK`）
 */
data class TtsLocaleReport(
    val availableTags: Set<String> = emptySet(),
    val mandarinAvailable: Boolean = false,
    val cantoneseAvailable: Boolean = false,
    val preferredCantoneseTag: String? = null
)

/** 显式粤语语言代码：`yue` 或 `yue-*`（如 `yue-HK`）。 */
fun String.isCantoneseTag(): Boolean =
    equals("yue", ignoreCase = true) || startsWith("yue-", ignoreCase = true)

/** 中文（含普通话、繁体、粤语区）语言代码：`zh` 或 `zh-*`。 */
fun String.isChineseTag(): Boolean =
    equals("zh", ignoreCase = true) || startsWith("zh-", ignoreCase = true)

/**
 * 系统语言环境是否为粤语区（用于 `FOLLOW_SYSTEM` 决定默认讲解语言）。
 * 与 [isCantoneseTag] 的 TTS 能力判定不同：`zh-HK`/`zh-Hant-HK` 表示系统是香港中文，
 * 可推断用户偏好粤语内容（此时优先粤语录音/文案），但不代表 TTS 引擎一定能用粤语合成。
 */
fun String.isCantoneseSystemLocale(): Boolean =
    isCantoneseTag() ||
        equals("zh-HK", ignoreCase = true) ||
        startsWith("zh-HK-", ignoreCase = true) ||
        equals("zh-Hant-HK", ignoreCase = true)

/**
 * 粤语 Locale 判定与 TTS 语言 tag 选择（纯 Kotlin）。
 *
 * 注意：`zh-HK` 是香港繁体中文 locale，部分引擎用普通话读音合成，不能保证是粤语，
 * 因此这里**不**把 `zh-HK` 自动当作粤语 TTS；只有显式 `yue*` 或绑定层 `cantoneseAvailable=true`
 * 才认定粤语 TTS。若真机实测某引擎 `zh-HK` 确为粤语，由 A 侧显式上报。
 */
object CantoneseLocalePolicy {

    const val CANTONESE_TAG = "yue-HK"
    const val MANDARIN_TAG = "zh-CN"

    fun detect(report: TtsLocaleReport): TtsCantoneseSupport {
        val hasCantonese = report.cantoneseAvailable ||
            report.availableTags.any { it.isCantoneseTag() }
        if (hasCantonese) return TtsCantoneseSupport.CANTONESE_TTS

        val hasMandarin = report.mandarinAvailable ||
            report.availableTags.any { it.isChineseTag() }
        return if (hasMandarin) TtsCantoneseSupport.MANDARIN_ONLY
        else TtsCantoneseSupport.ENGINE_UNAVAILABLE
    }

    /**
     * 选择实际传给 `TextToSpeech.setLanguage` 的 tag。
     * @return 可用 tag；引擎不可用时返回 null
     */
    fun resolveTag(support: TtsCantoneseSupport, report: TtsLocaleReport): String? = when (support) {
        TtsCantoneseSupport.CANTONESE_TTS ->
            report.preferredCantoneseTag?.takeIf { it.isNotBlank() }
                ?: report.availableTags.firstOrNull { it.equals(CANTONESE_TAG, ignoreCase = true) }
                ?: report.availableTags.firstOrNull { it.isCantoneseTag() }
                ?: CANTONESE_TAG

        TtsCantoneseSupport.MANDARIN_ONLY ->
            report.availableTags.firstOrNull { it.equals(MANDARIN_TAG, ignoreCase = true) }
                ?: report.availableTags.firstOrNull { it.equals("zh-Hans", ignoreCase = true) }
                ?: report.availableTags.firstOrNull { it.isChineseTag() }
                ?: MANDARIN_TAG

        TtsCantoneseSupport.ENGINE_UNAVAILABLE -> null
    }
}

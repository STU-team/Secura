package com.stuteam.secura.flow.speak

/**
 * 语速配置。
 *
 * 面向长辈：默认 0.8 倍速，可调区间 0.6（慢）到 1.0（正常）。
 * TTS 的 [TextToSpeech.setSpeechRate] 用 1.0 为正常语速，0.8 即放慢两成。
 */
object SpeechSpeed {
    /** 最慢语速 */
    const val MIN_RATE: Float = 0.6f

    /** 最快语速 */
    const val MAX_RATE: Float = 1.0f

    /** 默认语速 */
    const val DEFAULT_RATE: Float = 0.8f

    /** 起播延迟：播报前留 0.3 秒，避免一唤起就抢话 */
    const val START_DELAY_MILLIS: Long = 300L

    /**
     * 把外部传入的语速收敛到合法区间；非法值回退默认。
     */
    fun clamp(rate: Float): Float = when {
        rate.isNaN() -> DEFAULT_RATE
        rate < MIN_RATE -> MIN_RATE
        rate > MAX_RATE -> MAX_RATE
        else -> rate
    }
}

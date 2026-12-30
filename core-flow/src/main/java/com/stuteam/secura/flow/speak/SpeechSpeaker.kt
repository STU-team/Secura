package com.stuteam.secura.flow.speak

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * C-3 语音播报器（Android 绑定层）。
 *
 * 职责：
 * - 绑定系统 [TextToSpeech]，按 [SpeakQueue] 依次朗读；
 * - 默认 0.8 倍速，可调 0.6 到 1.0；起播前留 0.3 秒延迟；
 * - 支持打断、重播、静音；
 * - 无可用 TTS 引擎或中文包缺失时，回调降级提示，不崩溃。
 *
 * 线程：TTS 初始化异步；回调派发在主线程 Handler。
 */
class SpeechSpeaker(
    private val context: Context,
    private val queue: SpeakQueue = SpeakQueue()
) {
    /** TTS 初始化结果 */
    sealed interface InitResult {
        object Ready : InitResult
        object EngineMissing : InitResult
        object LanguageMissing : InitResult
    }

    private var tts: TextToSpeech? = null
    private var initialized = false
    private var available = false
    private val handler = Handler(Looper.getMainLooper())

    /** 当前语速（已收敛到合法区间） */
    var rate: Float = SpeechSpeed.DEFAULT_RATE
        private set

    /** 一段全部播完回调 */
    var onFinished: (() -> Unit)? = null

    /** 引擎不可用回调，供上层用文字兜底提示 */
    var onUnavailable: (() -> Unit)? = null

    /** 初始化 TTS；回调在主线程派发 */
    fun init(onDone: (InitResult) -> Unit) {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS) {
                available = false
                initialized = true
                handler.post { onDone(InitResult.EngineMissing) }
                return@TextToSpeech
            }
            val langResult = tts?.setLanguage(Locale.CHINESE)
            available = langResult != null &&
                langResult != TextToSpeech.LANG_MISSING_DATA &&
                langResult != TextToSpeech.LANG_NOT_SUPPORTED
            initialized = true
            applyRate(rate)
            handler.post {
                onDone(if (available) InitResult.Ready else InitResult.LanguageMissing)
            }
        }
        bindProgressListener()
    }

    private fun bindProgressListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { /* 句开始 */ }

            override fun onDone(utteranceId: String?) {
                queue.onItemDone()
                if (queue.remaining() == 0) {
                    handler.post { onFinished?.invoke() }
                } else {
                    speakNext()
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                queue.interrupt()
                handler.post { onUnavailable?.invoke() }
            }
        })
    }

    /** 设置语速（自动收敛到 0.6–1.0），立即生效 */
    fun setRate(rate: Float) {
        this.rate = SpeechSpeed.clamp(rate)
        applyRate(this.rate)
    }

    private fun applyRate(rate: Float) {
        tts?.setSpeechRate(rate)
    }

    /**
     * 播报一段文本。先断句入队；引擎不可用时走降级回调。
     * @return 切出的句子数；0 表示空文本。
     */
    fun speak(text: String?): Int {
        val count = queue.enqueue(text)
        if (count == 0) return 0
        if (!initialized || !available) {
            onUnavailable?.invoke()
            return count
        }
        // 首句留 0.3 秒起播延迟，避免唤起瞬间抢话
        handler.postDelayed({ speakNext() }, SpeechSpeed.START_DELAY_MILLIS)
        return count
    }

    /**
     * 立即播报一段文本（C-22 风险/核对清单抢占专用）。
     *
     * 与 [speak] 的区别：跳过 [SpeechSpeed.START_DELAY_MILLIS] 起播延迟，
     * 入队后立刻喂给 TTS；调用前应先 [interrupt] 停掉上一条，避免旧句延迟回调抢播。
     * @return 切出的句子数；0 表示空文本。
     */
    fun speakImmediate(text: String?): Int {
        val count = queue.enqueue(text)
        if (count == 0) return 0
        if (!initialized || !available) {
            onUnavailable?.invoke()
            return count
        }
        speakNext()
        return count
    }

    /**
     * 命中唤醒后的短促应答（默认「我在」）。
     * 打断队列里的旧内容直接应答；引擎不可用时走降级回调。
     * @return 应答是否入队；false 表示应答句为空或引擎不可用。
     */
    fun replyToWake(reply: String? = DEFAULT_WAKE_REPLY): Boolean {
        val line = reply?.trim().orEmpty()
        if (line.isEmpty()) return false
        if (!initialized || !available) {
            onUnavailable?.invoke()
            return false
        }
        queue.interrupt()
        val count = queue.enqueue(line)
        if (count == 0) return false
        handler.postDelayed({ speakNext() }, SpeechSpeed.START_DELAY_MILLIS)
        return true
    }

    /** 取队列下一句朗读；静音下不喂给引擎 */
    private fun speakNext() {
        val item = queue.next() ?: return
        if (queue.muted) return
        val utteranceId = "secura-${System.nanoTime()}"
        tts?.speak(item.text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    /** 打断当前播报，清空队列 */
    fun interrupt() {
        handler.removeCallbacksAndMessages(null)
        queue.interrupt()
        tts?.stop()
    }

    /** 重播上一条；无可重播内容返回 false */
    fun replay(): Boolean {
        val ok = queue.replayLast()
        if (ok && available) speakNext()
        return ok
    }

    /** 静音开关：true 停止朗读，false 继续；不清除已提交内容 */
    fun setMuted(muted: Boolean) {
        queue.setMuted(muted)
        if (muted) tts?.stop()
    }

    fun isMuted(): Boolean = queue.muted

    companion object {
        private const val DEFAULT_WAKE_REPLY = "我在"
    }

    /** 释放引擎，退出护航时调用 */
    fun shutdown() {
        handler.removeCallbacksAndMessages(null)
        queue.reset()
        tts?.stop()
        tts?.shutdown()
        tts = null
        initialized = false
        available = false
    }
}

package com.stuteam.secura.flow.speak

import com.stuteam.secura.flow.usageguide.SpeechSink

/**
 * C-22 [SpeechSink] 的 Android 实现，把互斥仲裁器接到 C-3 [SpeechSpeaker]。
 *
 * - 普通步骤：[SpeechSpeaker.speak]（内部清旧队列、QUEUE_FLUSH，保留起播延迟）；
 * - 风险/清单/提醒：[SpeechSpeaker.speakImmediate]，跳过 0.3s 起播延迟尽快出声；
 * - [stop] 同步执行 interrupt：撤掉主线程延迟回调、清空队列、tts.stop()。
 *
 * 注意：仲裁器已保证“先 stop 再 urgent”，这里的 stop 与 speakImmediate 内部的
 * 队列清理是双保险，不改变 C-3 既有播报行为。
 */
class SpeakerSpeechSink(
    private val speaker: SpeechSpeaker
) : SpeechSink {
    override fun stop() {
        speaker.interrupt()
    }

    override fun speakStep(text: String) {
        speaker.speak(text)
    }

    override fun speakUrgent(text: String) {
        speaker.speakImmediate(text)
    }
}

package com.stuteam.secura.flow.speak

/**
 * 播报队列的运行状态。Android TTS 绑定层据此决定是否继续喂下一句。
 */
enum class SpeakState {
    /** 空闲，没有待播内容 */
    IDLE,

    /** 有待播句子，等待引擎起播（含 0.3 秒起播延迟） */
    PENDING,

    /** 正在朗读当前句 */
    SPEAKING,

    /** 被打断，队列已清空 */
    INTERRUPTED,

    /** 全部句子播完 */
    FINISHED,

    /** 静音期间挂起，不朗读但保留队列 */
    MUTED
}

/**
 * 一段播报任务拆解出的播放单元。
 *
 * @property text 单句文本，已由 [SentenceSplitter] 切好
 * @property isRepeat 是否为重播上一条内容
 */
data class SpeakQueueItem(val text: String, val isRepeat: Boolean = false)

/**
 * 播报队列（纯 Kotlin，不含 Android 依赖）。
 *
 * 职责：
 * - 接收一段文本，断句后形成有序队列；
 * - 维护当前句、已播/待播状态；
 * - 支持静音、打断清空、重播上一条；
 * - 不直接调用 TTS，由 Android 绑定层按状态取句朗读。
 *
 * 边界：队列只做编排，不处理语速、音色、引擎可用性；
 * 无 TTS 引擎时的降级提示在 Android 层兜底。
 */
class SpeakQueue(
    private val splitter: SentenceSplitter = SentenceSplitter
) {
    var state: SpeakState = SpeakState.IDLE
        private set

    /** 当前正在播/待播的句子；空队列时为 null */
    var current: SpeakQueueItem? = null
        private set

    private val pending = ArrayDeque<SpeakQueueItem>()

    /** 最近一次完整朗读的句子，供重播取用 */
    private var lastSpoken: String? = null

    /** 是否静音：静音时不朗读，但不清空队列上下文 */
    var muted: Boolean = false
        private set

    fun isMuted(): Boolean = muted

    /** 提交一段新文本，清空旧队列后入队；返回切出的句子数 */
    fun enqueue(text: String?): Int {
        pending.clear()
        current = null
        val sentences = splitter.split(text)
        sentences.forEach { pending.add(SpeakQueueItem(it)) }
        if (pending.isEmpty()) {
            state = SpeakState.IDLE
            return 0
        }
        state = if (muted) SpeakState.MUTED else SpeakState.PENDING
        return pending.size
    }

    /**
     * 取出下一句交给引擎朗读。
     * @return 下一句；队列空返回 null。静音下仍返回句子，但绑定层不应出声。
     */
    fun next(): SpeakQueueItem? {
        if (pending.isEmpty()) {
            current = null
            return null
        }
        val item = pending.removeFirst()
        current = item
        lastSpoken = item.text
        state = if (muted) SpeakState.MUTED else SpeakState.SPEAKING
        return item
    }

    /** 当前句播完，推进队列；没有后续则进入 FINISHED */
    fun onItemDone() {
        if (pending.isEmpty()) {
            current = null
            state = SpeakState.FINISHED
        } else {
            state = if (muted) SpeakState.MUTED else SpeakState.PENDING
        }
    }

    /** 打断：清空队列与当前句，进入 INTERRUPTED */
    fun interrupt() {
        pending.clear()
        current = null
        state = SpeakState.INTERRUPTED
    }

    /**
     * 重播上一条。把最近一句重新入队头部；没有可重播内容返回 false。
     */
    fun replayLast(): Boolean {
        val last = lastSpoken ?: return false
        pending.addFirst(SpeakQueueItem(last, isRepeat = true))
        state = if (muted) SpeakState.MUTED else SpeakState.PENDING
        return true
    }

    /** 全局静音开关；切到静音不打断已提交内容，取消静音后继续 */
    fun setMuted(muted: Boolean) {
        this.muted = muted
        when {
            muted && (state == SpeakState.SPEAKING || state == SpeakState.PENDING) ->
                state = SpeakState.MUTED
            !muted && state == SpeakState.MUTED -> state = SpeakState.PENDING
        }
    }

    /** 剩余待播句数 */
    fun remaining(): Int = pending.size

    /** 清空全部上下文，回到 IDLE */
    fun reset() {
        pending.clear()
        current = null
        lastSpoken = null
        state = SpeakState.IDLE
    }
}

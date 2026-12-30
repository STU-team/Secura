package com.stuteam.secura.capture

/** 同一帧的空结果和超时也只试一次。页面更换或会话结束时丢弃迟到回调。 */
internal class FrameCache<T> {
    private var frame: Int? = null
    private var generation = 0L
    private var awaiting = false
    private var hit: T? = null
    fun begin(key: Int): Long? {
        if (frame == key) return null
        clear()
        frame = key
        awaiting = true
        return generation
    }
    fun pending(ticket: Long) = awaiting && ticket == generation
    fun finish(ticket: Long, result: T?): Boolean {
        if (!pending(ticket)) return false
        awaiting = false
        hit = result
        return true
    }
    fun expire(ticket: Long) { finish(ticket, null) }
    fun value(key: Int) = hit.takeIf { frame == key }
    fun clear() {
        generation++
        frame = null
        hit = null
        awaiting = false
    }
}

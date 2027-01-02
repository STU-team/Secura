package com.stuteam.secura.usageguide

/** 跟练主线程只保留最早的刷新时间，连续无障碍事件不能无限推迟识别。 */
internal class RefreshDeadline {
    private var pending: Long? = null

    fun request(now: Long, delay: Long): Long? {
        val deadline = now + delay
        if (pending?.let { it <= deadline } == true) return null
        pending = deadline
        return deadline
    }

    fun clear() {
        pending = null
    }
}

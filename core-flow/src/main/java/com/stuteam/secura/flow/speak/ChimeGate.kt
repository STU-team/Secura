package com.stuteam.secura.flow.speak

/**
 * 提示音间隔规则（纯 Kotlin，可单测）。
 *
 * 规则：每句播报前响一声缓和提示音；若距上一句播报时刻不超过 [SILENT_GAP_MILLIS]，
 * 视为同一段连续播报，跳过提示音，避免两句之间反复叮人。
 *
 * 计时源由外部注入 [now]，测试用固定时间戳，不依赖系统时钟。
 */
class ChimeGate(
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private var lastSpeakAt: Long = -1L

    /**
     * 播报前调用：是否需要先响提示音。
     * 首次播报、距上一句超过阈值 → 响；连续播报（≤阈值）→ 不响。
     * 调用后记录本次时刻。
     */
    fun shouldChime(): Boolean {
        val now = clock()
        val should = lastSpeakAt < 0L || now - lastSpeakAt > SILENT_GAP_MILLIS
        lastSpeakAt = now
        return should
    }

    /** 打断/复位后清空计时，下次播报重新响第一声 */
    fun reset() {
        lastSpeakAt = -1L
    }

    companion object {
        /** 两句间隔阈值：≤5 秒不响提示音 */
        const val SILENT_GAP_MILLIS: Long = 5_000L
    }
}

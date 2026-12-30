package com.stuteam.secura.flow.learning

/**
 * 一个可清理的临时缓存目标（如 OCR 结果、截图位图引用、语音队列、页面快照）。
 * 实现方负责把自身持有的临时引用/缓存清空；不负责删除用户持久化学习数据。
 */
interface TransientCache {
    val name: String
    fun clear()
}

/** 一次清理的结果：成功目标名与失败目标的错误信息（不抛异常，避免一个缓存失败挡住其余清理）。 */
data class CleanupReport(
    val cleared: List<String>,
    val failures: Map<String, String>
) {
    val isClean: Boolean get() = failures.isEmpty()
}

/**
 * C-23 会话清理编排器（纯 Kotlin，可单测）。
 *
 * 退出引导时依次清空所有 [caches]，最后执行 [releaseReferences] 释放会话级堆引用；
 * 单个目标抛异常只记录到 [CleanupReport.failures]，不影响其他目标与引用释放。
 * 清理幂等：重复调用安全（各目标 clear 自身应可重复执行）。
 */
class SessionCleaner(
    private val caches: List<TransientCache> = emptyList(),
    private val releaseReferences: () -> Unit = {}
) {
    fun cleanup(): CleanupReport {
        val cleared = mutableListOf<String>()
        val failures = linkedMapOf<String, String>()

        caches.forEach { cache ->
            runCatching { cache.clear() }
                .onSuccess { cleared += cache.name }
                .onFailure { e ->
                    failures[cache.name] = e.message ?: e.javaClass.simpleName
                }
        }

        runCatching { releaseReferences() }
            .onSuccess { cleared += REFERENCE_TARGET }
            .onFailure { e ->
                failures[REFERENCE_TARGET] = e.message ?: e.javaClass.simpleName
            }

        return CleanupReport(cleared, failures)
    }

    companion object {
        const val REFERENCE_TARGET = "releaseReferences"
    }
}

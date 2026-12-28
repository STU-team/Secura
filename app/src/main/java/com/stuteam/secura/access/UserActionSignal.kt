package com.stuteam.secura.access

enum class ActionSignalKind { CLICK, LONG_PRESS, SCROLL, WINDOW_CHANGED, CONTENT_CHANGED, SHIELD_OUTSIDE_TOUCH }

data class RawActionEvent(
    val kind: ActionSignalKind,
    val packageName: String,
    val windowId: Int,
    val className: String,
    val text: String,
    val contentDescription: String,
    val password: Boolean,
    val centerX: Int,
    val centerY: Int,
    val eventTimeMs: Long,
    val receivedAtMs: Long
)

data class UserActionSignal(
    val kind: ActionSignalKind,
    val packageName: String,
    val windowId: Int,
    val simpleClassName: String,
    val label: String,
    val passwordField: Boolean,
    val centerX: Int,
    val centerY: Int,
    val eventTimeMs: Long,
    val latencyMs: Long
)

/** A-20 脱敏、去重、节流与延迟统计（纯 Kotlin，可单测） */
class UserActionSignalEngine(
    private val ownPackage: String,
    private val clickDedupMs: Long = 180L,
    private val contentThrottleMs: Long = 180L,
    private val windowDedupMs: Long = 100L
) {
    private val lastEmittedAt = mutableMapOf<String, Long>()
    private val latencyWindow = ArrayDeque<Long>()
    var emittedTotal: Int = 0
        private set
    var droppedTotal: Int = 0
        private set

    fun process(raw: RawActionEvent, clockMs: Long = raw.receivedAtMs): UserActionSignal? {
        if (raw.kind != ActionSignalKind.SHIELD_OUTSIDE_TOUCH && raw.packageName == ownPackage) {
            droppedTotal++
            return null
        }
        val dedupKey = when (raw.kind) {
            ActionSignalKind.CLICK, ActionSignalKind.LONG_PRESS -> {
                "tap:${raw.kind}:${raw.packageName}:${raw.centerX / 48}:${raw.centerY / 48}"
            }
            ActionSignalKind.WINDOW_CHANGED -> "win:${raw.packageName}:${raw.windowId}"
            ActionSignalKind.CONTENT_CHANGED -> "content:${raw.packageName}:${raw.windowId}"
            ActionSignalKind.SCROLL -> "scroll:${raw.packageName}:${raw.windowId}"
            ActionSignalKind.SHIELD_OUTSIDE_TOUCH -> "shield"
        }
        val windowMs = when (raw.kind) {
            ActionSignalKind.CLICK, ActionSignalKind.LONG_PRESS -> clickDedupMs
            ActionSignalKind.WINDOW_CHANGED -> windowDedupMs
            ActionSignalKind.CONTENT_CHANGED, ActionSignalKind.SCROLL -> contentThrottleMs
            ActionSignalKind.SHIELD_OUTSIDE_TOUCH -> 350L
        }
        val prev = lastEmittedAt[dedupKey]
        if (prev != null && clockMs - prev in 0 until windowMs) {
            droppedTotal++
            return null
        }
        lastEmittedAt[dedupKey] = clockMs
        val label = when {
            raw.password || raw.kind == ActionSignalKind.SHIELD_OUTSIDE_TOUCH -> ""
            else -> raw.text.ifBlank { raw.contentDescription }.replace(Regex("\\s+"), " ").trim().take(24)
        }
        val latency = (clockMs - raw.eventTimeMs).coerceIn(0L, 60_000L)
        latencyWindow.addLast(latency)
        while (latencyWindow.size > 64) latencyWindow.removeFirst()
        emittedTotal++
        return UserActionSignal(
            kind = raw.kind,
            packageName = if (raw.kind == ActionSignalKind.SHIELD_OUTSIDE_TOUCH) "" else raw.packageName,
            windowId = raw.windowId,
            simpleClassName = raw.className.substringAfterLast('.').take(40),
            label = label,
            passwordField = raw.password,
            centerX = raw.centerX,
            centerY = raw.centerY,
            eventTimeMs = raw.eventTimeMs,
            latencyMs = latency
        )
    }

    fun averageLatencyMs(): Double =
        if (latencyWindow.isEmpty()) 0.0 else latencyWindow.sum().toDouble() / latencyWindow.size

    fun reset() {
        lastEmittedAt.clear()
        latencyWindow.clear()
        emittedTotal = 0
        droppedTotal = 0
    }
}

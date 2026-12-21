package com.stuteam.secura.guard

import com.stuteam.secura.flow.GuideState

/** 护航态唯一入口，按键与语音唤醒都从这里改状态，后续识别结果也接这里 */
object GuardController {

    enum class Trigger {
        VOLUME_KEY,
        MANUAL,
        VOICE_WAKE,
        UNKNOWN
    }

    interface Listener {
        fun onGuardStateChanged(state: GuideState, trigger: Trigger)
    }

    private val listeners = mutableListOf<Listener>()

    var state: GuideState = GuideState.IDLE
        private set

    var blockReason: String? = null
        private set

    val isGuarding: Boolean
        get() = state == GuideState.GUIDING

    fun enter(trigger: Trigger) {
        if (state == GuideState.BLOCKED) return
        blockReason = null
        switchTo(GuideState.GUIDING, trigger)
    }

    fun block(reason: String) {
        blockReason = reason
        if (state == GuideState.BLOCKED) return
        state = GuideState.BLOCKED
        notifyAll(Trigger.UNKNOWN)
    }

    fun exit() {
        blockReason = null
        switchTo(GuideState.IDLE, Trigger.UNKNOWN)
    }

    fun toggle(trigger: Trigger) {
        if (isGuarding) exit() else enter(trigger)
    }

    fun addListener(listener: Listener) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    private fun switchTo(next: GuideState, trigger: Trigger) {
        if (state == next) return
        state = next
        notifyAll(trigger)
    }

    private fun notifyAll(trigger: Trigger) {
        listeners.toList().forEach { it.onGuardStateChanged(state, trigger) }
    }
}

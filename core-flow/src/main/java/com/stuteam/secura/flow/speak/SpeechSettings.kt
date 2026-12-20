package com.stuteam.secura.flow.speak

/**
 * 语音设置持久化抽象（C-6）。
 *
 * Android 层用 SharedPreferences 实现；测试层可用内存实现，避免依赖 Android 运行时。
 * 键名与默认值在 [SpeechSettings] 常量中统一，避免读写两侧漂移。
 */
interface SpeechSettingsStore {
    /** 读语速（0.6–1.0）；缺失返回默认值 */
    fun readRate(): Float

    /** 写语速（写入前收敛到合法区间） */
    fun writeRate(rate: Float)

    /** 读静音开关；缺失返回 false */
    fun readMuted(): Boolean

    /** 写静音开关 */
    fun writeMuted(muted: Boolean)
}

/**
 * 语音设置模型（纯 Kotlin，可单测）。
 *
 * 职责：
 * - 持有当前语速与静音状态，语速经 [SpeechSpeed.clamp] 收敛；
 * - 变更后写入 [store] 持久化，重启后从存储恢复；
 * - 不直接调用 TTS，运行时播报由 [SpeechSpeaker] 消费。
 *
 * 边界：只负责取值、收敛与落盘，不打断队列、不播话术。
 */
class SpeechSettings(
    private val store: SpeechSettingsStore
) {
    /** 当前语速（已收敛到 0.6–1.0），启动时从存储读取 */
    var rate: Float = SpeechSpeed.clamp(store.readRate())
        private set

    /** 当前是否静音；启动时从存储读取 */
    var muted: Boolean = store.readMuted()
        private set

    /**
     * 更新语速并持久化；非法值收敛到区间。
     * @return 收敛后的实际语速
     */
    fun setRate(rate: Float): Float {
        this.rate = SpeechSpeed.clamp(rate)
        store.writeRate(this.rate)
        return this.rate
    }

    /** 更新静音开关并持久化 */
    fun setMuted(muted: Boolean) {
        this.muted = muted
        store.writeMuted(muted)
    }

    /** 恢复默认设置并持久化 */
    fun resetToDefaults() {
        rate = SpeechSpeed.DEFAULT_RATE
        muted = false
        store.writeRate(rate)
        store.writeMuted(muted)
    }

    companion object {
        /** 持久化键名，供 Android 层 SharedPreferences 对齐 */
        const val KEY_RATE = "secura.speech.rate"
        const val KEY_MUTED = "secura.speech.muted"
    }
}

/**
 * 内存实现，供单测与无持久化场景使用。
 */
class InMemorySpeechSettingsStore(
    private var rate: Float = SpeechSpeed.DEFAULT_RATE,
    private var muted: Boolean = false
) : SpeechSettingsStore {
    override fun readRate(): Float = rate
    override fun writeRate(rate: Float) { this.rate = SpeechSpeed.clamp(rate) }
    override fun readMuted(): Boolean = muted
    override fun writeMuted(muted: Boolean) { this.muted = muted }
}

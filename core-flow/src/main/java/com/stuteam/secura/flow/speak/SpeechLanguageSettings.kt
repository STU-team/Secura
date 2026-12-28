package com.stuteam.secura.flow.speak

/**
 * 用户在“我的页-语音设置”选择的讲解语言偏好（C-19）。
 */
enum class SpeechLanguagePreference {
    /** 跟随系统：系统有粤语 TTS 走粤语策略，否则普通话 */
    FOLLOW_SYSTEM,

    /** 始终普通话（不使用粤语录音） */
    MANDARIN,

    /** 优先粤语：高频短句用自录粤语，长句按能力走粤语 TTS 或回退普通话 */
    CANTONESE
}

/**
 * 语言偏好持久化抽象。与 C-6 的语速/静音 [SpeechSettingsStore] 分开，
 * 避免给既有接口加方法而影响 app 层实现；Android 层用 SharedPreferences 实现。
 */
interface SpeechLanguageSettingsStore {
    fun readPreference(): SpeechLanguagePreference
    fun writePreference(preference: SpeechLanguagePreference)
}

/**
 * 语言偏好设置模型（纯 Kotlin，可单测）。启动时从 [store] 恢复，变更即落盘，
 * 满足“重启后设置保持”。只负责取值与持久化，不直接驱动 TTS。
 */
class SpeechLanguageSettings(
    private val store: SpeechLanguageSettingsStore
) {
    var preference: SpeechLanguagePreference = store.readPreference()
        private set

    fun setPreference(preference: SpeechLanguagePreference) {
        this.preference = preference
        store.writePreference(preference)
    }

    fun resetToDefault() = setPreference(SpeechLanguagePreference.FOLLOW_SYSTEM)

    companion object {
        const val KEY_LANGUAGE = "secura.speech.language"
    }
}

/** 内存实现，供单测与无持久化场景。 */
class InMemorySpeechLanguageSettingsStore(
    private var preference: SpeechLanguagePreference = SpeechLanguagePreference.FOLLOW_SYSTEM
) : SpeechLanguageSettingsStore {
    override fun readPreference(): SpeechLanguagePreference = preference
    override fun writePreference(preference: SpeechLanguagePreference) {
        this.preference = preference
    }
}

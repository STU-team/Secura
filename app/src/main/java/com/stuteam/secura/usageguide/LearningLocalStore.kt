package com.stuteam.secura.usageguide

import android.content.Context
import com.stuteam.secura.flow.learning.FunnelStore

private class SharedPrefsKv(context: Context, fileName: String) : LocalKeyValue {
    private val sp = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
    override fun get(key: String): String? = sp.getString(key, null)
    override fun put(key: String, value: String) { sp.edit().putString(key, value).apply() }
    override fun clear() { sp.edit().clear().apply() }
}

object LearningLocalStore {
    private const val PROGRESS_FILE = "guide_learning_progress"
    private const val PRESET_FILE = "family_local_preset"
    private const val PRESET_KEY = "preset_fields"
    private const val LEVEL_PREFS = "usage_guide_progress"
    private const val FUNNEL_FILE = "guide_learning_funnel"

    fun progressStore(context: Context): LocalLessonProgressStore =
        LocalLessonProgressStore(SharedPrefsKv(context.applicationContext, PROGRESS_FILE))

    /** C-23 脱敏学习漏斗存储（独立文件，一键清除时一并清空）。 */
    fun funnelStore(context: Context): FunnelStore =
        LocalFunnelStore(SharedPrefsKv(context.applicationContext, FUNNEL_FILE))

    fun loadPreset(context: Context): FamilyLocalPreset =
        LocalLearningCodec.decodePreset(
            context.applicationContext.getSharedPreferences(PRESET_FILE, Context.MODE_PRIVATE)
                .getString(PRESET_KEY, null)
        )

    fun savePreset(context: Context, preset: FamilyLocalPreset) {
        context.applicationContext.getSharedPreferences(PRESET_FILE, Context.MODE_PRIVATE)
            .edit().putString(PRESET_KEY, LocalLearningCodec.encodePreset(preset)).apply()
    }

    /** 一键清除：学习进度、常用信息预置与本机 L1-L3 练习阶段偏好全部清空；平时杀进程不清 */
    fun clearAllLocalData(context: Context) {
        val app = context.applicationContext
        app.getSharedPreferences(PROGRESS_FILE, Context.MODE_PRIVATE).edit().clear().apply()
        app.getSharedPreferences(PRESET_FILE, Context.MODE_PRIVATE).edit().clear().apply()
        app.getSharedPreferences(LEVEL_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        app.getSharedPreferences(FUNNEL_FILE, Context.MODE_PRIVATE).edit().clear().apply()
    }
}

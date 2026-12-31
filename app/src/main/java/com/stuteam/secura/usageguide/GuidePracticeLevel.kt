package com.stuteam.secura.usageguide

import android.content.Context

enum class GuidePracticeLevel(val code: Int, val label: String, val hintLine: String) {
    L1(1, "带着做", "圈出按钮跟着点"),
    L2(2, "少提示", "看高亮，先听简短提示"),
    L3(3, "自己试", "看高亮，自己试着做");

    companion object {
        fun fromCode(code: Int): GuidePracticeLevel = entries.firstOrNull { it.code == code } ?: L1
    }
}

object GuidePracticeLevelStore {
    private const val PREFS_NAME = "usage_guide_progress"
    private const val KEY_PREFIX = "guide_level_"

    fun load(context: Context, guideId: String): GuidePracticeLevel {
        val code = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_PREFIX + guideId, GuidePracticeLevel.L1.code)
        return GuidePracticeLevel.fromCode(code)
    }

    /** A-24/A-21 撤架：区分用户是否显式选过档位；未选过返回 null，交给 C-17 按完成次数推荐。 */
    fun loadSaved(context: Context, guideId: String): GuidePracticeLevel? {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!sp.contains(KEY_PREFIX + guideId)) return null
        return GuidePracticeLevel.fromCode(sp.getInt(KEY_PREFIX + guideId, GuidePracticeLevel.L1.code))
    }

    fun save(context: Context, guideId: String, level: GuidePracticeLevel) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_PREFIX + guideId, level.code)
            .apply()
    }
}

package com.stuteam.secura.usageguide

import android.content.Context

enum class GuidePracticeLevel(val code: Int, val label: String, val hintLine: String) {
    L1(1, "带着做", "圈出按钮跟着点"),
    L2(2, "少提示", "先给短句8秒后再圈"),
    L3(3, "自己试", "先不圈自己试着点");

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

    fun save(context: Context, guideId: String, level: GuidePracticeLevel) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_PREFIX + guideId, level.code)
            .apply()
    }
}

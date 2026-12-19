package com.stuteam.secura.flow.script

/**
 * 话术占位符插值。
 *
 * 话术模板里用 `{key}` 占位，运行时用识别结果中的具体内容替换；
 * 提供了映射里没有的 key 时保留原样，不报错、不吞句。
 */
object ScriptInterpolator {

    private val PLACEHOLDER = Regex("\\{([a-zA-Z_][a-zA-Z0-9_]*)}")

    /**
     * 把 [template] 里的 `{key}` 用 [values] 对应值替换。
     * 缺失的占位符原样保留，避免出现空括号或截断。
     */
    fun interpolate(template: String?, values: Map<String, String>): String {
        if (template.isNullOrBlank()) return ""
        return PLACEHOLDER.replace(template) { match ->
            val key = match.groupValues[1]
            values[key] ?: match.value
        }
    }
}

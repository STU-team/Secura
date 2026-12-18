package com.stuteam.secura.flow.script

import android.content.Context
import com.stuteam.secura.recognize.SceneType
import org.json.JSONObject

/**
 * 从 assets `scripts.json` 加载话术的 Android 绑定层。
 *
 * 数据源文件：`core-flow/src/main/assets/scripts.json`，与 [ScriptLoader.DEFAULT_SCRIPTS] 同源。
 * 解析失败时回退到内置 [ScriptLoader] 默认表，保证话术不缺失、不崩溃。
 *
 * 说明：JSON 解析用 Android 内置 `org.json`，不新增第三方依赖。
 */
class AssetScriptLoader(
    context: Context,
    fallback: ScriptLoader = ScriptLoader()
) {
    private val loader: ScriptLoader

    init {
        loader = runCatching {
            val json = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
            parse(json)
        }.getOrElse { fallback }
    }

    private fun parse(json: String): ScriptLoader {
        val root = JSONObject(json)
        val scenes = root.getJSONObject("scenes")
        val map = mutableMapOf<SceneType, SceneScript>()

        for (type in SceneType.values()) {
            if (!scenes.has(type.name)) continue
            val obj = scenes.getJSONObject(type.name)
            val steps = obj.getJSONArray("steps").let { arr ->
                List(arr.length()) { i ->
                    val s = arr.getJSONObject(i)
                    ScriptStep(
                        index = s.getInt("index"),
                        displayText = s.getString("displayText"),
                        speakText = s.getString("speakText")
                    )
                }
            }
            val fallback = if (obj.has("fallback") && !obj.isNull("fallback")) {
                obj.getString("fallback")
            } else null
            val extra = if (obj.has("extra") && !obj.isNull("extra")) {
                obj.getString("extra")
            } else null
            val riskOnly = obj.optBoolean("riskOnly", false)
            map[type] = SceneScript(steps, fallback, extra, riskOnly)
        }
        return ScriptLoader(map)
    }

    fun speakFor(scene: SceneType, stepIndex: Int): String? = loader.speakFor(scene, stepIndex)
    fun displayFor(scene: SceneType, stepIndex: Int): String? = loader.displayFor(scene, stepIndex)
    fun fallbackOf(scene: SceneType): String? = loader.fallbackOf(scene)
    fun extraOf(scene: SceneType): String? = loader.extraOf(scene)
    fun isRiskOnly(scene: SceneType): Boolean = loader.isRiskOnly(scene)

    companion object {
        private const val ASSET_NAME = "scripts.json"
    }
}

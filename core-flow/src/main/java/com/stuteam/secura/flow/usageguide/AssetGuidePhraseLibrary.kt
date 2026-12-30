package com.stuteam.secura.flow.usageguide

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 从 assets `guide_phrases.json` 加载 C-21 话术表的 Android 绑定层。
 *
 * 与 [com.stuteam.secura.flow.script.AssetScriptLoader] 同一模式：
 * JSON 解析用 Android 内置 `org.json`，不新增第三方依赖；
 * 资源缺失或解析失败时整体回退到 [GuidePhraseLibrary] 内置表，保证话术不缺失、不崩溃。
 *
 * 注意：full/short 的权威内容仍是各引导 JSON 的 hintFull/hintShort；
 * 本资源只承载通用池与可选的单步 wrong/praise 覆盖。
 */
class AssetGuidePhraseLibrary(
    context: Context,
    fallback: GuidePhraseLibrary = GuidePhraseLibrary()
) {
    val library: GuidePhraseLibrary = runCatching {
        val json = context.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
        parse(json)
    }.getOrElse { fallback }

    fun resolver(): GuidePhraseResolver = GuidePhraseResolver(library)

    private fun parse(json: String): GuidePhraseLibrary {
        val root = JSONObject(json)
        val defaultPools = GuidePhrasePools.default()

        val poolsObj = root.optJSONObject("pools")
        val pools = if (poolsObj == null) {
            defaultPools
        } else {
            GuidePhrasePools(
                wrong = poolsObj.optJSONArray("wrong").toStringList().ifEmpty { defaultPools.wrong },
                praise = poolsObj.optJSONArray("praise").toStringList().ifEmpty { defaultPools.praise },
                reviewPadding = poolsObj.optJSONArray("reviewPadding").toStringList()
                    .ifEmpty { defaultPools.reviewPadding },
                fallbackFull = poolsObj.optString("fallbackFull").ifBlank { defaultPools.fallbackFull },
                fallbackShort = poolsObj.optString("fallbackShort").ifBlank { defaultPools.fallbackShort }
            )
        }

        val overrides = linkedMapOf<String, String>()
        root.optJSONObject("overrides")?.let { obj ->
            obj.keys().forEach { key ->
                obj.optString(key).takeIf { it.isNotBlank() }?.let { overrides[key] = it }
            }
        }

        return GuidePhraseLibrary(overrides = overrides, pools = pools)
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return List(length()) { optString(it) }.filter { it.isNotBlank() }
    }

    companion object {
        private const val ASSET_NAME = "guide_phrases.json"
    }
}

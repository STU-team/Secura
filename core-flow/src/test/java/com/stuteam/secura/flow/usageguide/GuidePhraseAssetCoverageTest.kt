package com.stuteam.secura.flow.usageguide

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * C-21 资源与全量引导覆盖：
 * 1. `guide_phrases.json` 可解析、长度合规、与 Kotlin 内置表同源；
 * 2. 资源里每个 override key 都指向真实存在的 guideId.stepId；
 * 3. 已入库的全部引导（当前 25 个 JSON，catalog 32 项中未建内容的 7 项随 B 补齐）
 *    每一步四通道话术都非空，full/short 与引导 JSON 的 hintFull/hintShort 一致；
 * 4. 若引导 JSON 未来显式引用 `*Key` 话术 key（phraseKey/scriptKey/speakKey 等），
 *    该 key 必须在内置话术表中存在，否则测试失败（“JSON 引用的 key 均存在”）。
 */
class GuidePhraseAssetCoverageTest {

    private val assetFile by lazy {
        locate(
            "src/main/assets/guide_phrases.json",
            "core-flow/src/main/assets/guide_phrases.json"
        )
    }

    private val guidesDir by lazy {
        locateDir("../app/src/main/assets/guides", "app/src/main/assets/guides")
    }

    private fun locate(vararg candidates: String): File =
        candidates.map { File(it) }.first { it.isFile }

    private fun locateDir(vararg candidates: String): File =
        candidates.map { File(it) }.first { it.isDirectory }

    @Test
    fun phraseAssetParsesAndMatchesBuiltInTable() {
        val root = JsonParser.parseString(assetFile.readText(Charsets.UTF_8)).asJsonObject
        val pools = root.getAsJsonObject("pools")
        val builtIn = GuidePhrasePools.default()

        val wrong = pools.getAsJsonArray("wrong").map { it.asString }
        val praise = pools.getAsJsonArray("praise").map { it.asString }
        val padding = pools.getAsJsonArray("reviewPadding").map { it.asString }

        assertEquals(builtIn.wrong, wrong)
        assertEquals(builtIn.praise, praise)
        assertEquals(builtIn.reviewPadding, padding)
        assertEquals(builtIn.fallbackFull, pools.get("fallbackFull").asString)
        assertEquals(builtIn.fallbackShort, pools.get("fallbackShort").asString)

        wrong.forEach { assertTrue("纠正句超 16 字：$it", it.codePointCount(0, it.length) <= 16) }
        praise.forEach { assertTrue("鼓励句超 16 字：$it", it.codePointCount(0, it.length) <= 16) }
        padding.forEach { assertTrue("补齐句超 14 字：$it", it.codePointCount(0, it.length) <= 14) }

        val overridesObj = root.getAsJsonObject("overrides")
        val jsonOverrides = overridesObj.keySet().associateWith { overridesObj.get(it).asString }
        assertEquals(GuidePhraseLibrary.defaultOverrides(), jsonOverrides)
        jsonOverrides.forEach { (key, value) ->
            assertTrue("覆盖值为空：$key", value.isNotBlank())
            val channel = key.substringAfterLast('.')
            val max = when (channel) {
                "full" -> 24
                "short" -> 14
                else -> 16
            }
            assertTrue("覆盖句超 $max 字：$key=$value", value.codePointCount(0, value.length) <= max)
        }
    }

    @Test
    fun everyOverrideKeyPointsToRealGuideStep() {
        val guides = loadAllGuides()
        val stepIndex = guides.associate { guide ->
            guide.id to guide.steps.associate { it.id to it }
        }

        val root = JsonParser.parseString(assetFile.readText(Charsets.UTF_8)).asJsonObject
        root.getAsJsonObject("overrides").keySet().forEach { key ->
            val parts = key.split('.')
            assertEquals("key 必须是 guideId.stepId.channel：$key", 3, parts.size)
            val (guideId, stepId, channel) = parts
            assertTrue("未知 channel：$key", channel in setOf("full", "short", "wrong", "praise"))
            val steps = stepIndex[guideId]
            assertTrue("override 引用了不存在的引导 $guideId：$key", steps != null)
            assertTrue("override 引用了不存在的步骤 $stepId：$key", steps!!.containsKey(stepId))
        }
    }

    @Test
    fun everyLoadedStepHasFourNonBlankPhrasesAndMatchesHints() {
        val guides = loadAllGuides()
        assertTrue("至少应加载一个引导", guides.isNotEmpty())

        // 分别用 Kotlin 内置表与 JSON 资源表构建解析器，保证两条数据源都可用。
        val builtInResolver = GuidePhraseResolver()
        val jsonLibrary = libraryFromAsset()
        val jsonResolver = GuidePhraseResolver(jsonLibrary)

        guides.forEach { guide ->
            guide.steps.forEachIndexed { index, step ->
                val builtIn = builtInResolver.phrases(guide.id, step, index, 0)
                val fromJson = jsonResolver.phrases(guide.id, step, index, 0)

                listOf(builtIn.full, builtIn.short, builtIn.wrong, builtIn.praise).forEach {
                    assertTrue("${guide.id}/${step.id} 存在空话术", it.isNotBlank())
                }
                listOf(fromJson.full, fromJson.short, fromJson.wrong, fromJson.praise).forEach {
                    assertTrue("JSON 资源解析 ${guide.id}/${step.id} 存在空话术", it.isNotBlank())
                }

                if (step.hintFull.isNotBlank()) {
                    assertEquals(step.hintFull.trim(), builtIn.full)
                    assertEquals(step.hintFull.trim(), fromJson.full)
                }
                if (step.hintShort.isNotBlank()) {
                    assertEquals(step.hintShort.trim(), builtIn.short)
                    assertEquals(step.hintShort.trim(), fromJson.short)
                }
            }
        }
    }

    @Test
    fun explicitPhraseKeysReferencedByGuidesExistInLibrary() {
        val library = libraryFromAsset()
        val keyRegex = Regex("(phrase|script|speak|voice)Key", RegexOption.IGNORE_CASE)

        val files = guidesDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("json", ignoreCase = true) && it.name != "catalog.json" }
            .toList()

        val referenced = mutableListOf<Pair<String, String>>()
        files.forEach { file ->
            val root = JsonParser.parseString(file.readText(Charsets.UTF_8)).asJsonObject
            collectStringValues(root) { field, value ->
                if (keyRegex.containsMatchIn(field)) referenced += file.name to value
            }
        }

        referenced.forEach { (file, key) ->
            assertTrue("引导 $file 引用的话术 key 不存在：$key", library.override(key) != null)
        }
    }

    private fun loadAllGuides(): List<UsageGuide> {
        val sources = guidesDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("json", ignoreCase = true) && it.name != "catalog.json" }
            .associate { file ->
                file.relativeTo(guidesDir).invariantSeparatorsPath to file.readText(Charsets.UTF_8)
            }
        val result = UsageGuideLoader.loadCatalog(sources)
        assertTrue("引导 JSON 未通过 B-14 校验：$result", result is GuideLoadResult.Loaded)
        return (result as GuideLoadResult.Loaded).value
    }

    private fun libraryFromAsset(): GuidePhraseLibrary {
        val root = JsonParser.parseString(assetFile.readText(Charsets.UTF_8)).asJsonObject
        val poolsObj = root.getAsJsonObject("pools")
        val pools = GuidePhrasePools(
            wrong = poolsObj.getAsJsonArray("wrong").map { it.asString },
            praise = poolsObj.getAsJsonArray("praise").map { it.asString },
            reviewPadding = poolsObj.getAsJsonArray("reviewPadding").map { it.asString },
            fallbackFull = poolsObj.get("fallbackFull").asString,
            fallbackShort = poolsObj.get("fallbackShort").asString
        )
        val overrides = linkedMapOf<String, String>()
        root.getAsJsonObject("overrides").entrySet().forEach { (k, v) -> overrides[k] = v.asString }
        return GuidePhraseLibrary(overrides, pools)
    }

    private fun collectStringValues(element: JsonElement, onValue: (field: String, value: String) -> Unit) {
        when {
            element.isJsonObject -> {
                val obj: JsonObject = element.asJsonObject
                obj.entrySet().forEach { (field, child) ->
                    if (child.isJsonPrimitive && child.asJsonPrimitive.isString) {
                        onValue(field, child.asString)
                    }
                    collectStringValues(child, onValue)
                }
            }
            element.isJsonArray -> element.asJsonArray.forEach { collectStringValues(it, onValue) }
        }
    }
}

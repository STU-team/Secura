package com.stuteam.secura.recognize.usageguide.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * C-20 内容包安全网：`app/src/main/assets/guides` 下所有引导 JSON 都必须通过 B-14
 * [UsageGuideLoader] 校验（文件名=id、目录=category、字数、HALF 截断、敏感目标等）。
 *
 * 说明：题库等非引导数据不得放在 `guides/` 目录树内，否则会被 loadCatalog 当作引导加载。
 */
class AllGuideAssetsValidationTest {

    @Test
    fun everyGuideJsonUnderAppAssetsPassesB14Loader() {
        val dir = File("../app/src/main/assets/guides")
        assertTrue("guides 目录不存在：${dir.absolutePath}", dir.isDirectory)

        val files = dir.walkTopDown()
            .filter { it.isFile && it.extension.equals("json", ignoreCase = true) }
            .filter { it.name != "catalog.json" }
            .toList()
        assertTrue("至少应有一个引导 JSON", files.isNotEmpty())

        val sources = files.associate { file ->
            val relative = file.relativeTo(dir).invariantSeparatorsPath
            relative to file.readText(Charsets.UTF_8)
        }

        val result = UsageGuideLoader.loadCatalog(sources)
        assertTrue("存在未通过 B-14 校验的引导：$result", result is GuideLoadResult.Loaded)
        val loaded = (result as GuideLoadResult.Loaded).value
        assertEquals("文件数与加载数不一致（可能有重复 id 或被跳过）", files.size, loaded.size)
    }
}

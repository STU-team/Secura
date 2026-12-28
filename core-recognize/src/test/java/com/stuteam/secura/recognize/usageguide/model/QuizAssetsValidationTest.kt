package com.stuteam.secura.recognize.usageguide.model

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * C-20 认知闯关题库校验。
 *
 * 题库放在 `app/src/main/assets/quiz/`（guides 目录之外，避免被 B-14 当作引导 JSON 加载），
 * 是 A 侧闯关页的内容契约初稿：每套题对应一个 KNOWLEDGE 认知课。
 * 题库为教育内容，可出现“付款码/验证码/转账”等词，但不得内置真实网址或诱导跳转。
 */
class QuizAssetsValidationTest {

    private val guidesDir = File("../app/src/main/assets/guides")
    private val quizDir = File("../app/src/main/assets/quiz")

    @Test
    fun everyKnowledgeGuideHasAValidQuiz() {
        assertTrue("quiz 目录不存在：${quizDir.absolutePath}", quizDir.isDirectory)
        val quizFiles = quizDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("json", ignoreCase = true) }
            .toList()
        assertTrue("至少应有 3 套认知题库", quizFiles.size >= 3)

        // 收集全部引导，定位 KNOWLEDGE 课。
        val guideSources = guidesDir.walkTopDown()
            .filter { it.isFile && it.extension.equals("json", ignoreCase = true) && it.name != "catalog.json" }
            .associate { it.relativeTo(guidesDir).invariantSeparatorsPath to it.readText(Charsets.UTF_8) }
        val catalog = UsageGuideLoader.loadCatalog(guideSources)
        assertTrue("引导目录校验失败：$catalog", catalog is GuideLoadResult.Loaded)
        val knowledgeIds = (catalog as GuideLoadResult.Loaded).value
            .filter { it.mode == TeachingMode.KNOWLEDGE }
            .map { it.id }
            .toSet()
        assertTrue("应至少有 3 个认知课", knowledgeIds.size >= 3)

        val covered = mutableSetOf<String>()
        quizFiles.forEach { file ->
            val raw = file.readText(Charsets.UTF_8)
            assertFalse("题库不得包含真实网址：${file.name}", Regex("https?://", RegexOption.IGNORE_CASE).containsMatchIn(raw))

            val root = JsonParser.parseString(raw).asJsonObject
            assertEquals("schemaVersion 应为 1：${file.name}", 1, root.get("schemaVersion").asInt)

            val guideId = root.get("guideId").asString
            assertTrue("guideId 必须对应一个 KNOWLEDGE 课：$guideId", guideId in knowledgeIds)
            covered += guideId

            assertTrue(root.get("title").asString.isNotBlank())
            assertTrue(root.get("mockScreen").asString.isNotBlank())

            val questions = root.getAsJsonArray("questions")
            assertTrue("每套题 3-5 题：${file.name}", questions.size() in 3..5)
            val questionIds = mutableSetOf<String>()
            questions.forEach { element ->
                val q = element.asJsonObject
                val qid = q.get("id").asString
                assertTrue("题目 id 重复：$qid", questionIds.add(qid))
                assertTrue("题干不能为空：$qid", q.get("scenario").asString.isNotBlank())
                assertTrue("解析不能为空：$qid", q.get("explain").asString.isNotBlank())

                val options = q.getAsJsonArray("options")
                assertTrue("选项需 2-4 个：$qid", options.size() in 2..4)
                options.forEach { opt -> assertTrue(opt.asString.isNotBlank()) }

                val answerIndex = q.get("answerIndex").asInt
                assertTrue("answerIndex 越界：$qid", answerIndex in 0 until options.size())
            }
        }

        assertEquals("每个认知课都应有一套题库", knowledgeIds, covered)
    }
}

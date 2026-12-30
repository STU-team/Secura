package com.stuteam.secura.flow.usageguide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidePhraseResolverTest {

    private val resolver = GuidePhraseResolver()

    @Test
    fun fullAndShortPreferGuideJsonHints() {
        val step = GuideFixtures.step("s1", hintShort = "点右上角", hintFull = "点右上角的加号")
        assertEquals("点右上角的加号", resolver.full("g1", step))
        assertEquals("点右上角", resolver.short("g1", step))
    }

    @Test
    fun explicitOverrideWinsForEveryChannel() {
        val lib = GuidePhraseLibrary(
            overrides = mapOf(
                "g1.s1.full" to "定制完整句",
                "g1.s1.short" to "定制短句",
                "g1.s1.wrong" to "定制纠正",
                "g1.s1.praise" to "定制鼓励"
            )
        )
        val r = GuidePhraseResolver(lib)
        val step = GuideFixtures.step("s1")
        assertEquals("定制完整句", r.full("g1", step))
        assertEquals("定制短句", r.short("g1", step))
        assertEquals("定制纠正", r.wrong("g1", step))
        assertEquals("定制鼓励", r.praise("g1", step))
    }

    @Test
    fun blankHintFullFallsBackToBuiltInFull() {
        val step = GuideFixtures.step("s1", hintFull = "   ", hintShort = "有短句")
        assertEquals(GuidePhrasePools.default().fallbackFull, resolver.full("g1", step))
    }

    @Test
    fun blankHintShortFallsBackToTruncatedHintFullThenPool() {
        val longFull = "一二三四五六七八九十一二三四五六" // 16 个 code point
        val step = GuideFixtures.step("s1", hintShort = "", hintFull = longFull)
        val short = resolver.short("g1", step)
        assertEquals(14, short.codePointCount(0, short.length))
        assertEquals("一二三四五六七八九十一二三四", short)

        val bothBlank = GuideFixtures.step("s2", hintShort = "", hintFull = "")
        assertEquals(GuidePhrasePools.default().fallbackShort, resolver.short("g1", bothBlank))
    }

    @Test
    fun wrongAndPraiseAreAlwaysNonBlankAndDeterministic() {
        val step = GuideFixtures.step("s1")
        val first = resolver.wrong("g1", step, stepIndex = 0, errorCount = 0)
        val again = resolver.wrong("g1", step, stepIndex = 0, errorCount = 0)
        assertEquals(first, again)
        assertTrue(first.isNotBlank())
        assertTrue(resolver.praise("g1", step, 2).isNotBlank())

        // 错误次数变化会轮转纠正句，避免机械重复（池足够大时）。
        val rotated = resolver.wrong("g1", step, stepIndex = 0, errorCount = 1)
        assertNotEquals(first, rotated)
    }

    @Test
    fun phrasesBundleIsComplete() {
        val step = GuideFixtures.step("s1")
        val bundle = resolver.phrases("g1", step, stepIndex = 1, errorCount = 2)
        listOf(bundle.full, bundle.short, bundle.wrong, bundle.praise).forEach {
            assertTrue("四通道都不能为空", it.isNotBlank())
        }
    }

    @Test
    fun builtInPoolsRespectLengthAndNoExclamation() {
        val pools = GuidePhrasePools.default()
        pools.wrong.forEach {
            assertTrue("纠正句超 16 字：$it", it.codePointCount(0, it.length) <= 16)
            assertTrue("纠正句不能用感叹号：$it", !it.endsWith("！") && !it.endsWith("!"))
        }
        pools.praise.forEach {
            assertTrue("鼓励句超 16 字：$it", it.codePointCount(0, it.length) <= 16)
        }
        pools.reviewPadding.forEach {
            assertTrue("复习补齐句超 14 字：$it", it.codePointCount(0, it.length) <= 14)
        }
        assertTrue(pools.fallbackFull.isNotBlank() && pools.fallbackShort.isNotBlank())
    }

    @Test
    fun defaultOverrideKeysAreWellFormedAndLengthBounded() {
        val keyRegex = Regex("^[A-Za-z0-9_.-]+\\.[A-Za-z0-9_.-]+\\.(full|short|wrong|praise)$")
        GuidePhraseLibrary.defaultOverrides().forEach { (key, value) ->
            assertTrue("非法 key：$key", keyRegex.matches(key))
            assertTrue("覆盖句不能为空：$key", value.isNotBlank())
            val channel = key.substringAfterLast('.')
            val max = when (channel) {
                "full" -> 24
                "short" -> 14
                else -> 16
            }
            assertTrue("覆盖句超 $max 字：$key=$value", value.codePointCount(0, value.length) <= max)
        }
    }
}

package com.stuteam.secura.usageguide

import java.net.URLDecoder
import java.net.URLEncoder

data class LessonProgress(
    val guideId: String,
    val completeCount: Int,
    val scaffoldLevel: Int,
    val lastLearnAtMs: Long
)

data class FamilyLocalPreset(
    val contactName: String = "",
    val contactPhone: String = "",
    val homeAlias: String = "",
    val homeAddress: String = ""
) {
    fun isEmpty(): Boolean = contactName.isBlank() && contactPhone.isBlank() && homeAlias.isBlank() && homeAddress.isBlank()
}

/** 纯 KV 接口：便于测试用共享 Map 模拟杀进程后重建实例，Android 侧用 SharedPreferences */
interface LocalKeyValue {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun clear()
}

object LocalLearningCodec {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")

    fun encodeProgress(map: Map<String, LessonProgress>): String =
        map.values.sortedBy { it.guideId }.joinToString(";") {
            listOf(it.guideId, it.completeCount.toString(), it.scaffoldLevel.toString(), it.lastLearnAtMs.toString())
                .joinToString("|") { part -> enc(part) }
        }

    fun decodeProgress(raw: String?): MutableMap<String, LessonProgress> {
        val out = linkedMapOf<String, LessonProgress>()
        if (raw.isNullOrBlank()) return out
        for (row in raw.split(";")) {
            val p = row.split("|").map { runCatching { dec(it) }.getOrDefault("") }
            if (p.size != 4 || p[0].isBlank()) continue
            val c = p[1].toIntOrNull() ?: continue
            val lv = p[2].toIntOrNull() ?: 1
            val t = p[3].toLongOrNull() ?: 0L
            out[p[0]] = LessonProgress(p[0], c.coerceAtLeast(0), lv.coerceIn(1, 3), t)
        }
        return out
    }

    fun encodePreset(p: FamilyLocalPreset): String =
        listOf(p.contactName, p.contactPhone, p.homeAlias, p.homeAddress).joinToString("|") { enc(it) }

    fun decodePreset(raw: String?): FamilyLocalPreset {
        if (raw.isNullOrBlank()) return FamilyLocalPreset()
        val p = raw.split("|").map { runCatching { dec(it) }.getOrDefault("") }
        if (p.size != 4) return FamilyLocalPreset()
        return FamilyLocalPreset(p[0], p[1], p[2], p[3])
    }
}

/** A-23 本机学习进度接口与纯实现：完成次数、撤架阶段、最近学习时间 */
interface LessonProgressStore {
    fun all(): List<LessonProgress>
    fun recordCompletion(guideId: String, scaffoldLevel: Int, nowMs: Long = System.currentTimeMillis())
}

class LocalLessonProgressStore(
    private val kv: LocalKeyValue,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : LessonProgressStore {
    override fun all(): List<LessonProgress> =
        LocalLearningCodec.decodeProgress(kv.get(KEY)).values.sortedByDescending { it.lastLearnAtMs }

    override fun recordCompletion(guideId: String, scaffoldLevel: Int, nowMs: Long) {
        if (guideId.isBlank()) return
        val map = LocalLearningCodec.decodeProgress(kv.get(KEY))
        val prev = map[guideId]
        map[guideId] = LessonProgress(
            guideId = guideId,
            completeCount = (prev?.completeCount ?: 0) + 1,
            scaffoldLevel = scaffoldLevel.coerceIn(1, 3),
            lastLearnAtMs = nowMs
        )
        kv.put(KEY, LocalLearningCodec.encodeProgress(map))
    }

    fun clear() = kv.clear()

    companion object {
        const val KEY = "lesson_progress_records"
    }
}

/** 复习卡纯构建：只接收步骤 hintShort 短指令列表，从不读取页面或聊天文本，最多三步 */
object LocalReviewCardBuilder {
    fun buildFromShortHints(hints: List<String>): List<String> {
        val clean = hints.map { it.replace(Regex("\\s+"), " ").trim().take(14) }.filter { it.isNotBlank() }.distinct()
        if (clean.isEmpty()) return emptyList()
        if (clean.size <= 3) return clean
        val last = clean.lastIndex
        val indices = listOf(0, last / 2, last).distinct()
        return indices.map { clean[it] }.take(3)
    }
}

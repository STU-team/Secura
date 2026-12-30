package com.stuteam.secura.flow.learning

import java.net.URLDecoder
import java.net.URLEncoder

/** 漏斗记录存储；app 侧可用 SharedPreferences + [FunnelRecordCodec] 实现，测试用内存实现。 */
interface FunnelStore {
    fun save(record: GuideFunnelRecord)
    fun all(): List<GuideFunnelRecord>
    fun clear()
}

/** 测试/默认内存存储；进程结束即丢失，持久化由 app 层 [LocalFunnelStore] 承担。 */
class InMemoryFunnelStore : FunnelStore {
    private val records = mutableListOf<GuideFunnelRecord>()
    override fun save(record: GuideFunnelRecord) {
        records.add(record)
    }

    override fun all(): List<GuideFunnelRecord> = records.toList()
    override fun clear() = records.clear()
}

/**
 * 漏斗记录的单行文本编解码（纯 JVM，可单测）。
 *
 * 一行一条记录，字段用 `|` 分隔；步骤明细用 `,` 分隔、步骤内字段用 `:` 分隔；
 * 所有字段做 URL 编码，避免分隔符与中文冲突。任何损坏行返回 null 并在批量解码时跳过，
 * 不影响其他记录读取。编码内容只有 ID、枚举与数值，不含页面文本。
 */
object FunnelRecordCodec {
    private const val VERSION = "v1"
    private const val FIELD_SEP = "|"
    private const val STEP_SEP = ","
    private const val STEP_FIELD_SEP = ":"

    fun encode(record: GuideFunnelRecord): String {
        val steps = record.stepStats.joinToString(STEP_SEP) { s ->
            listOf(
                s.stepId,
                s.dwellMs.toString(),
                s.retryCount.toString(),
                s.hintCount.toString(),
                s.errorCount.toString(),
                if (s.completed) "1" else "0"
            ).joinToString(STEP_FIELD_SEP)
        }
        return listOf(
            VERSION,
            record.guideId,
            record.startedAtMs.toString(),
            record.endedAtMs.toString(),
            record.endReason.name,
            record.totalDurationMs.toString(),
            steps
        ).joinToString(FIELD_SEP) { enc(it) }
    }

    fun decode(line: String?): GuideFunnelRecord? {
        if (line.isNullOrBlank()) return null
        val p = line.split(FIELD_SEP).map { dec(it) }
        if (p.size != 7 || p[0] != VERSION) return null

        val guideId = FunnelPrivacy.sanitizeId(p[1])
        val startedAt = p[2].toLongOrNull() ?: return null
        val endedAt = p[3].toLongOrNull() ?: return null
        val reason = runCatching { FunnelEndReason.valueOf(p[4]) }.getOrNull() ?: return null
        val total = p[5].toLongOrNull() ?: return null

        val steps = if (p[6].isBlank()) emptyList() else p[6].split(STEP_SEP).mapNotNull { row ->
            val f = row.split(STEP_FIELD_SEP)
            if (f.size != 6) return@mapNotNull null
            val stepId = FunnelPrivacy.sanitizeId(f[0])
            val dwell = f[1].toLongOrNull() ?: return@mapNotNull null
            val retry = f[2].toIntOrNull() ?: return@mapNotNull null
            val hint = f[3].toIntOrNull() ?: return@mapNotNull null
            val error = f[4].toIntOrNull() ?: return@mapNotNull null
            val completed = f[5] == "1"
            StepFunnelStat(
                stepId = stepId,
                dwellMs = dwell.coerceAtLeast(0),
                retryCount = retry.coerceAtLeast(0),
                hintCount = hint.coerceAtLeast(0),
                errorCount = error.coerceAtLeast(0),
                completed = completed
            )
        }

        return GuideFunnelRecord(
            guideId = guideId,
            startedAtMs = startedAt,
            endedAtMs = endedAt,
            endReason = reason,
            totalDurationMs = total.coerceAtLeast(0),
            stepStats = steps
        )
    }

    fun encodeAll(records: List<GuideFunnelRecord>): String =
        records.joinToString("\n") { encode(it) }

    fun decodeAll(raw: String?): List<GuideFunnelRecord> =
        raw?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.mapNotNull { decode(it) }
            ?.toList()
            .orEmpty()

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String): String = URLDecoder.decode(s, "UTF-8")
}

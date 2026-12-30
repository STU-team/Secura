package com.stuteam.secura.usageguide

import com.stuteam.secura.flow.learning.FunnelRecordCodec
import com.stuteam.secura.flow.learning.FunnelStore
import com.stuteam.secura.flow.learning.GuideFunnelRecord

/**
 * C-23 漏斗记录本机持久化：独立 SharedPreferences 文件，只存编码后的
 * 引导/步骤 ID 与数值统计（[FunnelRecordCodec]），不含页面文本、聊天或截图。
 * 与学习进度、家庭预置分文件，便于“一键清除本机数据”整体清空。
 */
class LocalFunnelStore(private val kv: LocalKeyValue) : FunnelStore {

    override fun save(record: GuideFunnelRecord) {
        val all = FunnelRecordCodec.decodeAll(kv.get(KEY)).toMutableList()
        all.add(record)
        // 仅保留最近 MAX_RECORDS 条，避免长期使用后无限增长。
        val trimmed = if (all.size > MAX_RECORDS) all.takeLast(MAX_RECORDS) else all
        kv.put(KEY, FunnelRecordCodec.encodeAll(trimmed))
    }

    override fun all(): List<GuideFunnelRecord> =
        FunnelRecordCodec.decodeAll(kv.get(KEY))

    override fun clear() = kv.clear()

    companion object {
        const val KEY = "funnel_records"
        const val MAX_RECORDS = 200
    }
}

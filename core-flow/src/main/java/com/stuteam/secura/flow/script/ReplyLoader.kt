package com.stuteam.secura.flow.script

/**
 * 流程节点回应句加载器（纯 Kotlin，可单测）。
 *
 * 与场景话术 [ScriptLoader] 分开：这里只放唤醒应答、兜底招呼这类
 * 不依赖页面识别结果的固定句子。内置表为默认数据源，JSON 缺失或
 * 解析失败时回退到内置表，不抛异常。
 */
class ReplyLoader(
    private val reply: ReplyScript = defaultReply()
) {
    /** 命中语音唤醒后的应答句；空串按缺失处理返回 null */
    fun wakeReply(): String? = reply.wakeReply?.trim()?.ifBlank { null }

    companion object {
        /** 内置回应句表；改动需同步到 `docs/话术库.md` 与 scripts.json 的 replies 段。 */
        fun defaultReply(): ReplyScript = ReplyScript(
            wakeReply = "我在"
        )
    }
}

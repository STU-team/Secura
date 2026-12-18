package com.stuteam.secura.flow.script

/**
 * 非场景回应句：不对应某个识别页面，而是流程节点上的固定应答。
 *
 * @property wakeReply 命中语音唤醒后应答一句；进入引导前播报
 */
data class ReplyScript(
    val wakeReply: String? = null
)

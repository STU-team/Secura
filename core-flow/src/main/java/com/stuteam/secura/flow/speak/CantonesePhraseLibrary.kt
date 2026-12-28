package com.stuteam.secura.flow.speak

/**
 * 一条高频粤语教学短句（C-19）。
 *
 * 用于“系统 TTS 不支持粤语”时播放团队自录真人音频，并在屏幕上显示对应粤语大字字幕；
 * 动态长句不在这里，统一回退普通话 TTS（见 [CantoneseSpeechPlanner]）。
 *
 * @property key 稳定标识，与话术 key / 资源名对齐，如 `common.next`
 * @property mandarin 普通话原文，用于文本匹配与普通话兜底
 * @property cantonese 粤语口语字幕（大字显示），简短地道
 * @property audioAsset 自录音频资源标识（相对 assets 路径或 res/raw 名），由 A 绑定层映射播放
 * @property aliases 普通话原文的其他常见说法，用于命中同一录音
 */
data class CantonesePhrase(
    val key: String,
    val mandarin: String,
    val cantonese: String,
    val audioAsset: String,
    val aliases: List<String> = emptyList()
)

/**
 * 高频粤语短句清单与匹配（纯 Kotlin，不依赖 assets/Android）。
 *
 * 音频文件由 A 侧按 [CantonesePhrase.audioAsset] 放入 `app/src/main/assets/cantonese/`
 * （或 res/raw）；本对象只维护“有哪些短句、说什么、对应哪个资源”，便于单测与清单核对。
 * 后续 C-21 话术库 2.0 可从 assets JSON 覆盖/扩充，匹配规则保持不变。
 */
object CantonesePhraseLibrary {

    val phrases: List<CantonesePhrase> = listOf(
        CantonesePhrase(
            "common.next", "下一步", "下一步", "cantonese/common_next.m4a",
            listOf("下一个", "继续", "好，下一步")
        ),
        CantonesePhrase(
            "common.previous", "上一步", "上一步", "cantonese/common_previous.m4a",
            listOf("返回上一步", "退回去")
        ),
        CantonesePhrase(
            "common.retry", "再试一次", "再试一次", "cantonese/common_retry.m4a",
            listOf("重新试一次", "再来一次")
        ),
        CantonesePhrase(
            "common.confirm", "确认", "确认", "cantonese/common_confirm.m4a",
            listOf("确定", "好的确认")
        ),
        CantonesePhrase(
            "common.cancel", "取消", "取消", "cantonese/common_cancel.m4a",
            listOf("算了", "先不弄了")
        ),
        CantonesePhrase(
            "common.wait", "请稍等", "唔该等一阵", "cantonese/common_wait.m4a",
            listOf("稍等一下", "等一下", "别急")
        ),
        CantonesePhrase(
            "action.tap_this", "点这个", "点呢个", "cantonese/action_tap_this.m4a",
            listOf("点这里", "按这个", "点击这个按钮")
        ),
        CantonesePhrase(
            "gesture.swipe_up", "向上滑", "手指向上滑", "cantonese/gesture_swipe_up.m4a",
            listOf("往上滑", "向上滑动", "往下翻")
        ),
        CantonesePhrase(
            "gesture.swipe_down", "向下滑", "手指向下滑", "cantonese/gesture_swipe_down.m4a",
            listOf("往下滑", "向下滑动", "往上翻")
        ),
        CantonesePhrase(
            "gesture.swipe_left", "向左滑", "手指向左滑", "cantonese/gesture_swipe_left.m4a",
            listOf("往左滑", "向左滑动")
        ),
        CantonesePhrase(
            "gesture.swipe_right", "向右滑", "手指向右滑", "cantonese/gesture_swipe_right.m4a",
            listOf("往右滑", "向右滑动")
        ),
        CantonesePhrase(
            "action.long_press", "长按", "长按唔好放手", "cantonese/action_long_press.m4a",
            listOf("按住不动", "长按住")
        ),
        CantonesePhrase(
            "action.input", "请输入", "请输入内容", "cantonese/action_input.m4a",
            listOf("在这里输入", "输入文字")
        ),
        CantonesePhrase(
            "done.good_job", "完成了，做得好", "完成啦，做得好", "cantonese/done_good_job.m4a",
            listOf("完成", "成功了", "做得好", "对了")
        ),
        CantonesePhrase(
            "wake.reply", "我在", "我喺度", "cantonese/wake_reply.m4a",
            listOf("哎", "我在呢")
        ),
        CantonesePhrase(
            "recovery.back", "点左上角返回", "点左上角返回", "cantonese/recovery_back.m4a",
            listOf("点返回", "按返回键", "返回上一页")
        ),
        CantonesePhrase(
            "recovery.restart_step", "从这一步重新开始", "由呢一步重新开始",
            "cantonese/recovery_restart_step.m4a",
            listOf("重新开始这一步", "再来一遍这一步")
        ),
        CantonesePhrase(
            "risk.stop", "先别操作，有风险", "先唔好操作，有风险",
            "cantonese/risk_stop.m4a",
            listOf("先停下", "不要点", "先别点", "暂停一下")
        ),
        CantonesePhrase(
            "risk.check_before_confirm", "核对清楚再确认", "核对清楚先好确认",
            "cantonese/risk_check_before_confirm.m4a",
            listOf("看清楚再点确认", "确认前再核对一下")
        ),
        CantonesePhrase(
            "safety.exit", "退出练习", "退出练习", "cantonese/safety_exit.m4a",
            listOf("退出引导", "结束练习")
        )
    )

    private val byKey: Map<String, CantonesePhrase> = phrases.associateBy { it.key }

    fun byKey(key: String?): CantonesePhrase? = key?.let { byKey[it] }

    /**
     * 按普通话原文匹配录音短句：先精确（归一化后）匹配 [CantonesePhrase.mandarin]，
     * 再匹配 [CantonesePhrase.aliases]。文本经 [normalize] 去空白与标点，避免“下一步。”漏匹配。
     * 动态长句通常返回 null，由 planner 回退普通话 TTS。
     */
    fun match(mandarinText: String?): CantonesePhrase? {
        val norm = normalize(mandarinText) ?: return null
        return phrases.firstOrNull { phrase ->
            normalize(phrase.mandarin) == norm ||
                phrase.aliases.any { normalize(it) == norm }
        }
    }

    /** 仅保留字母与数字（`\p{L}` 含汉字），去掉空白、中英文标点与符号。 */
    fun normalize(text: String?): String? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        return t.replace(Regex("[^\\p{L}\\p{N}]"), "")
            .takeIf { it.isNotEmpty() }
    }
}

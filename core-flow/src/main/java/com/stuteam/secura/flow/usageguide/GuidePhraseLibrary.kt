package com.stuteam.secura.flow.usageguide

/**
 * C-21 引导四通道话术的内置表、key 约定与通用话术池。
 *
 * 四个通道（对应 `docs/话术库.md` 引导版）：
 * - [PhraseChannel.FULL] 完整示范句：**以引导 JSON 的 `step.hintFull` 为唯一权威来源**
 *   （A-22 对接规则 1：不再另写一套更长解释，避免和屏幕不一致），本表只提供可选覆盖与最终兜底；
 * - [PhraseChannel.SHORT] 短提示句：以 `step.hintShort` 为权威来源（B-14 限 14 个 code point）；
 * - [PhraseChannel.WRONG] 点错纠正句：默认走通用池，按“步序 + 本步错误次数”确定性选择，
 *   也可用 `guideId.stepId.wrong` 做单步覆盖；
 * - [PhraseChannel.PRAISE] 鼓励句：默认走通用池，按步序确定性选择，
 *   也可用 `guideId.stepId.praise` 覆盖。
 *
 * key 规则：`guideId.stepId.channel`，channel 为 `full` / `short` / `wrong` / `praise`（小写）。
 *
 * 同源资源：`core-flow/src/main/assets/guide_phrases.json`，Android 侧由
 * [AssetGuidePhraseLibrary] 读取；解析失败回退本内置表（与 ADR-012 的 scripts.json 模式一致）。
 *
 * 隐私边界：本表只含固定话术与引导 JSON 的静态步骤文案，不接收、不拼接页面文本、聊天内容或用户输入。
 */
enum class PhraseChannel { FULL, SHORT, WRONG, PRAISE }

object GuidePhraseKeys {
    fun keyOf(guideId: String, stepId: String, channel: PhraseChannel): String =
        "$guideId.$stepId.${channel.name.lowercase()}"
}

/**
 * 通用话术池。所有句子遵循 `docs/话术库.md` 播报规范：
 * 称呼“您”、不指责、不催促、句尾不用感叹号；语音句不超过 16 个 code point。
 */
data class GuidePhrasePools(
    val wrong: List<String>,
    val praise: List<String>,
    /** 复习卡不足 3 条时的补齐短句（动作摘要兜底，不虚构具体按钮），每条 ≤14 code point */
    val reviewPadding: List<String>,
    val fallbackFull: String,
    val fallbackShort: String
) {
    /** 纠正句按步序与错误次数轮转：同一错法连续出现时换一句，避免机械重复。 */
    fun wrongAt(stepIndex: Int, errorCount: Int): String {
        val size = wrong.size
        val idx = ((stepIndex + errorCount) % size + size) % size
        return wrong[idx]
    }

    fun praiseAt(stepIndex: Int): String {
        val size = praise.size
        val idx = ((stepIndex % size) + size) % size
        return praise[idx]
    }

    companion object {
        fun default(): GuidePhrasePools = GuidePhrasePools(
            wrong = listOf(
                "这一页不是您要的，再试一次",
                "先别着急，跟着绿框点",
                "没点中，看提示再点一次",
                "没关系，我们再点一次",
                "方向不对，看看屏幕提示",
                "这一步慢一点，不着急"
            ),
            praise = listOf(
                "对了，就是这样",
                "很好，继续下一步",
                "这一步学会了",
                "做得好，慢慢来",
                "没错，就是这个位置",
                "完成得很好"
            ),
            reviewPadding = listOf(
                "再练一遍更熟练",
                "记住关键动作",
                "跟着提示做一遍",
                "慢一点也没关系"
            ),
            fallbackFull = "跟着屏幕上的提示操作",
            fallbackShort = "看屏幕提示操作"
        )
    }
}

/**
 * 话术库。[overrides] 的 key 为 [GuidePhraseKeys] 约定，value 为该步该通道的定制句；
 * 未配置的通道由 [GuidePhraseResolver] 走步骤字段或通用池。
 */
class GuidePhraseLibrary(
    val overrides: Map<String, String> = defaultOverrides(),
    val pools: GuidePhrasePools = GuidePhrasePools.default()
) {
    fun override(key: String): String? = overrides[key]?.takeIf { it.isNotBlank() }

    companion object {
        /**
         * 内置单步覆盖：先为 C-25 主演示课 wx_video_call 提供定制纠正/鼓励，
         * 其余课程由通用池覆盖；后续可直接在 guide_phrases.json 增补，无需改逻辑。
         */
        fun defaultOverrides(): Map<String, String> = linkedMapOf(
            "wx_video_call.open_contacts.wrong" to "没点到通讯录，看屏幕底部",
            "wx_video_call.open_contacts.praise" to "对，通讯录在底部",
            "wx_video_call.open_search.wrong" to "搜索在上方，点放大镜",
            "wx_video_call.open_search.praise" to "很好，搜索打开了",
            "wx_video_call.pick_contact.wrong" to "自己输入名字，再点头像",
            "wx_video_call.pick_contact.praise" to "名字输好了，点头像",
            "wx_video_call.tap_more.wrong" to "加号在右上角，再点一次",
            "wx_video_call.tap_more.praise" to "对，就是这个加号",
            "wx_video_call.choose_video.wrong" to "选视频通话，别点语音",
            "wx_video_call.choose_video.praise" to "很好，正在打视频电话"
        )
    }
}

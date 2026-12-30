package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.flow.script.RiskScriptResolver
import com.stuteam.secura.recognize.usageguide.model.UsageGuide

/**
 * C-22 引导安全播报种类。
 */
enum class SafetySpeechKind {
    /** 高风险硬锁：立即打断普通步骤语音，播风险说明与退出引导；锁定期丢弃后续步骤播报。 */
    HIGH_RISK,

    /** HALF 课安全截断点：播核对清单，由本人或家人决定；同样硬锁。 */
    HALF_CHECKPOINT,

    /** 安全提醒（如 SOS 勿真实拨打）：抢占当前播报但不加锁，提醒后课程继续。 */
    SAFETY_ADVISORY
}

/**
 * 一次安全播报的完整内容。
 *
 * @property checklist 屏幕核对清单（仅 HALF 截断点非空），与 [spokenLines] 同源但去掉句末标点
 * @property spokenLines 逐句播报文本，[spokenText] 拼接为可直接送 TTS 的整段
 * @property locksStepSpeech true 表示进入安全锁，后续普通步骤语音必须被互斥闸丢弃
 */
data class GuideSafetyContent(
    val kind: SafetySpeechKind,
    val title: String,
    val checklist: List<String>,
    val spokenLines: List<String>,
    val locksStepSpeech: Boolean
) {
    val spokenText: String = spokenLines.joinToString("") { line ->
        val t = line.trim()
        when {
            t.isEmpty() -> ""
            t.last() in "。！？!?" -> t
            else -> "$t。"
        }
    }
}

/**
 * C-22 引导风险与安全结束话术解析器（纯 Kotlin，可单测）。
 *
 * 设计约束：
 * - 风险语音只使用受控安全句，不直接朗读 [LessonViewState.blockReason]：
 *   它来自页面识别，可能夹带页面文本（C-23 最小化存储/播报），原文仅在屏幕展示；
 * - HALF 清单在通用三条（官方来源 / 收款人或就诊人 / 金额）基础上，按课程细化；
 * - SOS 课（[SOS_GUIDE_ID] 的 [SOS_WARNING_STEP_ID] 步）明确提醒不要用真实紧急电话测试；
 * - 退出引导复用 C-5 [RiskScriptResolver.DEFAULT_EXIT_GUIDE]，保持两套护航话术口径一致。
 */
object GuideSafetyScriptResolver {

    const val SOS_GUIDE_ID = "emergency_sos"
    const val SOS_WARNING_STEP_ID = "enable_sos"

    /** HALF 课按课程细化的核对清单；未配置的课程回退 [LessonEngine.DEFAULT_SAFETY_CHECKLIST]。 */
    private val HALF_CHECKLISTS: Map<String, List<String>> = mapOf(
        "hospital_register" to listOf(
            "确认是医院官方小程序或官方渠道",
            "核对就诊人、科室和就诊时间",
            "核对挂号费用和医保信息",
            "确认由您本人或家人来做"
        ),
        "utility_bill" to listOf(
            "确认是官方缴费渠道，不点陌生链接",
            "核对户名和缴费户号",
            "核对金额和账单周期",
            "不要转账给陌生个人",
            "确认由您本人或家人来做"
        )
    )

    private val HIGH_RISK_LINES: List<String> = listOf(
        "先停一下，别点确认，也别输密码或验证码",
        RiskScriptResolver.DEFAULT_EXIT_GUIDE
    )

    private const val HALF_INTRO = "到这里先停一下，我们核对几件事"
    private const val HALF_CLOSING = "确认由您本人或家人来做，我不会替您点确认"

    /** 取某门课的安全截断核对清单；未知课程返回引擎通用清单（与历史行为一致）。 */
    fun checklistFor(guide: UsageGuide?): List<String> =
        guide?.id?.let { HALF_CHECKLISTS[it] } ?: LessonEngine.DEFAULT_SAFETY_CHECKLIST

    /**
     * 引擎进入 [LessonState.SAFETY_STOPPED] 后解析播报内容：
     * 带核对清单视为 HALF 安全截断，否则按 HIGH 风险处理。
     *
     * 不接收 blockReason：它来自页面识别，可能夹带页面文本（C-23 最小化播报），
     * 原文仅在屏幕展示；语音统一使用受控安全句。
     *
     * @param stopStepHint 截断步自身的 hintFull（如“先别点确认，核对医院科室和时间”），
     *        非空时放在清单最前，避免丢失 JSON 里的原始提示。
     */
    fun resolveStop(
        checklist: List<String>,
        stopStepHint: String? = null
    ): GuideSafetyContent =
        if (checklist.isNotEmpty()) {
            halfCheckpoint(checklist, stopStepHint)
        } else {
            highRisk()
        }

    /** HIGH 风险：立即停手 + 退出引导。 */
    fun highRisk(): GuideSafetyContent = GuideSafetyContent(
        kind = SafetySpeechKind.HIGH_RISK,
        title = "先停下来",
        checklist = emptyList(),
        spokenLines = HIGH_RISK_LINES,
        locksStepSpeech = true
    )

    /** HALF 安全截断点：截断步提示（可选）+ 核对清单 + 本人/家人决定收尾。 */
    fun halfCheckpoint(
        checklist: List<String>,
        stopStepHint: String? = null
    ): GuideSafetyContent {
        val hint = stopStepHint?.trim().orEmpty()
        val lines = buildList {
            if (hint.isNotEmpty()) add(hint) else add(HALF_INTRO)
            addAll(checklist)
            add(HALF_CLOSING)
        }
        return GuideSafetyContent(
            kind = SafetySpeechKind.HALF_CHECKPOINT,
            title = "先核对再决定",
            checklist = checklist,
            spokenLines = lines,
            locksStepSpeech = true
        )
    }

    /**
     * 进入某个步骤时的课程级安全提醒（目前仅 SOS 启用步）。
     * 非提醒步骤返回 null，调用方按普通步骤播报处理。
     */
    fun stepAdvisory(guide: UsageGuide?, stepIndex: Int): GuideSafetyContent? {
        if (guide?.id != SOS_GUIDE_ID) return null
        val step = guide.steps.getOrNull(stepIndex) ?: return null
        if (step.id != SOS_WARNING_STEP_ID) return null
        return sosAdvisory(step.hintFull)
    }

    /** SOS 提醒：只教设置联系人/开关，明确禁止用真实紧急电话测试；不锁课。 */
    fun sosAdvisory(stepHint: String? = null): GuideSafetyContent {
        val hint = stepHint?.trim().orEmpty()
        val lines = buildList {
            if (hint.isNotEmpty()) add(hint)
            add("这一步只设置紧急联系人，不用真的拨打")
            add("现在不要拨打紧急电话测试")
            add("一百一十、一百二十、一百一十九，真有紧急情况再拨")
        }
        return GuideSafetyContent(
            kind = SafetySpeechKind.SAFETY_ADVISORY,
            title = "安全提醒",
            checklist = emptyList(),
            spokenLines = lines,
            locksStepSpeech = false
        )
    }
}

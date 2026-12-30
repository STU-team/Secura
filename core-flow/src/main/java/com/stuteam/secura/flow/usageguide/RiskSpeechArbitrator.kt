package com.stuteam.secura.flow.usageguide

/**
 * C-22 语音播放出口抽象。
 *
 * 生产环境由 `SpeakerSpeechSink` 接到 C-3 `SpeechSpeaker`；测试用记录型假实现，
 * 从而在 JVM 内验证“先停旧、再播新、不排队连播下一步”的顺序与互斥。
 */
interface SpeechSink {
    /** 立即停止当前朗读并清空待播队列（对应 SpeechSpeaker.interrupt）。 */
    fun stop()

    /** 普通步骤提示：允许正常断句入队（SpeechSpeaker.speak 内部也会清旧队列）。 */
    fun speakStep(text: String)

    /** 风险/核对清单/安全提醒：抢占式立即播报，跳过起播延迟。 */
    fun speakUrgent(text: String)
}

/** 普通步骤语音经过互斥闸后的结果。 */
enum class StepSpeechOutcome {
    /** 已下发给播放出口。 */
    SPOKEN,

    /** 安全锁定期被丢弃：不允许排队，避免风险后连播下一步指令。 */
    DROPPED_SAFETY_LOCKED,

    /** 空白文本，忽略。 */
    IGNORED_BLANK
}

data class StepSpeechResult(
    val outcome: StepSpeechOutcome,
    val text: String?,
    val generation: Int
)

/** 一次安全停止（HIGH/HALF）抢占播报的下发记录。 */
data class SafetyDispatch(
    val kind: SafetySpeechKind,
    val spokenText: String,
    val triggeredAtMs: Long,
    /** 从进入仲裁到 stop+urgent 下发完成的策略层耗时（同步调用，正常为 0~数毫秒）。 */
    val dispatchLatencyMs: Long,
    /** 是否在 [RiskSpeechArbitrator.RISK_PREEMPT_SLA_MS] 预算内完成下发。 */
    val withinPreemptSla: Boolean,
    val generation: Int
)

/** 一次非锁定安全提醒（SOS）的下发记录。 */
data class AdvisoryDispatch(
    val kind: SafetySpeechKind,
    val spokenText: String,
    val dispatchLatencyMs: Long
)

/**
 * C-22 风险语音互斥闸（纯 Kotlin，线程安全）。
 *
 * 规则：
 * 1. 任何普通步骤语音都必须先过 [onStepSpeech]；安全锁定期直接丢弃，**不入队、不排队**；
 * 2. [onSafetyStop] 在同一把锁的同一个临界区内完成 `sink.stop()` + `sink.speakUrgent()`，
 *    保证旧步骤语音被停掉、风险/清单语音紧接着下发，中间不可能插入下一步指令；
 * 3. [onAdvisory]（SOS 提醒）只抢占当前播报，不置安全锁，提醒后课程继续；
 * 4. [onSessionReset] 在退出/复位时解锁并停声。
 *
 * 线程模型：引导状态与 TTS 回调实际都在主线程，`synchronized` 同时作为并发兜底，
 * 防止无障碍事件线程与主线程同时下发语音造成交叉。
 *
 * SLA 边界：本类只能保证“策略层零排队、同帧下发”；Android TTS 引擎真正出声的
 * 停声/起播延迟由 `SpeechSpeaker.speakImmediate` 与真机表现决定，需 C-24 真机实测。
 */
class RiskSpeechArbitrator(
    private val sink: SpeechSink,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()

    private var safetyLocked = false
    private var generation = 0

    var lastRiskTriggeredAtMs: Long? = null
        private set
    var lastDispatchLatencyMs: Long? = null
        private set
    var safetyDispatchCount: Int = 0
        private set
    var advisoryCount: Int = 0
        private set
    var droppedStepSpeechCount: Int = 0
        private set

    val isSafetyLocked: Boolean
        get() = synchronized(lock) { safetyLocked }

    /** 普通步骤播报入口；安全锁定期返回 [StepSpeechOutcome.DROPPED_SAFETY_LOCKED]。 */
    fun onStepSpeech(text: String?): StepSpeechResult = synchronized(lock) {
        val t = text?.trim().orEmpty()
        when {
            t.isEmpty() ->
                StepSpeechResult(StepSpeechOutcome.IGNORED_BLANK, null, generation)

            safetyLocked -> {
                droppedStepSpeechCount++
                StepSpeechResult(StepSpeechOutcome.DROPPED_SAFETY_LOCKED, t, generation)
            }

            else -> {
                sink.speakStep(t)
                StepSpeechResult(StepSpeechOutcome.SPOKEN, t, generation)
            }
        }
    }

    /**
     * 安全停止（HIGH 风险 / HALF 截断）：立即停旧播新并加锁。
     * 与 [LessonEngine] 进入 SAFETY_STOPPED 一一对应，可重复触发（重复风险只更新内容）。
     */
    fun onSafetyStop(content: GuideSafetyContent): SafetyDispatch = synchronized(lock) {
        val start = clock()
        safetyLocked = true
        generation++
        safetyDispatchCount++
        lastRiskTriggeredAtMs = start

        // 顺序不可调换：先停掉上一条步骤语音及其延迟回调，再下发风险播报。
        sink.stop()
        val spoken = content.spokenText
        if (spoken.isNotBlank()) sink.speakUrgent(spoken)

        val latency = clock() - start
        lastDispatchLatencyMs = latency
        SafetyDispatch(
            kind = content.kind,
            spokenText = spoken,
            triggeredAtMs = start,
            dispatchLatencyMs = latency,
            withinPreemptSla = latency <= RISK_PREEMPT_SLA_MS,
            generation = generation
        )
    }

    /** 非锁定安全提醒（如 SOS 勿真实拨打）：抢占当前播报，但不影响后续步骤语音。 */
    fun onAdvisory(content: GuideSafetyContent): AdvisoryDispatch = synchronized(lock) {
        val start = clock()
        advisoryCount++
        sink.stop()
        val spoken = content.spokenText
        if (spoken.isNotBlank()) sink.speakUrgent(spoken)
        AdvisoryDispatch(content.kind, spoken, clock() - start)
    }

    /** 退出/复位：解除安全锁并停声，使下一次课程可正常播报。 */
    fun onSessionReset() = synchronized(lock) {
        safetyLocked = false
        generation++
        sink.stop()
    }

    companion object {
        /**
         * 抢占预算（毫秒）：从风险触发到 stop+urgent 下发必须在 500ms 内。
         * 策略层为同步调用，正常远小于该值；真机 TTS 出声延迟另行验收。
         */
        const val RISK_PREEMPT_SLA_MS = 500L
    }
}

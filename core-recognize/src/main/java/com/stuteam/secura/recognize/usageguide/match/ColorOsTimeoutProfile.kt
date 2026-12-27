package com.stuteam.secura.recognize.usageguide.match

import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.UsageGuide

/** 每次练习开始时确定一次目标，之后即使系统值先于页面刷新也不更换目标。 */
object ColorOsTimeoutProfile {
    const val GUIDE_ID = "sys_lock_timeout"
    const val TWO_MINUTES = 120_000L
    private const val FIVE_MINUTES = 300_000L

    fun forStart(guide: UsageGuide, initialMs: Long?): UsageGuide {
        if (guide.id != GUIDE_ID || initialMs != TWO_MINUTES) return guide
        val choice = guide.steps.last()
        val success = choice.success as? SuccessCondition.PageMatch ?: return guide
        if (success.screenTimeoutMs != initialMs) return guide
        val alternate = choice.copy(
            targets = listOf(choice.targets.single().copy(texts = listOf("5 分钟"))),
            success = success.copy(screenTimeoutMs = FIVE_MINUTES),
            hintShort = "点「5 分钟」",
            hintFull = "点五分钟，返回后核对时长"
        )
        return guide.copy(steps = guide.steps.dropLast(1) + alternate)
    }
}

package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.usageguide.model.GuideWave
import com.stuteam.secura.recognize.usageguide.model.PageCondition
import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.TeachingMode
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideCategory
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep
import com.stuteam.secura.recognize.usageguide.model.WrongActionPolicy

/** C-21 测试共用的最小引导夹具。 */
object GuideFixtures {

    fun step(
        id: String,
        hintShort: String = "短提示$id",
        hintFull: String = "完整提示$id",
        action: com.stuteam.secura.recognize.usageguide.model.ActionSpec? = null
    ): UsageGuideStep = UsageGuideStep(
        id = id,
        page = PageCondition(packages = emptyList()),
        targets = emptyList(),
        action = action,
        success = SuccessCondition.StopBeforeConfirm,
        timeoutMs = 10_000L,
        hintFull = hintFull,
        hintShort = hintShort,
        onWrong = WrongActionPolicy.STAY_CURRENT_STEP,
        canStartHere = true
    )

    fun guide(
        id: String = "g1",
        title: String = "测试课",
        vararg steps: UsageGuideStep,
        category: UsageGuideCategory = UsageGuideCategory.SETTING,
        mode: TeachingMode = TeachingMode.FULL
    ): UsageGuide = UsageGuide(
        id = id,
        title = title,
        category = category,
        wave = GuideWave.P0,
        mode = mode,
        appProfile = "generic",
        targetPackage = "com.example",
        steps = steps.toList()
    )
}

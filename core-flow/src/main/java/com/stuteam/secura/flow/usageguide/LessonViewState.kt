package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.OverlayTouchMode
import com.stuteam.secura.recognize.usageguide.model.TeachingMode
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideCategory
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep

/**
 * C 输出给 A 的引导渲染与播报快照（C-15，对应分工第七节契约）。
 *
 * A 只负责渲染与发声，不直接改步骤索引；所有推进都通过 [LessonEngine] 的方法。
 *
 * 约束：
 * - [blocked] == true 时 [targetRect] 必须为 null，A 只渲染整页风险层；
 * - [targetRect] == null 且非风险态时，A 只画文字与方向提示，不画默认框；
 * - [safetyChecklist] 非空表示 HALF 课到达安全截断点，A 渲染核对清单。
 */
data class LessonViewState(
    val guideId: String?,
    val title: String?,
    val category: UsageGuideCategory?,
    val mode: TeachingMode?,
    val stepIndex: Int,
    val totalSteps: Int,
    val state: LessonState,
    val step: UsageGuideStep?,
    val hintFull: String?,
    val hintShort: String?,
    val targetRect: ScreenRect?,
    val actionType: ActionType?,
    val overlayTouchMode: OverlayTouchMode?,
    val blocked: Boolean,
    val blockReason: String?,
    val safetyChecklist: List<String>,
    /** 当前步连续错误次数（撤架策略 C-17 与纠错播报使用） */
    val errorCount: Int,
    /** 最近一次纠错原因短文案，null 表示无 */
    val correction: String?,
    val canGoPrevious: Boolean,
    val isLastStep: Boolean,
    /** 暂停前所处状态，供 A 显示“继续”后回到正确界面 */
    val pauseOrigin: LessonState?
) {
    /** 是否处于需要展示高亮目标的活动步骤（讲解/等待/纠错/暂停） */
    val isStepActive: Boolean
        get() = state == LessonState.EXPLAINING ||
            state == LessonState.WAITING_ACTION ||
            state == LessonState.CORRECTING ||
            state == LessonState.PAUSED

    companion object {
        /** 无引导时的初始快照 */
        fun empty() = LessonViewState(
            guideId = null,
            title = null,
            category = null,
            mode = null,
            stepIndex = -1,
            totalSteps = 0,
            state = LessonState.IDLE,
            step = null,
            hintFull = null,
            hintShort = null,
            targetRect = null,
            actionType = null,
            overlayTouchMode = null,
            blocked = false,
            blockReason = null,
            safetyChecklist = emptyList(),
            errorCount = 0,
            correction = null,
            canGoPrevious = false,
            isLastStep = false,
            pauseOrigin = null
        )
    }
}

/**
 * 引擎一次操作的结果，供上层（A-21 会话编排 / C-16 裁决器）决定是否播报或渲染。
 */
sealed interface LessonResult {
    /** 已推进到指定步骤（0-based），进入讲解 */
    data class Advanced(val stepIndex: Int) : LessonResult

    /** 停留在当前步（如页面尚未变化、WAITING） */
    data class Stayed(val state: LessonState) : LessonResult

    /** 纠错停留，错误计数已增加 */
    data class Corrected(val errorCount: Int, val reason: String?) : LessonResult

    /** 命中风险或安全截断，已锁定到 [LessonState.SAFETY_STOPPED] */
    data class SafetyStopped(val reason: String?, val checklist: List<String>) : LessonResult

    /** 全部步骤完成，进入复习态 */
    object ReviewReached : LessonResult

    /** 操作被拒绝，状态未改变 */
    data class Rejected(val failure: LessonTransitionFailure) : LessonResult
}

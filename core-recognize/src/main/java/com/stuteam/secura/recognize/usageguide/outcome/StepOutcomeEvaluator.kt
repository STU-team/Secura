package com.stuteam.secura.recognize.usageguide.outcome

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.ColorOsFontProfile
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.match.TargetLocator
import com.stuteam.secura.recognize.usageguide.match.matchesState
import com.stuteam.secura.recognize.usageguide.match.riskReason
import com.stuteam.secura.recognize.usageguide.match.normalized
import com.stuteam.secura.recognize.usageguide.match.sliderProgress
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep

enum class StepOutcome {
    WAITING, COMPLETED, ALREADY_AT_TARGET, WRONG_DIRECTION, BLOCKED, STOP_BEFORE_CONFIRM
}

enum class ObservedAction { CLICK, LONG_CLICK, SCROLL, DRAG }

data class StepActionEvidence(
    val action: ObservedAction,
    val packageName: String,
    val targetMatched: Boolean
)

object StepOutcomeEvaluator {
    fun returnedFromWechatEditor(step: UsageGuideStep, before: PageSnapshot?, after: PageSnapshot, screen: ScreenRect): Boolean {
        if (step.id != "wx_font_size_save" || before == null || before.packageName != "com.tencent.mm" ||
            after.packageName != before.packageName || riskReason(before) != null || riskReason(after) != null) return false
        val destination = (step.success as? SuccessCondition.PageMatch)?.page ?: return false
        return PageStepMatcher.matchingNodes(step.page, before, screen) != null &&
            PageStepMatcher.matchingNodes(destination, after, screen) != null
    }

    /** before 由会话保存为当前步骤的操作前快照；动作事件只作辅助证据。 */
    fun evaluate(
        step: UsageGuideStep,
        before: PageSnapshot,
        after: PageSnapshot,
        screen: ScreenRect,
        action: StepActionEvidence? = null,
        fontScaleAtStart: Float? = null
    ): StepOutcome {
        val transit = step.id.startsWith("transit_qr_")
        if (riskReason(after, transit) != null || riskReason(before, transit) != null) return StepOutcome.BLOCKED
        val success = step.success
        if (success == SuccessCondition.StopBeforeConfirm) {
            return if (PageStepMatcher.matchingNodes(step.page, after, screen) != null) {
                StepOutcome.STOP_BEFORE_CONFIRM
            } else StepOutcome.WAITING
        }
        val beforeNodes = PageStepMatcher.matchingNodes(step.page, before, screen) ?: return StepOutcome.WAITING
        val beforeTarget = TargetLocator.locate(step.targets, beforeNodes, screen)
        if (step.targets.isNotEmpty() && beforeTarget == null) return StepOutcome.WAITING
        if (beforeTarget != null && ColorOsFontProfile.matches(step, beforeTarget.node)) {
            val profile = ColorOsFontProfile
            val previousScale = before.systemFontScale ?: return StepOutcome.WAITING
            val appliedScale = after.systemFontScale ?: return StepOutcome.WAITING
            if (!previousScale.isFinite() || !appliedScale.isFinite() ||
                after.packageName != profile.packageName
            ) return StepOutcome.WAITING
            val baseline = fontScaleAtStart ?: previousScale
            if (!baseline.isFinite()) return StepOutcome.WAITING
            val confirmed = if (action != null) {
                action.action == ObservedAction.CLICK && action.targetMatched && action.packageName == profile.packageName
            } else {
                // ColorOS 重建设置窗口时，可能收不到「应用」的点击回调。
                // 仅在本轮已进入预览、确实回到了显示设置且系统字号已改变时接受。
                fontScaleAtStart != null && profile.returnedToDisplay(after, screen)
            }
            return completedIf(
                confirmed && profile.pendingApply(beforeNodes, screen) != null &&
                    appliedScale > 0 && previousScale > 0 && appliedScale != previousScale && appliedScale != baseline
            )
        }
        if (success is SuccessCondition.PageMatch) {
            val destinationBefore = PageStepMatcher.matchingNodes(success.page, before, screen)
            val destinationAfter = PageStepMatcher.matchingNodes(success.page, after, screen)
            if (step.id == "bus_query_direction" && step.action?.type == ActionType.INPUT_SELF) {
                // 高德预选最近站，相邻站的到站提示可能完全一样。刷新时间不能算选站。
                val detail = PageStepMatcher.matchingNodes(step.page, after, screen) ?: return StepOutcome.WAITING
                val previous = selectedBusStation(beforeNodes)
                val current = selectedBusStation(detail)
                if (previous != null || current != null) {
                    if (previous == null || current == null || previous == current) return StepOutcome.WAITING
                    if (destinationAfter == null && detail.none { stationDistance.containsMatchIn(it.text.normalized()) })
                        return StepOutcome.WAITING
                } else if (destinationBefore != null || destinationAfter == null) return StepOutcome.WAITING
            } else if (destinationBefore != null || destinationAfter == null) return StepOutcome.WAITING
            // 微信按返回也会回到同一菜单。只有点中了「完成」并返回正确页面才可自动结课。
            if (step.id == "wx_font_size_save" &&
                (action?.action != ObservedAction.CLICK || !action.targetMatched ||
                    action.packageName != before.packageName || before.packageName != after.packageName)
            ) return StepOutcome.WAITING
            if (step.id == "recorder_note_save" && before.packageName == "com.coloros.soundrecorder" &&
                beforeNodes.any { it.resourceId == "com.coloros.soundrecorder:id/menu_save" } &&
                (action?.action != ObservedAction.CLICK || !action.targetMatched ||
                    action.packageName != before.packageName || after.packageName != before.packageName)
            ) return StepOutcome.WAITING
            // 自动重连和后台扫描也可能更新列表。自主选择课必须看到本轮目标行的点击。
            if (step.action?.type == ActionType.INPUT_SELF &&
                (action?.action != ObservedAction.CLICK || !action.targetMatched ||
                    action.packageName != before.packageName || before.packageName != after.packageName)
            ) return StepOutcome.WAITING
            val duration = success.screenTimeoutMs ?: return StepOutcome.COMPLETED
            val previous = before.screenTimeoutMs ?: return StepOutcome.WAITING
            val label = step.targets.singleOrNull()?.texts?.singleOrNull()?.normalized() ?: return StepOutcome.WAITING
            // ColorOS 单选弹窗消失得很快，可能没有点击事件。此时要求原选中项和新目标行均可核对。
            val selected = if (action != null) {
                action.action == ObservedAction.CLICK && action.targetMatched && action.packageName == after.packageName
            } else {
                val target = beforeTarget?.bounds ?: return StepOutcome.WAITING
                val radios = beforeNodes.filter { it.checkable && it.className == "android.widget.RadioButton" }
                val aligned = radios.singleOrNull { it.bounds.top < target.bottom && it.bounds.bottom > target.top }
                aligned?.checked == false && radios.count { it.checked } == 1
            }
            return completedIf(
                selected && previous > 0 && previous != duration && after.screenTimeoutMs == duration &&
                    before.packageName == after.packageName && destinationAfter?.count { it.hasLabel(label) } == 1
            )
        }

        if (before.packageName != after.packageName) return StepOutcome.WAITING
        val afterNodes = PageStepMatcher.matchingNodes(step.page, after, screen) ?: return StepOutcome.WAITING
        if (beforeNodes.first().window != afterNodes.first().window) return StepOutcome.WAITING
        return when (success) {
            is SuccessCondition.TextAppeared -> completedIf(success.texts.any { text ->
                val label = text.normalized()
                label.isNotEmpty() && afterNodes.any { it.hasLabel(label) } && beforeNodes.none { it.hasLabel(label) }
            })
            is SuccessCondition.NodeState -> {
                val previous = TargetLocator.locate(listOf(success.target), beforeNodes, screen)?.node
                val current = TargetLocator.locate(listOf(success.target), afterNodes, screen)?.node
                when {
                    previous == null || current == null -> StepOutcome.WAITING
                    success.checked != null && !previous.checkable -> StepOutcome.WAITING
                    !current.matchesState(success) -> StepOutcome.WAITING
                    previous.matchesState(success) -> StepOutcome.ALREADY_AT_TARGET
                    else -> StepOutcome.COMPLETED
                }
            }
            is SuccessCondition.SliderReached -> sliderOutcome(success, beforeNodes, afterNodes, screen)
            SuccessCondition.BrightnessIncreased, SuccessCondition.MediaVolumeIncreased -> {
                val original = beforeTarget?.node
                val updated = TargetLocator.locate(step.targets, afterNodes, screen)?.node
                if (original == null || updated == null || original.resourceId != updated.resourceId ||
                    original.className != updated.className || original.containerLabel != updated.containerLabel ||
                    action?.action != ObservedAction.DRAG || !action.targetMatched ||
                    action.packageName != after.packageName
                ) return StepOutcome.WAITING

                if (success == SuccessCondition.BrightnessIncreased) {
                    val previous = before.userBrightness ?: return StepOutcome.WAITING
                    val current = after.userBrightness ?: return StepOutcome.WAITING
                    if (!previous.value.isFinite() || !current.value.isFinite() ||
                        previous.automatic != current.automatic
                    ) return StepOutcome.WAITING
                    relativeDragOutcome(previous.value, current.value)
                } else {
                    val previous = before.mediaVolume ?: return StepOutcome.WAITING
                    val current = after.mediaVolume ?: return StepOutcome.WAITING
                    if (previous.output.isBlank() || previous.output != current.output || previous.maximum <= 0 ||
                        previous.maximum != current.maximum || previous.level !in 0..previous.maximum ||
                        current.level !in 0..current.maximum
                    ) return StepOutcome.WAITING
                    relativeDragOutcome(previous.level.toDouble(), current.level.toDouble())
                }
            }
            is SuccessCondition.SliderChanged -> {
                val a = beforeTarget?.node ?: return StepOutcome.WAITING
                val b = TargetLocator.locate(listOf(success.target), afterNodes, screen)?.node
                    ?: return StepOutcome.WAITING
                val start = a.sliderProgress() ?: return StepOutcome.WAITING
                val end = b.sliderProgress() ?: return StepOutcome.WAITING
                completedIf(a.resourceId == b.resourceId && a.className == b.className &&
                    a.parentResourceId == b.parentResourceId && a.rangeMin == b.rangeMin &&
                    a.rangeMax == b.rangeMax && start != end)
            }
            SuccessCondition.VolumeKeyIncreased -> {
                val a = before.mediaVolume ?: return StepOutcome.WAITING
                val b = after.mediaVolume ?: return StepOutcome.WAITING
                if (a.output.isBlank() || a.output != b.output || a.maximum <= 0 || a.maximum != b.maximum ||
                    a.level !in 0..a.maximum || b.level !in 0..b.maximum) return StepOutcome.WAITING
                if (a.level == a.maximum) StepOutcome.ALREADY_AT_TARGET
                else relativeDragOutcome(a.level.toDouble(), b.level.toDouble())
            }
            SuccessCondition.PhotoSaved -> {
                val previous = before.savedCameraPhotoCount
                val current = after.savedCameraPhotoCount
                completedIf(
                    action?.action == ObservedAction.CLICK && action.targetMatched &&
                        action.packageName == after.packageName && previous != null && previous >= 0 &&
                        current != null && current > previous
                )
            }
            SuccessCondition.EventConfirmed -> {
                val expected = when (step.action?.type) {
                    ActionType.TAP, ActionType.TOGGLE -> ObservedAction.CLICK
                    ActionType.LONG_PRESS -> ObservedAction.LONG_CLICK
                    ActionType.SWIPE -> ObservedAction.SCROLL
                    else -> null
                }
                completedIf(action != null && action.targetMatched && action.packageName == after.packageName &&
                    action.action == expected)
            }
            is SuccessCondition.PageMatch, SuccessCondition.StopBeforeConfirm -> StepOutcome.WAITING
        }
    }

    private val stationDistance = Regex("""\d+站[·•|,，]?\d+(?:\.\d+)?公里""")

    // 高德线路详情中，站名同时出现在换向下方的横向标题和更低的竖向站点列表。
    private fun selectedBusStation(nodes: List<PageNode>): String? {
        val direction = nodes.firstOrNull { it.text.normalized() == "换向" } ?: return null
        val below = nodes.filter { it.bounds.top >= direction.bounds.bottom && it.text.isNotBlank() }
        return below.filter { title ->
            val name = title.text.normalized()
            name.length >= 2 && title.bounds.right - title.bounds.left > title.bounds.bottom - title.bounds.top &&
                below.any { row ->
                    row.bounds.top > title.bounds.bottom &&
                        row.bounds.bottom - row.bounds.top > row.bounds.right - row.bounds.left &&
                        row.text.normalized() == name
                }
        }.singleOrNull()?.text?.normalized()
    }

    private fun relativeDragOutcome(previous: Double, current: Double): StepOutcome = when {
        current > previous -> StepOutcome.COMPLETED
        current < previous -> StepOutcome.WRONG_DIRECTION
        else -> StepOutcome.WAITING
    }

    private fun PageNode.hasLabel(label: String) = text.normalized() == label || desc.normalized() == label

    private fun sliderOutcome(
        condition: SuccessCondition.SliderReached,
        before: List<PageNode>,
        after: List<PageNode>,
        screen: ScreenRect
    ): StepOutcome {
        val original = TargetLocator.locate(condition.alternatives + condition.target, before, screen)?.node
            ?: return StepOutcome.WAITING
        val updated = TargetLocator.locate(condition.alternatives + condition.target, after, screen)?.node
            ?: return StepOutcome.WAITING
        if (original.className != updated.className || original.resourceId != updated.resourceId || original.parentResourceId != updated.parentResourceId ||
            original.rangeMin != updated.rangeMin || original.rangeMax != updated.rangeMax
        ) return StepOutcome.WAITING
        val previous = original.sliderProgress()
            ?: return StepOutcome.WAITING
        val current = updated.sliderProgress()
            ?: return StepOutcome.WAITING
        if (current < previous) return StepOutcome.WRONG_DIRECTION
        if (previous >= condition.minProgress) return StepOutcome.ALREADY_AT_TARGET
        return completedIf(current >= condition.minProgress)
    }

    private fun completedIf(condition: Boolean): StepOutcome =
        if (condition) StepOutcome.COMPLETED else StepOutcome.WAITING
}

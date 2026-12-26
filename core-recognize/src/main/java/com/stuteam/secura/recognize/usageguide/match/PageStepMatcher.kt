package com.stuteam.secura.recognize.usageguide.match

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageRecognizer
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.PageWindowType
import com.stuteam.secura.recognize.RecognitionResult
import com.stuteam.secura.recognize.RiskLevel
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.PageCondition
import com.stuteam.secura.recognize.usageguide.model.StepResolution
import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep

object PageStepMatcher {
    fun resolve(
        guideId: String,
        step: UsageGuideStep,
        snapshot: PageSnapshot,
        screen: ScreenRect
    ): StepResolution {
        val result = StepResolution(guideId, step.id, pageMatched = false, targetFound = false)
        val risk = highRiskFor(snapshot)
        if (risk != null || hasCredentialField(snapshot)) {
            return result.copy(
                riskLevel = RiskLevel.HIGH, blocked = true,
                blockReason = risk?.blockReason ?: "请先离开密码输入页面"
            )
        }
        val nodes = matchingNodes(step.page, snapshot, screen)
            ?: return result.copy(unknownReason = "当前页面未匹配")
        if (step.success == SuccessCondition.StopBeforeConfirm) {
            return result.copy(pageMatched = true, haltForGuardedConfirm = true)
        }
        val action = step.action ?: return result.copy(pageMatched = true)
        val target = TargetLocator.locate(step.targets, nodes, screen)
        val slider = if (action.type == ActionType.DRAG && target != null) {
            SliderGesturePlanner.plan(target.node, action.targetProgress, target.bounds)
        } else null
        return result.copy(
            pageMatched = true,
            targetFound = target != null,
            targetRect = target?.bounds,
            actionPoint = when (action.type) {
                ActionType.TAP, ActionType.LONG_PRESS, ActionType.TOGGLE -> target?.bounds?.center()
                ActionType.DRAG -> slider?.start
                else -> null
            },
            dragEndPoint = slider?.end,
            sliderStatus = slider?.status,
            actionType = action.type,
            confidence = target?.confidence ?: 0f,
            unknownReason = if (target == null && step.targets.isNotEmpty()) "未找到唯一按钮" else null
        )
    }

    internal fun matchingNodes(
        condition: PageCondition,
        snapshot: PageSnapshot,
        screen: ScreenRect
    ): List<PageNode>? {
        if (snapshot.packageName !in condition.packages) return null
        val windows = activeNodes(snapshot).filter { it.bounds.intersect(screen) != null }
            .groupBy { it.window }
        // 不拼接多个窗口的页面证据，同名窗口同时匹配时也不猜。
        return windows.values.singleOrNull { nodes ->
            val labels = nodes.flatMap { listOf(it.text.normalized(), it.desc.normalized()) }
            fun contains(value: String): Boolean {
                val expected = value.normalized()
                return expected.isNotEmpty() && labels.any { expected in it }
            }
            condition.allTexts.all(::contains) &&
                (condition.anyTexts.isEmpty() || condition.anyTexts.any(::contains)) &&
                condition.forbiddenTexts.none(::contains)
        }
    }
}

internal fun activeNodes(snapshot: PageSnapshot): List<PageNode> {
    if (snapshot.packageName.isBlank() || snapshot.packageName == securaPackage) return emptyList()
    return snapshot.nodes.filter { node ->
        val window = node.window
        val belongsToActivePackage = if (window != null) {
            window.packageName == snapshot.packageName &&
                (window.type == PageWindowType.APPLICATION || window.type == PageWindowType.SYSTEM)
        } else {
            node.packageName.isEmpty() || node.packageName == snapshot.packageName
        }
        belongsToActivePackage && node.packageName != securaPackage
    }
}

internal fun highRiskFor(snapshot: PageSnapshot): RecognitionResult? =
    PageRecognizer.recognizeHighRisk(snapshot.copy(nodes = activeNodes(snapshot)))

internal fun hasCredentialField(snapshot: PageSnapshot): Boolean =
    activeNodes(snapshot).any { it.password }

private const val securaPackage = "com.stuteam.secura"
private val spacing = Regex("\\s+")
internal fun String.normalized(): String = trim().replace(spacing, "").lowercase()

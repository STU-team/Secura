package com.stuteam.secura.recognize.usageguide.match

import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageRecognizer
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.PageWindowType
import com.stuteam.secura.recognize.RiskLevel
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.PageCondition
import com.stuteam.secura.recognize.usageguide.model.SliderGuideStatus
import com.stuteam.secura.recognize.usageguide.model.StepResolution
import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.TeachingMode
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep

object PageStepMatcher {
    /**
     * 仅在启动引导时使用。系统 Intent 可以直接打开中间页，已到达的入口不计为练习成功。
     * 多个步骤同时匹配时返回空值，交给会话提示用户确认位置。
     */
    fun resolveEntry(guide: UsageGuide, snapshot: PageSnapshot, screen: ScreenRect): StepResolution? {
        if (guide.mode == TeachingMode.KNOWLEDGE) return null
        val first = guide.steps.firstOrNull() ?: return null
        val risk = riskReason(snapshot, guide.id == "transit_qr")
        if (risk != null) return blockedResult(guide.id, first.id, risk)
        if (guide.id == "camera_photo" && ExtraControls.camera(snapshot, screen,
                StepResolution(guide.id, first.id, false, false)) != null) return null
        val entry = guide.steps.singleOrNull { it.canStartHere && matchingNodes(it.page, snapshot, screen) != null }
            ?: return null
        return resolve(guide.id, entry, snapshot, screen)
    }

    private fun blockedResult(guideId: String, stepId: String, reason: String) =
        StepResolution(
            guideId, stepId, pageMatched = false, targetFound = false,
            riskLevel = RiskLevel.HIGH, blocked = true, blockReason = reason
        )

    fun resolve(
        guideId: String,
        step: UsageGuideStep,
        snapshot: PageSnapshot,
        screen: ScreenRect
    ): StepResolution {
        val result = StepResolution(guideId, step.id, pageMatched = false, targetFound = false)
        riskReason(snapshot, guideId == "transit_qr")?.let { return blockedResult(guideId, step.id, it) }
        if (snapshot.packageName in step.page.packages) {
            if (guideId == "camera_photo") ExtraControls.camera(snapshot, screen, result)?.let { return it }
            if (guideId == "calendar_remind" && step.id == "set_time") {
                ExtraControls.timeWheel(snapshot, screen, result)?.let { return it }
            }
        }
        if (guideId == "video_controls" && snapshot.packageName in step.page.packages) {
            val scene = PageRecognizer.recognize(snapshot.copy(nodes = activeNodes(snapshot)))
            if (scene.sceneType == com.stuteam.secura.recognize.SceneType.LIVE_STREAM ||
                scene.sceneType == com.stuteam.secura.recognize.SceneType.LIVE_SHOPPING) {
                // 直播分支只教退出；不把直播中的播放或购物控件当作视频课目标。
                val rect = scene.steps.firstOrNull()?.targetRect?.let {
                    ScreenRect(it[0], it[1], it[2], it[3]).intersect(screen)
                }?.takeIf { bounds ->
                    activeNodes(snapshot).singleOrNull { it.bounds == bounds && it.clickable &&
                        (it.text.ifBlank { it.desc }.trim() in setOf("关闭", "退出直播", "关闭直播", "退出直播间")) } != null
                }
                return result.copy(targetFound = rect != null, targetRect = rect,
                    actionHint = if (rect == null) "先返回，退出直播" else "点这里退出直播")
            }
        }
        val nodes = matchingNodes(step.page, snapshot, screen)
            ?: return result.copy(unknownReason = "当前页面未匹配")
        if (step.success == SuccessCondition.StopBeforeConfirm) {
            return result.copy(pageMatched = true, haltForGuardedConfirm = true)
        }
        val action = step.action ?: return result.copy(pageMatched = true)
        val target = TargetLocator.locate(step.targets, nodes, screen)
        if (target != null && ColorOsFontProfile.matches(step, target.node)) {
            val profile = ColorOsFontProfile
            profile.pendingApply(nodes, screen)?.let { apply ->
                return result.copy(
                    pageMatched = true, targetFound = true, targetRect = apply.bounds,
                    actionType = ActionType.TAP, actionPoint = apply.bounds.center(),
                    actionHint = "点应用，让字号生效", confidence = apply.confidence
                )
            }
            return result.copy(
                pageMatched = true, targetFound = true, targetRect = target.bounds, actionType = ActionType.DRAG,
                actionHint = "拖动滑块，选择合适字号", sliderStatus = SliderGuideStatus.UNAVAILABLE,
                confidence = target.confidence
            )
        }
        val state = step.success as? SuccessCondition.NodeState
        if (action.type == ActionType.TOGGLE && state != null) {
            val control = TargetLocator.locate(listOf(state.target), nodes, screen)?.node
            if (control == null || (state.checked != null && !control.checkable)) {
                return result.copy(pageMatched = true, unknownReason = "无法确认开关状态")
            }
            if (control.matchesState(state)) return result.copy(pageMatched = true)
        }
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
        val matched = windows.values.singleOrNull { nodes ->
            val labels = nodes.flatMap { listOf(it.text.normalized(), it.desc.normalized()) }
            fun contains(value: String): Boolean {
                val expected = value.normalized()
                return expected.isNotEmpty() && labels.any { expected in it }
            }
            condition.allTexts.all(::contains) &&
                (condition.anyTexts.isEmpty() || condition.anyTexts.any(::contains)) &&
                (condition.anyMarkers.isEmpty() || condition.anyMarkers.any(::contains)) &&
                condition.forbiddenTexts.none(::contains) &&
                condition.requiredTargets.all { TargetLocator.locate(listOf(it), nodes, screen) != null }
        } ?: return null
        return if (snapshot.packageName == ColorOsWirelessProfile.PACKAGE) {
            matched.map { ColorOsWirelessProfile.withSwitchState(snapshot.packageName, it) }
        } else {
            matched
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

internal fun PageNode.matchesState(condition: SuccessCondition.NodeState): Boolean =
    (condition.checked == null || (checkable && checked == condition.checked)) &&
        (condition.selected == null || selected == condition.selected)

// 系统验证弹窗可能属于另一个包。逐窗判定，避免把不同窗口的金额和按钮拼成付款证据。
private val transitRisk = Regex("充值|免密|签约|付款|开通支付|支付确认|确认支付|自动扣款|支付密码|立即支付|授权扣款")

internal fun riskReason(snapshot: PageSnapshot, transit: Boolean = false): String? {
    val windows = snapshot.nodes.filter { node ->
        val window = node.window
        node.packageName != securaPackage && window?.packageName != securaPackage &&
            (window == null || window.type == PageWindowType.APPLICATION || window.type == PageWindowType.SYSTEM)
    }.groupBy { node ->
        // 旧采集器没有窗口 ID，至少按节点来源包名隔离。
        node.window to (node.window?.packageName ?: node.packageName.ifBlank { snapshot.packageName })
    }
    for ((source, nodes) in windows) {
        if (nodes.any { it.password }) return "请先离开密码输入页面"
        if (transit && nodes.any { transitRisk.containsMatchIn(it.text.normalized()) ||
                transitRisk.containsMatchIn(it.desc.normalized()) }) return "涉及扣款或签约，请先停下"
        val page = snapshot.copy(packageName = source.second, nodes = nodes)
        PageRecognizer.recognizeHighRisk(page)?.let { return it.blockReason ?: it.title }
    }
    return null
}

private const val securaPackage = "com.stuteam.secura"
private val spacing = Regex("\\s+")
internal fun String.normalized(): String = trim().replace(spacing, "").lowercase()

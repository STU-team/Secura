package com.stuteam.secura.usageguide

import com.stuteam.secura.access.ActionSignalKind
import com.stuteam.secura.access.UserActionSignal
import com.stuteam.secura.flow.learning.FunnelEndReason
import com.stuteam.secura.flow.learning.FunnelStore
import com.stuteam.secura.flow.learning.FunnelViewStateBridge
import com.stuteam.secura.flow.learning.InMemoryFunnelStore
import com.stuteam.secura.flow.usageguide.CoreActionSignal
import com.stuteam.secura.flow.usageguide.CoreSignalKind
import com.stuteam.secura.flow.usageguide.GuideSafetyScriptResolver
import com.stuteam.secura.flow.usageguide.LessonEngine
import com.stuteam.secura.flow.usageguide.LessonResult
import com.stuteam.secura.flow.usageguide.LessonState
import com.stuteam.secura.flow.usageguide.LessonStepCompletionEvaluator
import com.stuteam.secura.flow.usageguide.LessonVerdictBridge
import com.stuteam.secura.flow.usageguide.LessonViewState
import com.stuteam.secura.flow.usageguide.PathEntry
import com.stuteam.secura.flow.usageguide.RecoveryAction
import com.stuteam.secura.flow.usageguide.RecoveryDecision
import com.stuteam.secura.flow.usageguide.RecoveryPolicy
import com.stuteam.secura.flow.usageguide.RecoverySession
import com.stuteam.secura.flow.usageguide.RecoverySnapshot
import com.stuteam.secura.flow.usageguide.RiskSpeechArbitrator
import com.stuteam.secura.flow.usageguide.ScaffoldChangeReason
import com.stuteam.secura.flow.usageguide.ScaffoldLevel
import com.stuteam.secura.flow.usageguide.ScaffoldingDecision
import com.stuteam.secura.flow.usageguide.ScaffoldingSession
import com.stuteam.secura.flow.usageguide.SpeechSink
import com.stuteam.secura.flow.usageguide.StepSpeechOutcome
import com.stuteam.secura.permission.GuidePrivacyPolicy
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.OverlayTouchMode
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.outcome.ObservedAction
import com.stuteam.secura.recognize.usageguide.outcome.StepActionEvidence
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcome
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcomeEvaluator

class GuideSessionHooks(
    val onRender: (LessonViewState, StepResolutionSnapshot?) -> Unit = { _, _ -> },
    val onVisibility: (Boolean) -> Unit = {},
    val onSpeak: (String) -> Unit = {},
    /** C-22 风险/核对清单等抢占式播报：立即打断当前语音，跳过起播延迟。 */
    val onUrgentSpeak: (String) -> Unit = {},
    val onStopSpeaking: () -> Unit = {},
    val onRequestReevaluate: (Long) -> Unit = {},
    val onReleaseOverlay: () -> Unit = {},
    val onScaffoldDecision: (ScaffoldingDecision) -> Unit = {},
    val onRecovery: (RecoveryDecision) -> Unit = {},
    val onScaffoldLevelChanged: (ScaffoldLevel) -> Unit = {}
)

data class StepResolutionSnapshot(val targetLeft: Int, val targetTop: Int, val targetRight: Int, val targetBottom: Int)

/**
 * A-21 纯逻辑编排策略：连接 C-15 LessonEngine、C-16 完成裁决、C-17 撤架（ScaffoldingSession）、
 * C-18 走丢恢复（RecoverySession）与 B 页面匹配，并处理 A-24 权限弹窗/锁屏/窗口采集规则。
 * 不依赖 Android 类，全部场景可用注入时钟与构造参数在 JVM 直接断言。
 */
class GuideSessionPolicy(
    private val ownPackage: String,
    val targetPackages: Set<String>,
    private val homePackages: Set<String> = emptySet(),
    private val permissionPackages: Set<String> = DEFAULT_PERMISSION_PACKAGES,
    private val speakEnabled: Boolean = true,
    private val hooks: GuideSessionHooks = GuideSessionHooks(),
    private val initialScaffoldLevel: ScaffoldLevel = ScaffoldLevel.L1,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    /** C-23 脱敏学习漏斗持久化；默认内存实现，Controller 注入 SharedPreferences 实现。 */
    private val funnelStore: FunnelStore = InMemoryFunnelStore()
) {
    var currentScreen: ScreenRect = ScreenRect(0, 0, 1080, 1920)
        private set

    var stopped: Boolean = false
        private set

    var overlayVisible: Boolean = false
        private set

    val isScreenLocked: Boolean
        get() = screenLocked

    val recoveryMessage: String?
        get() = activeRecoveryMessage

    val currentScaffoldLevel: ScaffoldLevel
        get() = lastScaffoldDecision?.level ?: scaffolding.level

    val canLowerDifficulty: Boolean
        get() = lastScaffoldDecision?.canLowerDifficulty == true

    private var awayFromTarget = true
    private var permissionOpen = false
    private var screenLocked = false
    private var pendingCoreSignal: CoreActionSignal? = null
    private var pendingAt = 0L
    private var cameraShutterSeen = false
    private var fontReturned = false
    val confirmWechatSave: Boolean
        get() = fontReturned && !stopped && overlayVisible && !screenLocked && !awayFromTarget &&
            !permissionOpen && engine.currentStep?.id == "wx_font_size_save" &&
            engine.state in setOf(LessonState.WAITING_ACTION, LessonState.CORRECTING)
    private var beforeSnapshot: PageSnapshot? = null
    private var beforeStepId: String? = null
    private var lastHintSpokenForStep: String? = null
    private var lastView: LessonViewState? = null
    private var lastScaffoldStepKey: String? = null
    private var lastScaffoldDecision: ScaffoldingDecision? = null
    private var lastPersistedLevel: ScaffoldLevel = initialScaffoldLevel
    private var activeRecoveryMessage: String? = null
    private var missingTargetStreak = 0
    private val pathHistory = ArrayList<PathEntry>()

    private val adjudicator = LessonStepCompletionEvaluator()
    private val scaffolding = ScaffoldingSession(initialScaffoldLevel)
    private val recoverySession = RecoverySession()
    val engine: LessonEngine = LessonEngine { view -> onViewState(view) }

    /**
     * C-22 语音互斥闸：所有步骤语音与安全播报都经此下发。
     * 安全锁定期步骤语音被丢弃，风险/清单在同一临界区内先停旧再播新。
     */
    private val speechGate = RiskSpeechArbitrator(object : SpeechSink {
        override fun stop() = hooks.onStopSpeaking()
        override fun speakStep(text: String) = hooks.onSpeak(text)
        override fun speakUrgent(text: String) = hooks.onUrgentSpeak(text)
    })

    /** C-23 学习漏斗：只接收状态/计数，落库内容不含页面文本与聊天。 */
    private val funnelBridge = FunnelViewStateBridge(
        store = funnelStore,
        clock = clockMs
    )

    private fun nowMs(): Long = clockMs()

    private fun onViewState(view: LessonViewState) {
        lastView = view
        if (stopped) return
        // C-23：漏斗只消费状态机快照中的 ID/状态/错误计数；stop() 会显式补 INTERRUPTED。
        funnelBridge.onView(view)
        syncScaffoldStep(view)
        if (view.state == LessonState.EXITED || view.state == LessonState.IDLE) {
            overlayVisible = false
            // C-22 退出/复位时解除安全锁并停声，避免下一课被旧锁挡住。
            speechGate.onSessionReset()
            return
        }
        if (view.state == LessonState.SAFETY_STOPPED) {
            activeRecoveryMessage = null
            overlayVisible = true
            // C-22：同一临界区内停掉上一条步骤语音并播风险说明/HALF 核对清单；
            // 锁定期内 tick/撤架揭示等路径的步骤语音会被仲裁器直接丢弃。
            val safetyContent = GuideSafetyScriptResolver.resolveStop(
                checklist = view.safetyChecklist,
                stopStepHint = view.hintFull
            )
            speechGate.onSafetyStop(safetyContent)
            hooks.onVisibility(true)
            hooks.onRender(view, null)
            return
        }
        if (view.state == LessonState.REVIEW) {
            activeRecoveryMessage = null
            overlayVisible = true
            hooks.onStopSpeaking()
            hooks.onVisibility(true)
            hooks.onRender(view, null)
            return
        }
        if (overlayVisible && !awayFromTarget && !permissionOpen && !screenLocked) {
            hooks.onRender(view, currentSnap())
        }
        if (view.state == LessonState.EXPLAINING) {
            val st = view.step
            if (st != null) {
                val d = lastScaffoldDecision ?: scaffolding.decision(nowMs())
                // 严格按 C-17 提示深度决定播报：L1 与 L2 揭示后播完整讲解，L2 前 8 秒与 L3 初始不播
                val key = "${view.stepIndex}:${st.id}:${d.hintMode}"
                if (speakEnabled && d.speakFullHint && lastHintSpokenForStep != key) {
                    lastHintSpokenForStep = key
                    // C-22：SOS 启用步等课程级提醒走抢占播报（含步骤提示+安全提醒），其余走普通步骤语音。
                    val advisory = GuideSafetyScriptResolver.stepAdvisory(engine.guide, view.stepIndex)
                    if (advisory != null) {
                        speechGate.onAdvisory(advisory)
                    } else {
                        speechGate.onStepSpeech(view.hintFull ?: view.hintShort.orEmpty())
                    }
                }
                engine.beginWaiting()
            }
        }
    }

    private fun syncScaffoldStep(view: LessonViewState) {
        val st = view.step ?: return
        val key = "${view.stepIndex}:${st.id}"
        if (key != lastScaffoldStepKey) {
            lastScaffoldStepKey = key
            cameraShutterSeen = false
            pendingCoreSignal = null
            beforeSnapshot = null
            beforeStepId = null
            activeRecoveryMessage = null
            missingTargetStreak = 0
            val d = scaffolding.startStep(nowMs())
            applyScaffoldDecision(d)
        }
    }

    private fun applyScaffoldDecision(d: ScaffoldingDecision) {
        lastScaffoldDecision = d
        hooks.onScaffoldDecision(d)
        if (d.level != lastPersistedLevel) {
            lastPersistedLevel = d.level
            hooks.onScaffoldLevelChanged(d.level)
        }
    }

    private fun currentSnap(): StepResolutionSnapshot? {
        if (activeRecoveryMessage != null) return null
        // 练习难度只调节讲解，可靠目标始终保持可见。
        val r = engine.resolution?.targetRect ?: return null
        // C-18 铁律：空矩形或非法矩形绝不返回给渲染层画高亮
        if (r.right <= r.left || r.bottom <= r.top) return null
        return StepResolutionSnapshot(r.left, r.top, r.right, r.bottom)
    }

    fun loadLesson(guide: UsageGuide): Boolean {
        if (stopped || engine.state != LessonState.IDLE) return false
        val r = engine.load(guide)
        overlayVisible = true
        return r !is LessonResult.Rejected
    }

    fun startFirstStep() {
        if (stopped || engine.state != LessonState.READY) return
        engine.start()
        hooks.onRequestReevaluate(120L)
    }

    fun onSpeechDone() {
        if (!stopped && engine.state == LessonState.EXPLAINING) engine.beginWaiting()
    }

    /** 定时心跳（建议 1000ms）：驱动 C-17 L2 8 秒揭示与 L3 25 秒/错误降级。 */
    fun tick(now: Long = nowMs()) {
        if (stopped) return
        val d = scaffolding.tick(now)
        applyScaffoldDecision(d)
        if (d.autoChanged) {
            maybeSpeakReveal(d)
            hooks.onRequestReevaluate(0L)
        }
        refreshRender()
    }

    private fun maybeSpeakReveal(d: ScaffoldingDecision) {
        val revealReasons = setOf(
            ScaffoldChangeReason.L2_IDLE_REVEAL,
            ScaffoldChangeReason.L3_ERROR_LIMIT,
            ScaffoldChangeReason.L3_TIMEOUT,
            ScaffoldChangeReason.L3_IDLE_GRACE,
            ScaffoldChangeReason.MANUAL_LOWER
        )
        if (speakEnabled && d.speakFullHint && d.changeReason in revealReasons) {
            engine.currentStep?.let { st ->
                // C-22：撤架揭示语音同样过互斥闸，安全锁定期不得补播下一步指令。
                val outcome = speechGate.onStepSpeech(st.hintFull.ifBlank { st.hintShort })
                // C-23：只有真正下发的撤架提示才计入漏斗 hintCount（被安全锁丢弃不计）。
                if (outcome.outcome == StepSpeechOutcome.SPOKEN) funnelBridge.onHintSpoken()
            }
        }
    }

    /** 手动“慢一点/降低难度”：C-17 语义为增强辅助（L3→L2→L1）。 */
    fun manualLowerDifficulty() {
        if (stopped) return
        val d = scaffolding.manualLower(nowMs())
        applyScaffoldDecision(d)
        maybeSpeakReveal(d)
        refreshRender()
        hooks.onRequestReevaluate(60L)
    }

    /** C-18 RESTART_FROM_STEP：只重讲当前步，不伪造中间步骤的完成记录。 */
    fun retryCurrentStep() {
        if (stopped || engine.state == LessonState.SAFETY_STOPPED) return
        funnelBridge.onRetryRequested()
        recoverySession.reset()
        activeRecoveryMessage = null
        engine.retryCurrentStep()
        applyScaffoldDecision(scaffolding.startStep(nowMs()))
        refreshRender()
        hooks.onRequestReevaluate(80L)
    }

    /** A-24 锁屏/黑屏恢复：灭屏挂起并停讲，解锁返回时恢复原步并重评。 */
    fun onScreenLocked(locked: Boolean) {
        if (stopped || screenLocked == locked) return
        screenLocked = locked
        if (locked) {
            hooks.onStopSpeaking()
            overlayVisible = false
            pauseActiveEngine()
            hooks.onVisibility(false)
        } else {
            awayFromTarget = false
            permissionOpen = false
            resumeIfPaused()
            showOverlayAndRefresh(true)
        }
    }

    /** 当前窗口包变化：处理 Home 往返、权限弹窗开关、返回栈临时离开 */
    fun onWindowPackage(pkg: String) {
        fontReturned = false
        if (stopped || screenLocked || pkg.isBlank() || engine.guide == null) return
        when {
            pkg == ownPackage -> {
                if (engine.guide?.id in PracticeApps.courses) {
                    pendingCoreSignal = null
                    beforeSnapshot = null
                    hooks.onVisibility(false)
                }
                return
            }
            pkg in permissionPackages -> {
                pendingCoreSignal = null
                beforeSnapshot = null
                permissionOpen = true
                hooks.onStopSpeaking()
                overlayVisible = false
                hooks.onVisibility(false)
            }
            pkg == GuidePrivacyPolicy.SYSTEMUI_PACKAGE -> {
                pendingCoreSignal = null
                // 下拉状态栏/锁屏临时窗口：收起框停讲但可随回到目标页立即恢复
                awayFromTarget = true
                hooks.onStopSpeaking()
                overlayVisible = false
                pauseActiveEngine()
                hooks.onVisibility(false)
            }
            pkg in targetPackages -> {
                val shouldReevaluate = awayFromTarget || permissionOpen
                awayFromTarget = false
                permissionOpen = false
                resumeIfPaused()
                showOverlayAndRefresh(shouldReevaluate)
            }
            pkg in homePackages || pkg.isNotBlank() -> {
                pendingCoreSignal = null
                beforeSnapshot = null
                if (!awayFromTarget || !permissionOpen) {
                    awayFromTarget = true
                    permissionOpen = false
                    hooks.onStopSpeaking()
                    overlayVisible = false
                    pauseActiveEngine()
                    hooks.onVisibility(false)
                }
            }
        }
    }

    fun suspendForUndo(): Boolean {
        if (stopped || !overlayVisible || screenLocked || awayFromTarget || permissionOpen) return false
        overlayVisible = false
        pauseActiveEngine()
        if (engine.state != LessonState.PAUSED) return false
        pendingCoreSignal = null
        beforeSnapshot = null
        beforeStepId = null
        hooks.onStopSpeaking()
        hooks.onVisibility(false)
        return true
    }

    fun resumeFromUndo() {
        if (stopped || screenLocked || engine.state != LessonState.PAUSED) return
        resumeIfPaused()
        overlayVisible = true
        hooks.onVisibility(true)
        hooks.onRequestReevaluate(0L)
    }

    private fun pauseActiveEngine() {
        if (engine.state == LessonState.EXPLAINING ||
            engine.state == LessonState.WAITING_ACTION ||
            engine.state == LessonState.CORRECTING
        ) {
            engine.pause()
        }
    }

    fun onHostAppResumed() {
        if (stopped || engine.guide == null || screenLocked) return
        awayFromTarget = false
        permissionOpen = false
        resumeIfPaused()
        showOverlayAndRefresh(true)
    }

    private fun resumeIfPaused() {
        if (engine.state == LessonState.PAUSED) engine.resume()
    }

    private fun showOverlayAndRefresh(reevaluateNow: Boolean) {
        overlayVisible = true
        hooks.onVisibility(true)
        refreshRender()
        if (reevaluateNow) hooks.onRequestReevaluate(0L)
    }

    private fun refreshRender() {
        if (stopped || awayFromTarget || permissionOpen || screenLocked) return
        val view = lastView?.takeIf { it.step?.id == engine.currentStep?.id } ?: buildSyntheticView()
        if (view != null && engine.state != LessonState.SAFETY_STOPPED && engine.state != LessonState.REVIEW) {
            hooks.onRender(view, currentSnap())
        }
    }

    private fun buildSyntheticView(): LessonViewState? {
        val g = engine.guide ?: return null
        val s = engine.currentStep ?: return null
        return LessonViewState(
            guideId = g.id, title = g.title, category = g.category, mode = g.mode,
            stepIndex = engine.stepIndex, totalSteps = g.steps.size, state = engine.state,
            step = s, hintFull = s.hintFull, hintShort = s.hintShort,
            targetRect = engine.resolution?.targetRect, actionType = s.action?.type,
            overlayTouchMode = s.action?.overlayTouchMode, blocked = false, blockReason = null,
            safetyChecklist = emptyList(), errorCount = engine.currentErrorCount, correction = null,
            canGoPrevious = engine.stepIndex > 0, isLastStep = engine.stepIndex == g.steps.lastIndex,
            pauseOrigin = null
        )
    }

    fun onSignal(signal: UserActionSignal) {
        if (stopped || awayFromTarget || permissionOpen || screenLocked) return
        if (signal.packageName.isNotBlank() && signal.packageName !in targetPackages &&
            signal.kind != ActionSignalKind.SHIELD_OUTSIDE_TOUCH
        ) return
        val kind = when (signal.kind) {
            ActionSignalKind.CLICK -> CoreSignalKind.CLICK
            ActionSignalKind.LONG_PRESS -> CoreSignalKind.LONG_PRESS
            ActionSignalKind.SCROLL -> CoreSignalKind.SCROLL
            ActionSignalKind.WINDOW_CHANGED -> CoreSignalKind.WINDOW_CHANGED
            ActionSignalKind.CONTENT_CHANGED -> CoreSignalKind.CONTENT_CHANGED
            ActionSignalKind.SHIELD_OUTSIDE_TOUCH -> CoreSignalKind.SHIELD_OUTSIDE_TOUCH
        }
        // 页面刷新只要求重新采集，不是点击，也不能覆盖紧随其前的真实手势。
        // 地图与录音列表初始化会自行滚动，不能把滚动当成点错，更不能覆盖刚收到的点击。
        val listRefresh = kind == CoreSignalKind.SCROLL &&
            engine.guide?.id in setOf("map_nav_home", "bus_query", "recorder_note")
        if (kind == CoreSignalKind.WINDOW_CHANGED || kind == CoreSignalKind.CONTENT_CHANGED || listRefresh) {
            hooks.onRequestReevaluate(150L)
            return
        }
        pendingAt = nowMs()
        val rect = engine.resolution?.targetRect
        val matched = if (kind == CoreSignalKind.SHIELD_OUTSIDE_TOUCH) {
            false
        } else {
            rect?.let { r ->
                val tol = 12
                signal.centerX in (r.left - tol)..(r.right + tol) &&
                    signal.centerY in (r.top - tol)..(r.bottom + tol)
            }
        }
        if (kind == CoreSignalKind.CLICK && matched == true &&
            engine.guide?.id == "camera_photo" && engine.currentStep?.id == "take_photo" &&
            engine.resolution?.pageMatched == true && signal.packageName == "com.oppo.camera" &&
            !signal.passwordField) cameraShutterSeen = true
        pendingCoreSignal = CoreActionSignal(
            kind = kind, packageName = signal.packageName, windowId = signal.windowId,
            simpleClassName = signal.simpleClassName,
            label = if (engine.guide?.id in PracticeApps.courses) "" else signal.label,
            passwordField = signal.passwordField, centerX = signal.centerX, centerY = signal.centerY,
            eventTimeMs = signal.eventTimeMs, latencyMs = signal.latencyMs, targetRectMatched = matched
        )
        hooks.onRequestReevaluate(80L)
    }

    fun onPageSnapshot(snapshot: PageSnapshot, screen: ScreenRect) {
        currentScreen = screen
        // 启动目标应用与创建控制器有先后竞争，首个前台快照可以补回丢失的窗口事件。
        if (!stopped && awayFromTarget && overlayVisible && !permissionOpen && !screenLocked &&
            snapshot.packageName in targetPackages) onWindowPackage(snapshot.packageName)
        if (stopped || awayFromTarget || permissionOpen || screenLocked) return
        val g = engine.guide ?: return
        if (engine.state == LessonState.SAFETY_STOPPED || engine.state == LessonState.REVIEW ||
            engine.state == LessonState.IDLE || engine.state == LessonState.PAUSED
        ) return
        if (snapshot.packageName !in targetPackages) return
        if (snapshot.packageName in permissionPackages || snapshot.packageName == ownPackage ||
            snapshot.packageName == GuidePrivacyPolicy.SYSTEMUI_PACKAGE
        ) return
        // 首次使用协议也含“日历”标题，不能按正常日历页推进或遮住授权按钮。
        if (g.id == "calendar_remind" && snapshot.nodes.any {
                it.resourceId == "com.coloros.calendar:id/disagree" ||
                    it.text.trim() in setOf("不同意", "同意并继续", "同意并使用")
            }) {
            stop()
            return
        }
        val step = engine.currentStep ?: return
        if (step.id != beforeStepId) {
            beforeStepId = step.id
            beforeSnapshot = null
            pendingCoreSignal = null
        }
        val resolution = PageStepMatcher.resolve(g.id, step, snapshot, screen)
        // 零节点微信不一定回传点击。只有确实从编辑页回到显示菜单，才询问本人是否点了完成。
        fontReturned = !resolution.blocked &&
            StepOutcomeEvaluator.returnedFromWechatEditor(step, beforeSnapshot, snapshot, screen)
        if (!resolution.blocked && step.id == "transit_qr_discover" &&
            snapshot.nodes.any { it.selected && it.text == "发现" } &&
            snapshot.nodes.none { it.text == "小程序" }
        ) {
            activeRecoveryMessage = "已到发现，请找小程序"
            pendingCoreSignal = null
            engine.onResolution(resolution.copy(targetFound = false, targetRect = null))
            return
        }
        if (!resolution.blocked && g.id in setOf("wx_font_size", "transit_qr") &&
            snapshot.nodes.none { node ->
                val r = node.bounds
                minOf(r.right, screen.right) > maxOf(r.left, screen.left) &&
                    minOf(r.bottom, screen.bottom) > maxOf(r.top, screen.top) &&
                    (node.text.isNotBlank() || node.desc.isNotBlank())
            }
        ) {
            activeRecoveryMessage = "微信页面暂时读不到，请返回后重试"
            if (step.id != "wx_font_size_save" || nowMs() - pendingAt !in 0..1500L ||
                pendingCoreSignal?.targetRectMatched != true) pendingCoreSignal = null
            // OCR 异步等候时只保留已验证的固定菜单数据，避免丢掉上一步依据。
            if (g.id != "wx_font_size" || beforeSnapshot?.nodes?.any {
                    it.password || (it.text !in setOf("微信","通讯录","发现","我","收藏","朋友圈","表情","设置","通用","界面与显示","字体大小","完成") &&
                        !(it.text.isEmpty() && it.className == "android.widget.SeekBar")) ||
                        it.desc.isNotEmpty()
                } == true) beforeSnapshot = null
            engine.onResolution(resolution.copy(targetFound = false, targetRect = null))
            return
        }
        if (!resolution.blocked && g.id == "map_nav_home" && snapshot.nodes.any {
                it.text.startsWith("设置家") || it.text == "驾车导航使用提示"
            }) {
            activeRecoveryMessage = if (snapshot.nodes.any { it.text == "驾车导航使用提示" })
                "请自己阅读并决定是否同意" else "返回上页，可改用输入终点"
            pendingCoreSignal = null
            engine.onResolution(resolution.copy(targetFound = false, targetRect = null))
            return
        }
        if (resolution.blocked) {
            pendingCoreSignal = null
            beforeSnapshot = null
            engine.onResolution(resolution)
            return
        }
        if (resolution.actionHint != null && g.id in setOf("video_controls","camera_photo","calendar_remind")) {
            cameraShutterSeen = false
            pendingCoreSignal = null
            beforeSnapshot = null
            activeRecoveryMessage = null
            engine.onResolution(resolution)
            return
        }
        if (beforeSnapshot == null && resolution.pageMatched &&
            (step.targets.isEmpty() || resolution.targetFound)) {
            // 风险已按原始快照检查。乘车码课跨帧只保留课程固定词，不保留码值、城市或聊天内容。
            beforeSnapshot = if (g.id == "transit_qr") TransitLabels.minimize(snapshot) else snapshot
        }

        // C-18 走丢恢复：仅生成提示给用户自己操作，绝不产生点击，也不把页面文本写进历史
        val rDecision: RecoveryDecision? = if (engine.state != LessonState.PAUSED) {
            if (!resolution.targetFound && step.targets.isNotEmpty()) missingTargetStreak++ else missingTargetStreak = 0
            appendHistory(snapshot.packageName, resolution.pageMatched)
            val recDecision = recoverySession.evaluate(
                RecoverySnapshot(
                    currentPackage = snapshot.packageName,
                    onGuidePage = resolution.pageMatched,
                    targetFound = resolution.targetFound,
                    targetRect = resolution.targetRect,
                    targetSearchExhausted = missingTargetStreak >= 3,
                    stepHasNoTarget = step.targets.isEmpty(),
                    pageUnknown = snapshot.packageName !in targetPackages,
                    regionHint = step.targets.firstOrNull()?.regionHint,
                    history = pathHistory.toList(),
                    stepIndex = engine.stepIndex
                ),
                stepId = step.id
            )
            activeRecoveryMessage = if (recDecision.action == RecoveryAction.ON_TRACK) null else recDecision.message
            hooks.onRecovery(recDecision)
            recDecision
        } else null

        engine.onResolution(resolution)
        if (engine.state == LessonState.SAFETY_STOPPED) return
        if (engine.state == LessonState.EXPLAINING) {
            refreshRender()
            return
        }

        // 日历启动步只核对落地页，进入前后的页面条件相同，不能等待二次跳转。
        if (g.id == "calendar_remind" && step.id == "open_calendar" &&
            resolution.pageMatched && !resolution.blocked && engine.state == LessonState.WAITING_ACTION
        ) {
            pendingCoreSignal = null
            engine.onOutcome(StepOutcome.COMPLETED)
            return
        }

        val sig = pendingCoreSignal?.takeIf {
            nowMs() - pendingAt in 0..1500L && it.latencyMs in 0..1500L && !it.passwordField
        }
        val obs = when (sig?.kind) {
            CoreSignalKind.LONG_PRESS -> ObservedAction.LONG_CLICK
            CoreSignalKind.SCROLL -> ObservedAction.SCROLL
            CoreSignalKind.CLICK -> ObservedAction.CLICK
            else -> null
        }
        val ownChoice = step.targets.isEmpty() && step.action?.type ==
            com.stuteam.secura.recognize.usageguide.model.ActionType.INPUT_SELF && g.id in PracticeApps.courses
        val evidence = if (obs != null && sig != null && !sig.passwordField) {
            // 自选站点没有固定坐标，仍须同包点击且看到新的目的页。
            StepActionEvidence(obs, sig.packageName, sig.targetRectMatched == true || ownChoice)
        } else null
        val evaluated = runCatching {
            StepOutcomeEvaluator.evaluate(step, beforeSnapshot ?: snapshot, snapshot, screen, evidence)
        }.getOrDefault(StepOutcome.WAITING)
        pendingCoreSignal = null
        if ((ownChoice || (step.id == "wx_font_size_save" && evidence?.targetMatched == true)) &&
            evaluated == StepOutcome.WAITING && obs == ObservedAction.CLICK &&
            nowMs() - pendingAt in 0..1500L) {
            pendingCoreSignal = sig
            return
        }
        val outcome = if (evaluated == StepOutcome.COMPLETED || evaluated == StepOutcome.BLOCKED ||
            evaluated == StepOutcome.STOP_BEFORE_CONFIRM || evaluated == StepOutcome.WRONG_DIRECTION || sig != null
        ) evaluated else null
        val mode = step.action?.overlayTouchMode ?: OverlayTouchMode.SHIELD_OUTSIDE_HOLE
        val verdict = adjudicator.adjudicate(step, sig, resolution.targetRect, outcome, mode)
        val result = LessonVerdictBridge.apply(engine, verdict)
        if (result is LessonResult.Advanced) {
            scaffolding.markCorrect(nowMs())
        } else if (result is LessonResult.Corrected) {
            val d = scaffolding.reportWrong(nowMs())
            applyScaffoldDecision(d)
            if (d.autoChanged) maybeSpeakReveal(d)
        }
        if (result is LessonResult.ReviewReached) {
            beforeSnapshot = null
            beforeStepId = null
        }
        // 恢复提示若刚触发或解除，立刻刷新一次渲染（上一步 onRender 在裁决前发出）
        if (rDecision != null) refreshRender()
    }

    private fun appendHistory(pkg: String, onPath: Boolean) {
        if (pkg.isBlank()) return
        val last = pathHistory.lastOrNull()
        if (last != null && last.packageName == pkg && last.onGuidePath == onPath) return
        pathHistory.add(
            PathEntry(
                packageName = pkg,
                onGuidePath = onPath,
                label = RecoveryPolicy.AppNames.display(pkg)
            )
        )
        while (pathHistory.size > 8) pathHistory.removeAt(0)
    }

    fun goPrevious() {
        if (stopped || engine.state == LessonState.SAFETY_STOPPED) return
        val reopenFont = confirmWechatSave
        fontReturned = false
        pendingCoreSignal = null
        beforeSnapshot = null
        beforeStepId = null
        activeRecoveryMessage = null
        engine.goPrevious()
        if (reopenFont) engine.goPrevious()
        hooks.onRequestReevaluate(80L)
    }

    val canConfirmManually: Boolean
        get() = confirmWechatSave || !stopped && overlayVisible && !screenLocked && !awayFromTarget && !permissionOpen &&
            engine.currentStep?.action?.overlayTouchMode == OverlayTouchMode.FREE_PRACTICE &&
            engine.resolution?.actionHint == null &&
            (engine.guide?.id !in PracticeApps.courses ||
                (engine.currentStep?.id == "take_photo" && cameraShutterSeen && engine.resolution?.targetFound == true)) &&
            engine.currentStep?.id != "open_calendar" &&
            engine.state in setOf(LessonState.WAITING_ACTION, LessonState.CORRECTING)

    fun goNextManual() {
        if (!canConfirmManually) return
        pendingCoreSignal = null
        beforeSnapshot = null
        beforeStepId = null
        activeRecoveryMessage = null
        engine.confirmStepDone()
        hooks.onRequestReevaluate(80L)
    }

    fun onConfigurationChanged(newScreen: ScreenRect) {
        currentScreen = newScreen
        if (stopped) return
        refreshRender()
        hooks.onRequestReevaluate(60L)
    }

    fun stop() {
        if (stopped) return
        stopped = true
        // C-23：先落漏斗中断记录（已到完成/安全终态时为空操作，不重复写）。
        funnelBridge.finishActive(FunnelEndReason.INTERRUPTED)
        pendingCoreSignal = null
        beforeSnapshot = null
        beforeStepId = null
        activeRecoveryMessage = null
        lastScaffoldStepKey = null
        // C-23：释放会话级快照/撤架决策引用，避免退出后仍持有页面状态。
        lastScaffoldDecision = null
        lastHintSpokenForStep = null
        lastView = null
        hooks.onStopSpeaking()
        overlayVisible = false
        hooks.onVisibility(false)
        engine.exit()
        scaffolding.reset(initialScaffoldLevel)
        recoverySession.reset()
        adjudicator.reset()
        speechGate.onSessionReset()
        hooks.onReleaseOverlay()
    }

    companion object {
        val DEFAULT_PERMISSION_PACKAGES: Set<String> = GuidePrivacyPolicy.PERMISSION_DIALOG_PACKAGES
    }
}

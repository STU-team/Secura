package com.stuteam.secura.usageguide

import com.stuteam.secura.access.ActionSignalKind
import com.stuteam.secura.access.UserActionSignal
import com.stuteam.secura.flow.usageguide.CoreActionSignal
import com.stuteam.secura.flow.usageguide.CoreSignalKind
import com.stuteam.secura.flow.usageguide.LessonEngine
import com.stuteam.secura.flow.usageguide.LessonResult
import com.stuteam.secura.flow.usageguide.LessonState
import com.stuteam.secura.flow.usageguide.LessonStepCompletionEvaluator
import com.stuteam.secura.flow.usageguide.LessonVerdictBridge
import com.stuteam.secura.flow.usageguide.LessonViewState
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
    val onStopSpeaking: () -> Unit = {},
    val onRequestReevaluate: (Long) -> Unit = {},
    val onReleaseOverlay: () -> Unit = {}
)

data class StepResolutionSnapshot(val targetLeft: Int, val targetTop: Int, val targetRight: Int, val targetBottom: Int)

/**
 * A-21 纯逻辑编排策略：连接 C-15 LessonEngine、C-16 完成裁决与 B 页面匹配。
 * 不依赖 Android 类，Home 离开/返回、权限弹窗、上一步与退出释放均可单测。
 */
class GuideSessionPolicy(
    private val ownPackage: String,
    val targetPackages: Set<String>,
    private val homePackages: Set<String> = emptySet(),
    private val permissionPackages: Set<String> = DEFAULT_PERMISSION_PACKAGES,
    private val speakEnabled: Boolean = true,
    private val hooks: GuideSessionHooks = GuideSessionHooks()
) {
    var currentScreen: ScreenRect = ScreenRect(0, 0, 1080, 1920)
        private set

    var stopped: Boolean = false
        private set

    var overlayVisible: Boolean = false
        private set

    private var awayFromTarget = true
    private var permissionOpen = false
    private var pendingCoreSignal: CoreActionSignal? = null
    private var beforeSnapshot: PageSnapshot? = null
    private var beforeStepId: String? = null
    private var lastHintSpokenForStep: String? = null

    private val adjudicator = LessonStepCompletionEvaluator()
    val engine: LessonEngine = LessonEngine { view -> onViewState(view) }

    private fun onViewState(view: LessonViewState) {
        if (stopped) return
        if (view.state == LessonState.EXITED || view.state == LessonState.IDLE) {
            overlayVisible = false
            return
        }
        if (view.state == LessonState.SAFETY_STOPPED) {
            overlayVisible = true
            hooks.onStopSpeaking()
            hooks.onVisibility(true)
            hooks.onRender(view, null)
            return
        }
        if (view.state == LessonState.REVIEW) {
            overlayVisible = true
            hooks.onStopSpeaking()
            hooks.onVisibility(true)
            hooks.onRender(view, null)
            return
        }
        if (overlayVisible && !awayFromTarget && !permissionOpen) {
            val snap = engine.resolution?.targetRect?.let {
                StepResolutionSnapshot(it.left, it.top, it.right, it.bottom)
            }
            hooks.onRender(view, snap)
        }
        if (view.state == LessonState.EXPLAINING) {
            val st = view.step
            if (st != null) {
                val key = "${view.stepIndex}:${st.id}"
                if (speakEnabled && lastHintSpokenForStep != key) {
                    lastHintSpokenForStep = key
                    hooks.onSpeak(view.hintFull ?: view.hintShort.orEmpty())
                }
                if (!speakEnabled) engine.beginWaiting()
            }
        }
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
        if (speakEnabled) engine.beginWaiting()
        hooks.onRequestReevaluate(120L)
    }

    fun onSpeechDone() {
        if (!stopped && engine.state == LessonState.EXPLAINING) engine.beginWaiting()
    }

    /** 当前窗口包变化：处理 Home 往返、权限弹窗开关、返回栈临时离开 */
    fun onWindowPackage(pkg: String) {
        if (stopped || pkg.isBlank() || engine.guide == null) return
        when {
            pkg == ownPackage -> return
            pkg in permissionPackages -> {
                permissionOpen = true
                hooks.onStopSpeaking()
                overlayVisible = false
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
                if (!awayFromTarget || !permissionOpen) {
                    awayFromTarget = true
                    permissionOpen = false
                    hooks.onStopSpeaking()
                    overlayVisible = false
                    if (engine.state == LessonState.EXPLAINING ||
                        engine.state == LessonState.WAITING_ACTION ||
                        engine.state == LessonState.CORRECTING
                    ) {
                        engine.pause()
                    }
                    hooks.onVisibility(false)
                }
            }
        }
    }

    fun onHostAppResumed() {
        if (stopped || engine.guide == null) return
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
        val view = buildSyntheticView()
        if (view != null) {
            val snap = engine.resolution?.targetRect?.let {
                StepResolutionSnapshot(it.left, it.top, it.right, it.bottom)
            }
            hooks.onRender(view, snap)
        }
        if (reevaluateNow) hooks.onRequestReevaluate(0L)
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
        if (stopped || awayFromTarget || permissionOpen) return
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
        pendingCoreSignal = CoreActionSignal(
            kind = kind, packageName = signal.packageName, windowId = signal.windowId,
            simpleClassName = signal.simpleClassName, label = signal.label,
            passwordField = signal.passwordField, centerX = signal.centerX, centerY = signal.centerY,
            eventTimeMs = signal.eventTimeMs, latencyMs = signal.latencyMs, targetRectMatched = matched
        )
        if (kind == CoreSignalKind.WINDOW_CHANGED || kind == CoreSignalKind.CONTENT_CHANGED) {
            hooks.onRequestReevaluate(150L)
        } else {
            hooks.onRequestReevaluate(80L)
        }
    }

    fun onPageSnapshot(snapshot: PageSnapshot, screen: ScreenRect) {
        currentScreen = screen
        if (stopped || awayFromTarget || permissionOpen) return
        val g = engine.guide ?: return
        if (engine.state == LessonState.SAFETY_STOPPED || engine.state == LessonState.REVIEW ||
            engine.state == LessonState.IDLE
        ) return
        if (snapshot.packageName in permissionPackages || snapshot.packageName == ownPackage) return
        val step = engine.currentStep ?: return
        if (step.beforeStepDiffers()) {
            beforeStepId = step.id
            beforeSnapshot = snapshot
        } else if (beforeStepId == null) {
            beforeStepId = step.id
            beforeSnapshot = snapshot
        }
        val resolution = PageStepMatcher.resolve(g.id, step, snapshot, screen)
        engine.onResolution(resolution)
        if (engine.state == LessonState.SAFETY_STOPPED) return
        if (engine.state == LessonState.EXPLAINING) return

        val obs = when (pendingCoreSignal?.kind) {
            CoreSignalKind.LONG_PRESS -> ObservedAction.LONG_CLICK
            CoreSignalKind.SCROLL -> ObservedAction.SCROLL
            else -> ObservedAction.CLICK
        }
        val evidence = if (pendingCoreSignal != null && pendingCoreSignal?.kind != CoreSignalKind.SHIELD_OUTSIDE_TOUCH) {
            StepActionEvidence(obs, snapshot.packageName, resolution.targetFound)
        } else null
        val evaluated = runCatching {
            StepOutcomeEvaluator.evaluate(step, beforeSnapshot ?: snapshot, snapshot, screen, evidence)
        }.getOrDefault(StepOutcome.WAITING)
        val sig = pendingCoreSignal
        pendingCoreSignal = null
        val outcome = if (evaluated == StepOutcome.COMPLETED || evaluated == StepOutcome.BLOCKED ||
            evaluated == StepOutcome.STOP_BEFORE_CONFIRM || sig != null
        ) evaluated else null
        val mode = step.action?.overlayTouchMode ?: OverlayTouchMode.SHIELD_OUTSIDE_HOLE
        val verdict = adjudicator.adjudicate(step, sig, resolution.targetRect, outcome, mode)
        val result = LessonVerdictBridge.apply(engine, verdict)
        if (result is LessonResult.ReviewReached) {
            beforeSnapshot = null
            beforeStepId = null
        }
    }

    private fun com.stuteam.secura.recognize.usageguide.model.UsageGuideStep.beforeStepDiffers() = id != beforeStepId

    fun goPrevious() {
        if (stopped || engine.state == LessonState.SAFETY_STOPPED) return
        pendingCoreSignal = null
        beforeSnapshot = null
        beforeStepId = null
        engine.goPrevious()
        if (speakEnabled && engine.state == LessonState.EXPLAINING) engine.beginWaiting()
        hooks.onRequestReevaluate(80L)
    }

    fun goNextManual() {
        if (stopped || engine.state == LessonState.SAFETY_STOPPED) return
        if (engine.state == LessonState.EXPLAINING) engine.beginWaiting()
        engine.confirmStepDone()
        if (speakEnabled && engine.state == LessonState.EXPLAINING) engine.beginWaiting()
        hooks.onRequestReevaluate(80L)
    }

    fun onConfigurationChanged(newScreen: ScreenRect) {
        currentScreen = newScreen
        if (stopped) return
        hooks.onRequestReevaluate(60L)
    }

    fun stop() {
        if (stopped) return
        stopped = true
        pendingCoreSignal = null
        beforeSnapshot = null
        beforeStepId = null
        hooks.onStopSpeaking()
        overlayVisible = false
        hooks.onVisibility(false)
        engine.exit()
        adjudicator.reset()
        hooks.onReleaseOverlay()
    }

    companion object {
        val DEFAULT_PERMISSION_PACKAGES: Set<String> = setOf(
            "com.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.permissioncontroller",
            "com.coloros.securitypermission",
            "com.oplus.securitypermission"
        )
    }
}

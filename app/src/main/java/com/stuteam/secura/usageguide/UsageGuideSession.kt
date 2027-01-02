package com.stuteam.secura.usageguide

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.stuteam.secura.MainActivity
import com.stuteam.secura.R
import com.stuteam.secura.guard.GuardController
import com.stuteam.secura.guide.GuideTouchRegions
import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.ColorOsTimeoutProfile
import com.stuteam.secura.recognize.usageguide.match.ColorOsWirelessProfile
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.OverlayTouchMode
import com.stuteam.secura.recognize.usageguide.model.PageCondition
import com.stuteam.secura.recognize.usageguide.model.SuccessCondition
import com.stuteam.secura.recognize.usageguide.model.ActionType
import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.SliderGuideStatus
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep
import com.stuteam.secura.recognize.usageguide.outcome.ObservedAction
import com.stuteam.secura.recognize.usageguide.outcome.StepActionEvidence
import com.stuteam.secura.recognize.usageguide.outcome.StepOutcomeEvaluator
import com.stuteam.secura.access.ActionSignalKind
import com.stuteam.secura.access.UserActionSignal
import com.stuteam.secura.flow.usageguide.LessonStepCompletionEvaluator
import com.stuteam.secura.flow.usageguide.VerdictAction

data class UsageStep(val hint: String, val keywords: List<String>)

/** 首批可直接跟练的步骤：关键字按真实界面文字找节点，找不到时保留短指令并允许手动下一步 */
object UsageGuideSteps {
    private val wxVideo = listOf(
        UsageStep("点底部通讯录", listOf("通讯录")),
        UsageStep("点搜索框找家人", listOf("搜索")),
        UsageStep("输入名字点开聊天", listOf("取消", "搜索")),
        UsageStep("点加号选视频通话", listOf("视频通话", "语音通话", "更多"))
    )
    private val wxVoice = listOf(
        UsageStep("点底部通讯录", listOf("通讯录")),
        UsageStep("点搜索框找家人", listOf("搜索")),
        UsageStep("点开家人的聊天框", listOf("取消", "搜索")),
        UsageStep("按住说话松开发送", listOf("按住 说话", "按住说话", "语音"))
    )
    private val phoneCall = listOf(
        UsageStep("点底部拨号或联系人", listOf("拨号", "电话", "联系人", "Phone")),
        UsageStep("点家人名字打电话", listOf("搜索", "拨号")),
        UsageStep("点绿色圆钮拨打", listOf("拨号", "呼叫"))
    )

    data class ContactClickRoute(
        val fromStepId: String,
        val matchLabels: List<String>,
        val toStepId: String
    )

    val contactClickRoutes: Map<String, List<ContactClickRoute>> = mapOf(
        "wx_location" to listOf(
            ContactClickRoute("choose_location_mode", listOf("共享实时位置"), "open_realtime_share"),
            ContactClickRoute("choose_location_mode", listOf("发送位置"), "confirm_send_location")
        ),
        "wx_add_friend" to listOf(
            ContactClickRoute("input_friend_number", listOf("扫一扫"), "scan_qr_code")
        ),
        "phone_call" to listOf(
            ContactClickRoute("open_dialpad", listOf("通话", "最近", "通话记录"), "recent_callback")
        )
    )

    val contactBranchEnds: Map<String, Set<String>> = mapOf(
        "wx_location" to setOf("confirm_send_location", "open_realtime_share"),
        "wx_add_friend" to setOf("scan_qr_code")
    )

    private val contactJsonIds = setOf(
        "wx_video_call", "wx_voice_message", "wx_voice_call", "wx_location", "phone_call",
        "wx_answer_call", "wx_add_friend", "wx_send_photo", "wx_forward_collect"
    )

    fun usesContactJson(guideId: String): Boolean = guideId in contactJsonIds

    fun usesSettingsGuide(guideId: String): Boolean = guideId == "sys_font_size" ||
        guideId == ColorOsTimeoutProfile.GUIDE_ID || ColorOsWirelessProfile.handles(guideId)

    fun hasSteps(guideId: String): Boolean =
        usesContactJson(guideId) || usesSettingsGuide(guideId) || stepsFor(guideId).isNotEmpty()

    fun stepsFor(guideId: String): List<UsageStep> = when (guideId) {
        "wx_video_call" -> wxVideo
        "wx_voice_message" -> wxVoice
        "phone_call" -> phoneCall
        else -> emptyList()
    }
}

/** 运行在无障碍服务里的实时跟练会话：挖洞高亮 + 单句短指令 + 上一步/下一步/退出 */
class UsageGuideSession(private val service: AccessibilityService) {

    private val windowManager =
        service.getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val density = service.resources.displayMetrics.density

    var isActive: Boolean = false
        private set

    private var steps: List<UsageStep> = emptyList()
    private var stepIndex = 0
    private var missTicks = 0
    private var lastAdvanceAt = 0L
    private var lastTarget: Rect? = null
    private var touchHoles: List<Rect> = emptyList()
    private var shieldActive = false

    private var canvasView: UsageGuideCanvasView? = null
    private val touchShields = mutableListOf<Pair<View, WindowManager.LayoutParams>>()
    private var settingsGuide: UsageGuide? = null
    private var contactGuide: UsageGuide? = null
    private var contactStepIndex = 0
    private var wechatSearchWindow = false
    private var wechatLauncher = false
    private var wechatActionStep: String? = null
    private var wechatConfirm = false
    private var lastContactAutoAt = 0L
    private var practiceLevel = 1
    private var stepShownAt = 0L
    private var wireless: WirelessPractice? = null
    private var fontScaleAtStart: Float? = null
    private var pendingFrame: PageSnapshot? = null
    private var confirmClickedAt: Long? = null
    private var barView: LinearLayout? = null
    private var instructionView: TextView? = null
    private var barLp: WindowManager.LayoutParams? = null
    private var nextButton: TextView? = null
    private var prevButton: TextView? = null
    private var riskOverlayView: View? = null
    private var lastRenderedHint = ""

    private val refreshDeadline = RefreshDeadline()

    private fun scheduleFrame(delay: Long) {
        if (!isActive) return
        val deadline = refreshDeadline.request(SystemClock.uptimeMillis(), delay) ?: return
        handler.removeCallbacks(tickRunnable)
        handler.postAtTime(tickRunnable, deadline)
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            refreshDeadline.clear()
            if (!isActive) return
            refreshFrame()
            scheduleFrame(TICK_MS)
        }
    }

    private var tabReader: com.stuteam.secura.capture.WechatTabReader? = null

    fun start(guideId: String, levelCode: Int = 1, allowTabOcr: Boolean = false) {
        if (!UsageGuideSteps.hasSteps(guideId)) return
        GuardController.exit()
        if (isActive || undo.active) release()
        practiceLevel = GuidePracticeLevel.fromCode(levelCode).code
        stepShownAt = SystemClock.uptimeMillis()
        lastContactAutoAt = stepShownAt
        val isWireless = ColorOsWirelessProfile.handles(guideId)
        settingsGuide = if (UsageGuideSteps.usesSettingsGuide(guideId)) {
            val path = "guides/setting/$guideId.json"
            val loaded = runCatching {
                service.assets.open(path).bufferedReader().use { UsageGuideLoader.load(path, it.readText()) }
            }.getOrNull()
            val guide = (loaded as? GuideLoadResult.Loaded)?.value
            if (guide == null || guide.id != guideId) {
                release()
                Toast.makeText(service, "这项引导暂不可用", Toast.LENGTH_SHORT).show()
                return
            }
            if (isWireless) guide else ColorOsTimeoutProfile.forStart(guide, screenTimeout())
        } else null
        wireless = if (isWireless) settingsGuide?.let(::WirelessPractice) else null
        contactGuide = if (UsageGuideSteps.usesContactJson(guideId)) {
            val path = "guides/contact/$guideId.json"
            val loaded = runCatching {
                service.assets.open(path).bufferedReader().use { UsageGuideLoader.load(path, it.readText()) }
            }.getOrNull()
            val guide = (loaded as? GuideLoadResult.Loaded)?.value
            if (guide == null || guide.id != guideId) {
                release()
                Toast.makeText(service, "这项引导暂不可用", Toast.LENGTH_SHORT).show()
                return
            }
            guide
        } else null
        if (android.os.Build.VERSION.SDK_INT >= 30 && allowTabOcr && contactGuide?.targetPackage == "com.tencent.mm") {
            tabReader = runCatching {
                com.stuteam.secura.capture.WechatTabReader(service) { if (isActive) refreshFrame() }
            }.getOrNull()
        }
        fontScaleAtStart = if (guideId == "sys_font_size") fontScale() else null
        pendingFrame = null
        confirmClickedAt = null
        steps = UsageGuideSteps.stepsFor(guideId)
        stepIndex = 0
        contactStepIndex = 0
        wechatLauncher = false
        wechatSearchWindow = false
        wechatActionStep = null
        wechatConfirm = false
        missTicks = 0
        lastAdvanceAt = 0L
        isActive = true
        ensureWindows()
        canvasView?.visibility = View.VISIBLE
        barView?.visibility = View.VISIBLE
        scheduleFrame(INITIAL_DELAY_MS)
    }

    private val completion = LessonStepCompletionEvaluator()
    private var visibleSettingsStep: UsageGuideStep? = null

    fun onActionSignal(signal: UserActionSignal) {
        val guide = settingsGuide ?: return
        if (!isActive || wireless != null || signal.eventTimeMs < stepShownAt) return
        val step = visibleSettingsStep ?: return
        val outside = signal.kind == ActionSignalKind.SHIELD_OUTSIDE_TOUCH
        if (!outside && signal.packageName != guide.targetPackage) return
        if (!outside && signal.kind != ActionSignalKind.CLICK && signal.kind != ActionSignalKind.LONG_PRESS) return
        val target = lastTarget?.let { ScreenRect(it.left, it.top, it.right, it.bottom) }
        // 点击只能触发复核，最终完成必须由下一帧系统状态确认。
        val verdict = completion.adjudicate(step, signal.forLesson(), target, null)
        if (verdict.action == VerdictAction.RISK_BLOCK) {
            release()
            Toast.makeText(service, verdict.message, Toast.LENGTH_SHORT).show()
        } else if (outside && verdict.action == VerdictAction.STAY_HINT) {
            Toast.makeText(service, verdict.message, Toast.LENGTH_SHORT).show()
        } else if (!outside) scheduleSoon()
    }

    fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!isActive) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg == service.packageName) return
        if (android.os.Build.VERSION.SDK_INT >= 30 &&
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED)) tabReader?.invalidate()
        val guide = settingsGuide
        if (guide != null) {
            if (pkg != guide.targetPackage) return
            if (wireless != null && event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                wireless?.onClick(event.source, event.eventTime)
            }
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && pendingFrame != null) {
                val source = event.source
                val hit = if (guide.id == ColorOsTimeoutProfile.GUIDE_ID) {
                    // 弹窗关闭后 source 可能已经失效，必须另有系统值变化和设置摘要两份证据。
                    val bounds = Rect()
                    source?.getBoundsInScreen(bounds)
                    val hole = lastTarget
                    hole != null && !bounds.isEmpty && bounds.height() <= dp(120) &&
                        hole.contains(bounds.centerX(), bounds.centerY())
                } else source?.viewIdResourceName == "com.android.settings:id/apply_change"
                if (hit) confirmClickedAt = SystemClock.uptimeMillis()
            }
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            ) scheduleSoon()
            return
        }
        contactGuide?.let { cg ->
            val allowed = cg.steps.flatMap { it.page.packages }.toSet()
            if (pkg !in allowed) return
            if (cg.id in WechatPractice.courses) {
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                    val step = cg.steps[contactStepIndex].id
                    if (step in setOf("pick_and_send_photo", "confirm_forward_send", "confirm_send_location")) {
                        val rect = Rect()
                        event.source?.getBoundsInScreen(rect)
                        if (!rect.isEmpty && lastTarget?.contains(rect.centerX(), rect.centerY()) == true)
                            wechatActionStep = step
                    }
                }
                if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                    val name = event.className?.toString()
                    if (name?.startsWith("com.tencent.mm.") == true) wechatLauncher = name == "com.tencent.mm.ui.LauncherUI"
                    if (cg.id in WechatPractice.searchCourses && name == "com.tencent.mm.plugin.fts.ui.FTSMainUI") {
                        wechatSearchWindow = true
                        contactStepIndex = 2
                        stepShownAt = SystemClock.uptimeMillis()
                    } else if (name?.startsWith("com.tencent.mm.") == true) {
                        if (wechatSearchWindow && name == "com.tencent.mm.ui.LauncherUI") contactStepIndex = 0
                        wechatSearchWindow = false
                    }
                }
                // 点击只触发复核，不能把打开面板算成已经拨号。
                scheduleSoon()
                return
            }
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                val curStep = cg.steps.getOrNull(contactStepIndex)
                val routes = UsageGuideSteps.contactClickRoutes[cg.id].orEmpty()
                    .filter { it.fromStepId == curStep?.id }
                if (routes.isNotEmpty()) {
                    fun nrm(s: String) = s.replace(Regex("\\s+"), "")
                    val labels = mutableListOf<String>()
                    event.text?.forEach { if (!it.isNullOrBlank()) labels.add(nrm(it.toString())) }
                    event.source?.text?.toString()?.let { if (it.isNotBlank()) labels.add(nrm(it)) }
                    event.source?.contentDescription?.toString()?.let { if (it.isNotBlank()) labels.add(nrm(it)) }
                    for (route in routes) {
                        if (route.matchLabels.any { m -> labels.any { lbl -> lbl == nrm(m) } }) {
                            val dest = cg.steps.indexOfFirst { it.id == route.toStepId }
                            if (dest >= 0) {
                                contactStepIndex = dest
                                stepShownAt = android.os.SystemClock.uptimeMillis()
                                lastAdvanceAt = android.os.SystemClock.uptimeMillis()
                                nextButton?.text = if (dest >= cg.steps.lastIndex ||
                                    cg.steps[dest].id in UsageGuideSteps.contactBranchEnds[cg.id].orEmpty()
                                ) "完成" else "下一步"
                                scheduleFrame(350L)
                                return
                            }
                        }
                    }
                }
                val clicked = Rect()
                event.source?.getBoundsInScreen(clicked)
                val target = lastTarget
                if (!clicked.isEmpty && target != null &&
                    target.contains(clicked.centerX(), clicked.centerY())
                ) {
                    advanceNext()
                    return
                }
            }
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
            ) scheduleSoon()
            return
        }
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val clicked = Rect()
            event.source?.let { node ->
                node.getBoundsInScreen(clicked)
            }
            val target = lastTarget
            if (!clicked.isEmpty && target != null) {
                val expanded = Rect(
                    target.left - dp(20), target.top - dp(20),
                    target.right + dp(20), target.bottom + dp(20)
                )
                if (Rect.intersects(expanded, clicked)) {
                    advanceNext()
                    return
                }
            }
        }
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            scheduleSoon()
        }
    }

    private val undo = ExitUndo(service)

    private fun exitWithUndo() {
        val allowed = settingsGuide?.let { setOf(it.targetPackage) }
            ?: contactGuide?.steps?.flatMap { it.page.packages }?.toSet()
            ?: return release()
        if (riskOverlayView?.visibility == View.VISIBLE) return release()
        isActive = false
        refreshDeadline.clear()
        handler.removeCallbacksAndMessages(null)
        removeWindows()
        pendingFrame = null
        confirmClickedAt = null
        visibleSettingsStep = null
        wireless = null
        completion.reset()
        undo.offer(allowed, resume = {
            wireless = settingsGuide?.takeIf { ColorOsWirelessProfile.handles(it.id) }?.let(::WirelessPractice)
            stepShownAt = SystemClock.uptimeMillis()
            lastContactAutoAt = stepShownAt
            isActive = true
            ensureWindows()
            scheduleFrame(0L)
        }, end = ::release)
    }

    fun release() {
        if (android.os.Build.VERSION.SDK_INT >= 30) tabReader?.close()
        tabReader = null
        undo.clear()
        completion.reset()
        visibleSettingsStep = null
        isActive = false
        refreshDeadline.clear()
        handler.removeCallbacksAndMessages(null)
        removeWindows()
        pendingFrame = null
        confirmClickedAt = null
        settingsGuide = null
        contactGuide = null
        practiceLevel = 1
        wireless = null
    }

    private fun scheduleSoon() {
        scheduleFrame(420L)
    }

    private fun advanceNext() {
        if (settingsGuide != null) {
            refreshFrame()
            return
        }
        if (contactGuide != null) {
            if (contactGuide?.id in WechatPractice.courses) {
                if (!wechatConfirm) return
                // 确认按钮出现后用户可能切换了页面，先核对当前帧。
                refreshFrame()
                if (isActive && wechatConfirm) finishGuide()
                return
            }
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastAdvanceAt < 650L) return
            lastAdvanceAt = now
            val lastIndex = contactGuide?.steps?.lastIndex ?: 0
            val curId = contactGuide?.steps?.getOrNull(contactStepIndex)?.id
            val branchEnds = UsageGuideSteps.contactBranchEnds[contactGuide?.id].orEmpty()
            if (contactStepIndex >= lastIndex || curId in branchEnds) {
                finishGuide()
                return
            }
            contactStepIndex++
            stepShownAt = android.os.SystemClock.uptimeMillis()
            missTicks = 0
            nextButton?.text = if (contactStepIndex >= lastIndex) "完成" else "下一步"
            scheduleFrame(350L)
            return
        }
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastAdvanceAt < 650L) return
        lastAdvanceAt = now
        if (stepIndex >= steps.lastIndex) {
            finishGuide()
            return
        }
        stepIndex++
        missTicks = 0
        nextButton?.text = if (stepIndex >= steps.lastIndex) "完成" else "下一步"
        scheduleFrame(350L)
    }

    private fun advancePrev() {
        if (settingsGuide != null) {
            if (service.rootInActiveWindow?.packageName?.toString() == settingsGuide?.targetPackage) {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            }
            return
        }
        if (contactGuide != null) {
            val cg = contactGuide!!
            wechatActionStep = null
            wechatConfirm = false
            val curId = cg.steps.getOrNull(contactStepIndex)?.id
            val routeBack = UsageGuideSteps.contactClickRoutes[cg.id].orEmpty()
                .firstOrNull { it.toStepId == curId }
            val hubIndex = if (routeBack != null) cg.steps.indexOfFirst { it.id == routeBack.fromStepId } else -1
            if (hubIndex >= 0) {
                contactStepIndex = hubIndex
            } else if (contactStepIndex > 0) {
                contactStepIndex--
            } else {
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                return
            }
            stepShownAt = android.os.SystemClock.uptimeMillis()
            nextButton?.text = "下一步"
            missTicks = 0
            scheduleFrame(120L)
            return
        }
        if (stepIndex <= 0) return
        stepIndex--
        missTicks = 0
        nextButton?.text = "下一步"
        scheduleFrame(120L)
    }

    private fun finishGuide(keepForeground: Boolean = false) {
        val finishedId = settingsGuide?.id ?: contactGuide?.id
        if (finishedId != null) {
            LearningLocalStore.progressStore(service).recordCompletion(
                finishedId, GuidePracticeLevelStore.load(service, finishedId).code
            )
        }
        release()
        if (keepForeground) return
        val home = Intent(service, MainActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        )
        service.startActivity(home)
        Toast.makeText(service, "这次练习完成", Toast.LENGTH_SHORT).show()
    }

    private fun refreshFrame() {
        val root = service.rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        // 回到安引自己的页面时先藏起教学层，切回目标 App 自动恢复
        if (pkg == service.packageName) {
            if (wireless != null) {
                release()
                return
            }
            pendingFrame = null
            confirmClickedAt = null
            riskOverlayView?.visibility = View.GONE
            canvasView?.visibility = View.GONE
            barView?.visibility = View.GONE
            clearInteraction()
            return
        }
        canvasView?.visibility = View.VISIBLE
        barView?.visibility = View.VISIBLE

        val guide = settingsGuide
        if (guide != null) {
            refreshSettingsGuide(guide, root, pkg)
            return
        }
        contactGuide?.let {
            refreshContactGuide(it, root, pkg)
            return
        }

        val step = steps.getOrNull(stepIndex) ?: return
        val target = findTarget(root, step.keywords)
        if (target == null && stepIndex < steps.lastIndex) {
            val nextVisible = findTarget(root, steps[stepIndex + 1].keywords)
            missTicks = if (nextVisible != null) missTicks + 1 else 0
            if (missTicks >= 2) {
                advanceNext()
                return
            }
        } else {
            missTicks = 0
        }

        renderStep(target, step.hint, target != null)
    }

    private fun renderStep(
        target: Rect?, hint: String, shield: Boolean, extra: Rect? = null, preview: Rect? = null,
        gesture: GestureSpec? = null
    ) {
        lastRenderedHint = hint
        lastTarget = target
        touchHoles = listOfNotNull(target, extra)
        shieldActive = shield && touchHoles.isNotEmpty()
        val chosenBarTop = positionBar(target)
        val barH = if ((barView?.height ?: 0) > 0) barView!!.height else dp(60)
        val instruction = instructionView
        if (instruction != null && instruction.text.toString() != hint) instruction.text = hint
        canvasView?.setStep(touchHoles, if (instruction == null) hint else "", chosenBarTop, chosenBarTop + barH, preview, instruction != null, shieldActive)
        canvasView?.setGesture(gesture)
        updateTouchShields(touchHoles, shieldActive)
    }

    private fun ensureWindows() {
        if (canvasView == null) {
            val overlay = UsageGuideCanvasView(service)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            )
            if (android.os.Build.VERSION.SDK_INT >= 30) lp.setFitInsetsTypes(0)
            if (android.os.Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            windowManager.addView(overlay, lp)
            canvasView = overlay
            overlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (isActive && canvasView === overlay && overlay.visibility == View.VISIBLE)
                    updateTouchShields(touchHoles, shieldActive)
            }
        }
        ensureTouchShields()
        if (barView == null) {
            val bar = LinearLayout(service).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = ContextCompat.getDrawable(service, R.drawable.bg_guide_card)
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }
            if (settingsGuide != null) {
                bar.setPadding(dp(12), dp(4), dp(4), dp(4))
                bar.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(Color.parseColor("#174D36"))
                    cornerRadius = dp(16).toFloat()
                }
                val instruction = TextView(service).apply {
                    setTextColor(Color.WHITE)
                    textSize = 20f
                    gravity = Gravity.CENTER_VERTICAL
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
                }
                instructionView = instruction
                bar.addView(instruction, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                val back = makeBarButton("返回", false, minWidthDp = 54) { advancePrev() }
                bar.addView(back, barButtonLp())
                val exit = makeBarButton("退出", false, minWidthDp = 54) { exitWithUndo() }
                bar.addView(exit, barButtonLp())
            } else {
                prevButton = makeBarButton("上一步", false, minWidthDp = 60, textSizeSp = 16f) { advancePrev() }.also { bar.addView(it, barButtonLp()) }
                nextButton = makeBarButton("下一步", true, minWidthDp = 60, textSizeSp = 16f) { advanceNext() }.also {
                    if (contactGuide?.id in WechatPractice.courses) it.visibility = View.GONE
                    bar.addView(it, barButtonLp())
                }
                bar.addView(makeBarButton("再说一遍", false, minWidthDp = 70, textSizeSp = 15f) { repeatCurrentHint() }, barButtonLp())
                bar.addView(makeBarButton("退出", false, minWidthDp = 56, textSizeSp = 16f) { exitWithUndo() }, barButtonLp())
            }
            val lp = WindowManager.LayoutParams(
                if (settingsGuide != null) service.resources.displayMetrics.widthPixels - dp(16)
                else WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.LEFT
            if (settingsGuide != null) {
                lp.x = dp(8)
                lp.y = statusBarHeight() + dp(4)
            }
            windowManager.addView(bar, lp)
            barView = bar
            barLp = lp
        }
    }

    private fun makeBarButton(
        label: String, primary: Boolean, minWidthDp: Int = 76, textSizeSp: Float = 17f, onClick: () -> Unit
    ): TextView =
        TextView(service).apply {
            text = label
            textSize = textSizeSp
            maxLines = 1
            gravity = Gravity.CENTER
            minWidth = dp(minWidthDp)
            minHeight = dp(50)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(
                ContextCompat.getColor(
                    service,
                    if (primary) R.color.text_on_brand else R.color.brand_deep
                )
            )
            background = ContextCompat.getDrawable(
                service,
                if (primary) R.drawable.btn_primary else R.drawable.btn_secondary
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun barButtonLp(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(dp(2), 0, dp(2), 0)
        return lp
    }

    private fun positionBar(target: Rect?): Int {
        val bar = barView ?: return (service.resources.displayMetrics.heightPixels - dp(170)).coerceAtLeast(dp(60))
        val lp = barLp ?: return (service.resources.displayMetrics.heightPixels - dp(170)).coerceAtLeast(dp(60))
        val screenW = service.resources.displayMetrics.widthPixels
        val screenH = service.resources.displayMetrics.heightPixels
        if (settingsGuide != null) {
            val newWidth = (screenW - dp(16)).coerceAtLeast(1)
            val preferred = statusBarHeight() + dp(4)
            val barHeight = bar.height.takeIf { it > 0 } ?: dp(64)
            val top = if (target != null && target.top < preferred + barHeight + dp(12) &&
                target.bottom < screenH - barHeight - dp(64)
            ) screenH - barHeight - dp(48) else preferred
            if (lp.x != dp(8) || lp.y != top || lp.width != newWidth) {
                lp.x = dp(8)
                lp.y = top
                lp.width = newWidth
                windowManager.updateViewLayout(bar, lp)
            }
            return top
        }
        val estimateW = if (bar.width > 0) bar.width else dp(280)
        val estimateH = if (bar.height > 0) bar.height else dp(60)
        val x = ((screenW - estimateW) / 2).coerceAtLeast(dp(8))
        val bottomY = (screenH - estimateH - dp(110)).coerceAtLeast(dp(60))
        val topY = (statusBarHeight() + dp(14))
        val chosenY = if (
            target != null && overlapsVertically(target, bottomY, bottomY + estimateH, estimateW, screenW)
        ) {
            topY
        } else {
            bottomY
        }
        if (lp.x != x || lp.y != chosenY) {
            lp.x = x
            lp.y = chosenY
            runCatching { windowManager.updateViewLayout(bar, lp) }
        }
        return chosenY
    }

    private fun overlapsVertically(
        target: Rect,
        barTop: Int,
        barBottom: Int,
        barW: Int,
        screenW: Int
    ): Boolean {
        val barLeft = ((screenW - barW) / 2 - dp(16)).coerceAtLeast(0)
        val barRight = barLeft + barW + dp(32)
        val expanded = Rect(
            target.left - dp(20), target.top - dp(20),
            target.right + dp(20), target.bottom + dp(20)
        )
        return Rect.intersects(expanded, Rect(barLeft, barTop, barRight, barBottom))
    }

    private fun clearWechatAction() {
        wechatActionStep = null
        wechatConfirm = false
        if (contactGuide?.id in WechatPractice.courses) nextButton?.visibility = View.GONE
    }

    private fun clearInteraction() {
        clearWechatAction()
        lastTarget = null
        touchHoles = emptyList()
        shieldActive = false
        updateTouchShields(emptyList(), false)
    }

    private fun removeWindows() {
        clearInteraction()
        touchShields.forEach { (view, _) -> runCatching { windowManager.removeView(view) } }
        touchShields.clear()
        canvasView?.let { runCatching { windowManager.removeView(it) } }
        barView?.let { runCatching { windowManager.removeView(it) } }
        canvasView = null
        barView = null
        instructionView = null
        barLp = null
        riskOverlayView?.let { runCatching { windowManager.removeView(it) } }
        riskOverlayView = null
        lastRenderedHint = ""
        nextButton = null
        prevButton = null
    }

    private fun ensureTouchShields() {
        if (touchShields.isNotEmpty()) return
        repeat(12) {
            val blocker = View(service).apply {
                isClickable = true
                visibility = View.GONE
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setOnTouchListener { _, ev ->
                    if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                        onShieldTouchSignal?.invoke(ev.rawX.toInt(), ev.rawY.toInt(), android.os.SystemClock.uptimeMillis())
                    }
                    true
                }
            }
            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            val params = WindowManager.LayoutParams(
                1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.LEFT
                if (android.os.Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                if (android.os.Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
            }
            windowManager.addView(blocker, params)
            touchShields.add(blocker to params)
        }
    }

    private fun updateTouchShields(targets: List<Rect>, enabled: Boolean) {
        val canvas = canvasView ?: return
        val location = IntArray(2)
        canvas.getLocationOnScreen(location)
        val area = Rect(location[0], location[1], location[0] + canvas.width, location[1] + canvas.height)
        // 整行选项紧邻，视觉描边不能把隔壁一行也变成可点击区。
        val regions = targets.fold(listOf(area)) { pieces, hole ->
            pieces.flatMap { GuideTouchRegions.split(it, hole) }.filterNot { it.isEmpty }
        }
        touchShields.forEachIndexed { i, (view, bounds) ->
            val region = regions.getOrNull(i)
            if (!enabled || region == null || region.isEmpty) {
                view.visibility = View.GONE
            } else {
                if (bounds.x != region.left || bounds.y != region.top ||
                    bounds.width != region.width() || bounds.height != region.height()
                ) {
                    bounds.x = region.left
                    bounds.y = region.top
                    bounds.width = region.width()
                    bounds.height = region.height()
                    windowManager.updateViewLayout(view, bounds)
                }
                view.visibility = View.VISIBLE
            }
        }
    }

    private fun fontScale(): Float =
        Settings.System.getFloat(service.contentResolver, Settings.System.FONT_SCALE, service.resources.configuration.fontScale)

    private fun screenTimeout(): Long? =
        Settings.System.getLong(service.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, -1L).takeIf { it > 0 }

    private fun refreshSettingsGuide(guide: UsageGuide, root: AccessibilityNodeInfo?, pkg: String) {
        visibleSettingsStep = null
        // 设置应用字号时可能短暂没有活动窗口，不丢掉点击前的快照。
        if (root == null || pkg.isEmpty()) {
            renderStep(null, "正在确认设置", false)
            return
        }
        val metrics = service.resources.displayMetrics
        val screen = ScreenRect(0, 0, metrics.widthPixels, metrics.heightPixels)
        wireless?.let { lesson ->
            val prompt = lesson.inspect(root, screen)
            when {
                prompt == null -> {
                    release()
                    Toast.makeText(service, "引导已停，请自行确认", Toast.LENGTH_SHORT).show()
                }
                prompt.done -> finishGuide()
                else -> renderStep(prompt.bounds, prompt.hint, prompt.bounds != null)
            }
            return
        }
        if (pkg != SETTINGS_PACKAGE) {
            pendingFrame = null
            confirmClickedAt = null
            renderStep(null, "请回到手机设置", false)
            return
        }
        val nodes = mutableListOf<PageNode>()
        var scrollArea: Rect? = null
        val timeout = guide.id == ColorOsTimeoutProfile.GUIDE_ID
        val entryRows = mutableMapOf<ScreenRect, Rect>()
        var passwordVisible = false
        var remaining = 500
        fun collect(node: AccessibilityNodeInfo, parentId: String = "", depth: Int = 0, clickableRow: Rect? = null) {
            if (remaining-- <= 0 || depth > 35 || node.packageName?.toString() != SETTINGS_PACKAGE) return
            if (node.isPassword) {
                if (node.isVisibleToUser) passwordVisible = true
                return
            }
            if (node.isEditable) return
            val id = node.viewIdResourceName.orEmpty()
            val rect = Rect()
            node.getBoundsInScreen(rect)
            val row = if (node.isClickable && rect.width() >= dp(160) && rect.height() in dp(32)..dp(120)) rect
                else clickableRow
            if (node.isVisibleToUser && !rect.isEmpty) {
                if (node.isScrollable && rect.width() > dp(180) && rect.height() > dp(180) &&
                    (scrollArea?.height() ?: 0) < rect.height()
                ) scrollArea = Rect(rect)
                val bounds = ScreenRect(rect.left, rect.top, rect.right, rect.bottom)
                if (row != null && row.contains(rect)) entryRows[bounds] = row
                val range = node.rangeInfo
                nodes.add(PageNode(
                    node.text?.toString().orEmpty(), node.contentDescription?.toString().orEmpty(),
                    node.isClickable, bounds,
                    resourceId = id, parentResourceId = parentId, className = node.className?.toString().orEmpty(),
                    packageName = pkg, enabled = node.isEnabled, rangeMin = range?.min?.toDouble(),
                    rangeMax = range?.max?.toDouble(), rangeCurrent = range?.current?.toDouble(),
                    checkable = node.isCheckable, checked = node.isChecked, selected = node.isSelected
                ))
            }
            for (i in 0 until node.childCount) {
                if (remaining <= 0) break
                node.getChild(i)?.let { collect(it, id, depth + 1, row) }
            }
        }
        collect(root)
        if (passwordVisible) {
            release()
            Toast.makeText(service, "已停止引导，请自己处理密码", Toast.LENGTH_SHORT).show()
            return
        }
        val current = PageSnapshot(
            pkg, nodes, systemFontScale = if (timeout) null else fontScale(),
            screenTimeoutMs = if (timeout) screenTimeout() else null
        )
        val before = pendingFrame
        val clickedAt = confirmClickedAt
        if (before != null) {
            val evidence = clickedAt?.let { StepActionEvidence(ObservedAction.CLICK, pkg, true) }
            val last = guide.steps.last()
            val outcome = StepOutcomeEvaluator.evaluate(last, before, current, screen, evidence, fontScaleAtStart)
            val verdict = completion.adjudicate(last, null, null, outcome)
            if (verdict.action == VerdictAction.RISK_BLOCK) {
                release()
                Toast.makeText(service, verdict.message, Toast.LENGTH_SHORT).show()
                return
            }
            if (verdict.action == VerdictAction.ADVANCE) {
                finishGuide()
                return
            }
            if (clickedAt != null && SystemClock.uptimeMillis() - clickedAt < 2500L) return
            confirmClickedAt = null
        }

        if (nodes.isEmpty()) {
            renderStep(null, "正在确认设置", false)
            return
        }
        val result = PageStepMatcher.resolveEntry(guide, current, screen)
        val step = guide.steps.firstOrNull { it.id == result?.stepId }
        if (result?.blocked == true) {
            renderStep(null, result.blockReason ?: "请先退出风险页面", true)
            return
        }
        visibleSettingsStep = step
        if (result?.sliderStatus == SliderGuideStatus.ALREADY_AT_TARGET) {
            finishGuide()
            return
        }
        val target = result?.targetRect
        val rect = target?.let {
            val row = if (timeout || step?.id == "open_font_size") entryRows[it] else null
            row?.let(::Rect) ?: Rect(it.left, it.top, it.right, it.bottom)
        }
        if (timeout) {
            val choosing = step?.id == "choose_timeout"
            val needsScroll = rect == null && !choosing && nodes.any { it.text == "显示与亮度" }
            pendingFrame = when {
                choosing && rect != null -> pendingFrame ?: current
                else -> null
            }
            val hint = when {
                rect != null && step != null -> step.hintShort
                needsScroll && scrollArea != null -> "向上滑找自动息屏"
                choosing -> "未找到时长，请返回"
                else -> "请打开显示与亮度"
            }
            renderStep(rect ?: scrollArea.takeIf { needsScroll }, hint, true)
            return
        }
        val apply = step?.id == "increase_font_size" && result?.actionType == ActionType.TAP && rect != null
        val slider = if (apply && step != null) {
            // 解析同一个字号目标，同时保留独立的「应用」触摸开口。
            val sliderPage = current.copy(nodes = nodes.filterNot {
                it.resourceId == "com.android.settings:id/apply_change"
            })
            PageStepMatcher.resolve(guide.id, step, sliderPage, screen).targetRect?.let {
                Rect(it.left, it.top, it.right, it.bottom)
            }
        } else if (step?.id == "increase_font_size" && result?.actionType == ActionType.DRAG) rect else null

        if (slider != null) {
            val track = Rect(slider)
            for (id in listOf("title_font_size", "current_font_value")) {
                val label = nodes.singleOrNull { it.resourceId == "com.android.settings:id/$id" }?.bounds
                    ?: continue
                if (label.bottom <= track.top && track.top - label.bottom <= dp(48) &&
                    label.left < track.right && label.right > track.left
                ) slider.union(label.left, label.top, label.right, label.bottom)
            }
        }
        pendingFrame = if (apply) pendingFrame ?: current else null
        val scroll = rect == null && step?.id == "open_font_size"
        renderStep(
            if (scroll) scrollArea else slider ?: rect,
            when {
                scroll -> "在框内上滑找字体入口"
                apply -> "选好后点应用"
                else -> result?.actionHint ?: step?.hintShort ?: "请打开显示与亮度"
            },
            true,
            extra = if (apply && slider != null) rect else null,
            preview = if (step?.id == "increase_font_size") {
                nodes.singleOrNull { it.resourceId == "com.android.settings:id/preview_pager" }?.bounds?.let {
                    Rect(it.left, it.top, it.right, it.bottom)
                }
            } else null
        )
    }

    private fun refreshContactGuide(guide: UsageGuide, root: AccessibilityNodeInfo?, pkg: String) {
        if (root == null) {
            clearWechatAction()
            setRiskOverlay(null)
            renderStep(null, "正在识别当前页面", false)
            return
        }
        val allowed = guide.steps.flatMap { it.page.packages }.toSet() + guide.targetPackage
        if (pkg !in allowed) {
            clearWechatAction()
            setRiskOverlay(null)
            renderStep(null, "请回到刚才的应用", false)
            return
        }
        if (guide.id in WechatPractice.courses) {
            wechatConfirm = false
            nextButton?.visibility = View.GONE
            if (wechatSearchWindow) {
                clearWechatAction()
                setRiskOverlay(null)
                renderStep(null, "请自己搜索并选择家人", false)
                return
            }
        }
        val nodes = mutableListOf<PageNode>()
        var passwordVisible = false
        fun collect(node: AccessibilityNodeInfo?) {
            if (node == null || nodes.size >= 600) return
            if (node.packageName?.toString() == service.packageName) return
            if (node.isPassword) {
                passwordVisible = true
                return
            }
            val wechat = guide.id in WechatPractice.courses
            val text = if (!wechat) node.text?.toString().orEmpty() else if (node.isEditable) "" else WechatPractice.label(node.text)
            val desc = if (!wechat) node.contentDescription?.toString().orEmpty() else if (node.isEditable) "" else WechatPractice.label(node.contentDescription)
            if (node.isVisibleToUser && (text.isNotBlank() || desc.isNotBlank() || node.className != null)) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (r.width() > 0 && r.height() > 0) {
                    nodes.add(
                        PageNode(
                            text = text,
                            desc = desc,
                            clickable = node.isClickable,
                            bounds = ScreenRect(r.left, r.top, r.right, r.bottom),
                            resourceId = node.viewIdResourceName.orEmpty(),
                            parentResourceId = "",
                            className = node.className?.toString().orEmpty(),
                            packageName = node.packageName?.toString() ?: pkg,
                            enabled = node.isEnabled,
                            checkable = node.isCheckable,
                            checked = node.isChecked,
                            selected = node.isSelected,
                            scrollable = node.isScrollable,
                            rangeMin = null,
                            rangeMax = null,
                            rangeCurrent = null
                        )
                    )
                }
            }
            for (i in 0 until node.childCount) collect(node.getChild(i))
        }
        collect(root)
        if (passwordVisible) {
            release()
            Toast.makeText(service, "密码请自己输入，跟练已退出", Toast.LENGTH_LONG).show()
            return
        }
        val screenW = service.resources.displayMetrics.widthPixels
        val screenH = if (android.os.Build.VERSION.SDK_INT >= 30 && pkg == "com.tencent.mm")
            windowManager.currentWindowMetrics.bounds.height() else service.resources.displayMetrics.heightPixels
        val screen = ScreenRect(0, 0, screenW, screenH)
        var step = guide.steps[contactStepIndex.coerceIn(0, guide.steps.lastIndex)]
        val wechat = guide.id in WechatPractice.courses
        val needsTabOcr = pkg == "com.tencent.mm" && (!wechat || wechatLauncher) &&
            nodes.none { it.text.isNotBlank() || it.desc.isNotBlank() }
        if (needsTabOcr) {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val tabStep = if (wechat && step.id == "open_search") "open_contacts" else step.id
                nodes.addAll(tabReader?.read(tabStep, screenW, screenH, guide.id in WechatPractice.searchCourses).orEmpty())
            }
            if (guide.id in WechatPractice.searchCourses && step.id in setOf("open_contacts", "open_search") &&
                nodes.any { it.text == "通讯录" && it.selected }) {
                contactStepIndex = 1
                val icon = nodes.singleOrNull { it.desc == "搜索" }?.bounds
                setRiskOverlay(null)
                renderStep(icon?.let { Rect(it.left, it.top, it.right, it.bottom) },
                    if (icon == null) "已到通讯录，找上方搜索" else "点放大镜搜索", icon != null)
                return
            }
            if (step.id == "open_contacts" && nodes.any { it.selected && it.text == "通讯录" }) {
                setRiskOverlay(null)
                val next = guide.steps.getOrNull(contactStepIndex + 1)
                renderStep(null, next?.hintShort ?: "已到通讯录", false)
                return
            }
            if (wechat && step.id == "pick_contact") {
                setRiskOverlay(null)
                renderStep(null, "请自己搜索并选择家人", false)
                return
            }
            if (nodes.none { it.text.isNotBlank() }) {
                setRiskOverlay(null)
                renderStep(null, "暂时看不清，请回微信首页", false)
                return
            }
        }
        val snapshot = PageSnapshot(pkg, nodes)
        if (wechat) {
            if (step.id == "hold_to_talk" && nodes.any { it.text == "松开发送" || it.desc == "松开发送" })
                wechatActionStep = step.id
            val cancelled = setOf("松开取消","取消发送","说话时间太短","发送失败")
            if (nodes.any { it.text in cancelled || it.desc in cancelled })
                wechatActionStep = null
            val frame = WechatPractice.resolve(guide, contactStepIndex, snapshot, screen, wechatActionStep == step.id)
            setRiskOverlay(frame.risk)
            if (frame.risk != null) return
            if (frame.done) return finishGuide(keepForeground = true)
            if (contactStepIndex != frame.step) {
                stepShownAt = SystemClock.uptimeMillis()
                wechatActionStep = null
            }
            wechatConfirm = frame.confirm
            if (frame.confirm) {
                nextButton?.text = "已发送"
                nextButton?.visibility = View.VISIBLE
            }
            contactStepIndex = frame.step
            val current = guide.steps[frame.step]
            val target = frame.target?.let { Rect(it.left, it.top, it.right, it.bottom) }
            val hint = frame.hint ?: if (practiceLevel == 1) current.hintFull else current.hintShort
            val shield = target != null && current.action?.overlayTouchMode?.name == "SHIELD_OUTSIDE_HOLE"
            renderStep(target, hint, shield)
            return
        }
        val matcher = PageStepMatcher
        var result = matcher.resolve(guide.id, step, snapshot, screen)
        val now = android.os.SystemClock.uptimeMillis()
        val succ = step.success
        if (step.action?.type == ActionType.INPUT_SELF &&
            succ is SuccessCondition.PageMatch &&
            now - lastContactAutoAt >= 800L &&
            pageConditionMet(succ.page, pkg, nodes)
        ) {
            if (contactStepIndex >= guide.steps.lastIndex ||
                step.id in UsageGuideSteps.contactBranchEnds[guide.id].orEmpty()
            ) {
                finishGuide()
                return
            }
            contactStepIndex++
            lastContactAutoAt = now
            stepShownAt = now
            step = guide.steps[contactStepIndex]
            result = matcher.resolve(guide.id, step, snapshot, screen)
        } else if (!result.pageMatched && now - lastContactAutoAt >= 800L) {
            val matching = guide.steps.indices.filter {
                it != contactStepIndex && matcher.resolve(guide.id, guide.steps[it], snapshot, screen).pageMatched
            }
            if (matching.size == 1) {
                contactStepIndex = matching.first()
                stepShownAt = now
                lastContactAutoAt = now
                step = guide.steps[contactStepIndex]
                result = matcher.resolve(guide.id, step, snapshot, screen)
            }
        }
        val isTerminal = contactStepIndex >= guide.steps.lastIndex ||
            step.id in UsageGuideSteps.contactBranchEnds[guide.id].orEmpty()
        nextButton?.text = if (isTerminal) "完成" else "下一步"
        if (result.blocked) {
            setRiskOverlay(result.blockReason ?: "请退出当前弹窗")
            return
        }
        setRiskOverlay(null)
        val overlayMode = GuideOverlayMode.decide(false, step.action?.overlayTouchMode?.name)
        val targetRect = result.targetRect?.let { Rect(it.left, it.top, it.right, it.bottom) }
        val shield = targetRect != null && (overlayMode == GuideOverlayMode.SHIELD_HOLE ||
            step.id == "open_dialpad" || step.id == "tap_forward_menu")
        val hint = if (practiceLevel == 1) step.hintFull else step.hintShort
        // 避免手势动画盖住下一帧要识别的文字。
        renderStep(targetRect, hint, shield, gesture = if (needsTabOcr) null else buildGesture(step, result, targetRect))
    }

    private fun buildGesture(
        step: UsageGuideStep,
        result: com.stuteam.secura.recognize.usageguide.model.StepResolution,
        target: Rect?
    ): GestureSpec? {
        if (target == null) return null
        val action = step.action ?: return null
        val cx = target.exactCenterX()
        val cy = target.exactCenterY()
        return when (action.type) {
            ActionType.TAP -> GestureSpec(DemoGestureType.TAP, GPoint(cx, cy), GPoint(cx, cy))
            ActionType.LONG_PRESS -> GestureSpec(DemoGestureType.LONG_PRESS, GPoint(cx, cy), GPoint(cx, cy), action.holdMs ?: 800L)
            ActionType.DRAG -> {
                val start = result.actionPoint?.let { GPoint(it.x.toFloat(), it.y.toFloat()) } ?: GPoint(cx, target.bottom - target.height() * 0.2f)
                val end = result.dragEndPoint?.let { GPoint(it.x.toFloat(), it.y.toFloat()) } ?: GPoint(cx, target.top + target.height() * 0.2f)
                GestureSpec(DemoGestureType.DRAG, start, end)
            }
            ActionType.SWIPE -> {
                val (s, e) = GestureGeometry.scrollEndpoints(GRect(target.left.toFloat(), target.top.toFloat(), target.right.toFloat(), target.bottom.toFloat()), service.resources.displayMetrics.heightPixels.toFloat())
                GestureSpec(DemoGestureType.SCROLL, s, e)
            }
            else -> null
        }
    }

    private fun pageConditionMet(cond: PageCondition, pkg: String, nodes: List<PageNode>): Boolean {
        if (pkg !in cond.packages) return false
        fun norm(s: String) = s.replace(Regex("\\s+"), "").lowercase()
        val relevant = nodes.filter { it.packageName in cond.packages }
        val labels = relevant.flatMap { listOf(norm(it.text), norm(it.desc)) }.filter { it.isNotEmpty() }
        if (!cond.allTexts.all { want -> labels.any { it.contains(norm(want)) } }) return false
        if (cond.anyTexts.isNotEmpty() && cond.anyTexts.none { want -> labels.any { it.contains(norm(want)) } }) return false
        if (cond.forbiddenTexts.any { bad -> labels.any { it.contains(norm(bad)) } }) return false
        if (!cond.requiredTargets.all { selector ->
                relevant.any { node ->
                    val idOk = selector.resourceIds.isNotEmpty() && node.resourceId in selector.resourceIds
                    val textOk = selector.texts.isNotEmpty() && selector.texts.any { it1 -> norm(it1) == norm(node.text) }
                    val descOk = selector.descs.isNotEmpty() && selector.descs.any { d -> norm(d) == norm(node.desc) }
                    val clsOk = selector.classNames.isNotEmpty() && node.className in selector.classNames
                    idOk || textOk || descOk || clsOk
                }
            }) return false
        return true
    }

    private fun repeatCurrentHint() {
        refreshFrame()
        if (lastRenderedHint.isNotBlank()) barView?.announceForAccessibility(lastRenderedHint)
    }

    private fun setRiskOverlay(reason: String?) {
        val existing = riskOverlayView
        if (reason == null) {
            existing?.visibility = View.GONE
            canvasView?.visibility = View.VISIBLE
            barView?.visibility = View.VISIBLE
            return
        }
        canvasView?.visibility = View.GONE
        barView?.visibility = View.GONE
        clearInteraction()
        if (existing != null) {
            existing.visibility = View.VISIBLE
            return
        }
        val rootView = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#CC241C1C"))
            setPadding(dp(24), 0, dp(24), 0)
        }
        val card = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = ContextCompat.getDrawable(service, R.drawable.bg_permission_pending)
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        card.addView(UsageGuideUi.text(service, "先停一下，别点这里", 23f, R.color.text_primary, true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        })
        card.addView(UsageGuideUi.text(service, reason.take(12), 17f, R.color.text_primary).apply {
            gravity = Gravity.CENTER
            maxLines = 1
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        val row = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val backBtn = makeBarButton("返回上一页", false, minWidthDp = 104) {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        }
        val exitBtn = makeBarButton("退出练习", true, minWidthDp = 104) { release() }
        row.addView(backBtn, barButtonLp())
        row.addView(exitBtn, barButtonLp())
        card.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(18) })
        rootView.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        windowManager.addView(rootView, lp)
        riskOverlayView = rootView
    }

    private fun findTarget(root: AccessibilityNodeInfo?, keywords: List<String>): Rect? {
        if (root == null || keywords.isEmpty()) return null
        val screenW = service.resources.displayMetrics.widthPixels
        val screenH = service.resources.displayMetrics.heightPixels
        val matches = mutableListOf<Rect>()
        fun visit(node: AccessibilityNodeInfo?) {
            if (node == null) return
            if (node.packageName?.toString() == service.packageName) return
            val text = if (!node.isPassword && !node.isEditable) node.text?.toString().orEmpty() else ""
            val desc = if (!node.isPassword && !node.isEditable) node.contentDescription?.toString().orEmpty() else ""
            if (keywords.any { k -> text.contains(k, true) || desc.contains(k, true) }) {
                val r = Rect()
                node.getBoundsInScreen(r)
                if (!r.isEmpty && r.width() > dp(12) && r.height() > dp(12) &&
                    r.width() < screenW * 0.95f && r.height() < screenH * 0.35f &&
                    r.top >= 0 && r.bottom <= screenH
                ) {
                    matches.add(r)
                }
            }
            for (i in 0 until node.childCount) visit(node.getChild(i))
        }
        visit(root)
        return matches.minByOrNull { it.width().toLong() * it.height().toLong() }
    }

    private fun statusBarHeight(): Int {
        val inset = canvasView?.rootWindowInsets?.let {
            androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(it)
                .getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars()).top
        }
        return inset?.takeIf { it > 0 } ?: dp(32)
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    companion object {
        const val INITIAL_DELAY_MS = 900L
        const val SETTINGS_PACKAGE = "com.android.settings"
        const val TICK_MS = 1100L

        @Volatile
        var onShieldTouchSignal: ((x: Int, y: Int, eventTimeMs: Long) -> Unit)? = null
    }
}

/** 绘制遮罩和提示。透明触摸窗口负责挡住高亮框外的触碰。 */
private class UsageGuideCanvasView(context: android.content.Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val maskPaint = Paint().apply { color = Color.parseColor("#AD1C221E") }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        color = Color.parseColor("#2F6B52")
    }
    private val outerBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = Color.WHITE
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FCFFFFFF")
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22332B")
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 21f, resources.displayMetrics)
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }

    private var targets: List<Rect> = emptyList()
    private var hint: String = ""
    private var barTopScreen: Int = 0
    private var barBottomScreen: Int = 0
    private var previewOnly: Rect? = null
    private var strongHighlight = false
    private var dimOutside = false
    private var gestureSpec: GestureSpec? = null
    private var gestureStartAt = android.os.SystemClock.uptimeMillis()
    private val gestureDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#D9306B52")
        style = Paint.Style.FILL
    }
    private val gestureStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF1F5C44")
        style = Paint.Style.STROKE
        strokeWidth = 4f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val gestureRingBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#80FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
    }
    private val gestureTagBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F2FFFFFF")
        style = Paint.Style.FILL
    }
    private val gestureTagTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#173D2E")
        textSize = 14f * density
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val frameRunnable = object : Runnable {
        override fun run() {
            if (gestureSpec != null && isAttachedToWindow) {
                invalidate()
                postDelayed(this, 32L)
            }
        }
    }

    fun setGesture(spec: GestureSpec?) {
        if (gestureSpec == spec) return
        gestureSpec = spec
        gestureStartAt = android.os.SystemClock.uptimeMillis()
        removeCallbacks(frameRunnable)
        if (spec != null) post(frameRunnable) else invalidate()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frameRunnable)
        super.onDetachedFromWindow()
    }

    fun setStep(newTargets: List<Rect>, newHint: String, barTopY: Int, barBottomY: Int, preview: Rect?, strong: Boolean, dim: Boolean) {
        if (targets == newTargets && hint == newHint && barTopScreen == barTopY &&
            barBottomScreen == barBottomY && previewOnly == preview && strongHighlight == strong && dimOutside == dim
        ) return
        targets = newTargets.map { Rect(it) }
        hint = newHint
        barTopScreen = barTopY
        barBottomScreen = barBottomY
        previewOnly = preview?.let { Rect(it) }
        strongHighlight = strong
        dimOutside = dim
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val holes = targets.map { RectF(it).apply { offset(-loc[0].toFloat(), -loc[1].toFloat()) } }
        canvas.save()
        holes.forEach { canvas.clipOutRect(it) }
        val preview = previewOnly?.let { RectF(it).apply { offset(-loc[0].toFloat(), -loc[1].toFloat()) } }
        preview?.let { canvas.clipOutRect(it) }
        if (dimOutside && holes.isNotEmpty()) canvas.drawRect(0f, 0f, w, h, maskPaint)
        canvas.restore()
        borderPaint.color = if (strongHighlight) Color.parseColor("#007748") else Color.parseColor("#2F6B52")
        borderPaint.strokeWidth = (if (strongHighlight) 5f else 3.5f) * density
        holes.forEach {
            canvas.drawRoundRect(it, 16f * density, 16f * density, borderPaint)
            canvas.drawRoundRect(it, 16f * density, 16f * density, outerBorderPaint)
        }
        val union = holes.firstOrNull()?.let { RectF(it).apply { holes.drop(1).forEach { rect -> union(rect) } } }
        drawBubble(canvas, w, h, union, preview)
        gestureSpec?.let { drawGestureDemo(canvas, it, loc[0].toFloat(), loc[1].toFloat()) }
    }

    private fun drawGestureDemo(canvas: Canvas, spec: GestureSpec, locX: Float, locY: Float) {
        val elapsed = android.os.SystemClock.uptimeMillis() - gestureStartAt
        val f = GestureGeometry.frameAt(spec, elapsed)
        val fx = f.x - locX
        val fy = f.y - locY
        when (spec.type) {
            DemoGestureType.TAP -> {
                val radius = (14f + f.rippleScale * 34f) * density
                gestureStrokePaint.alpha = ((1f - f.rippleScale) * 220f).toInt().coerceIn(30, 255)
                canvas.drawCircle(fx, fy, radius, gestureStrokePaint)
                gestureStrokePaint.alpha = 255
                canvas.drawCircle(fx, fy, 8f * density, gestureDotPaint)
            }
            DemoGestureType.LONG_PRESS -> {
                val r = 28f * density
                canvas.drawCircle(fx, fy, r, gestureRingBgPaint)
                canvas.drawArc(RectF(fx - r, fy - r, fx + r, fy + r), -90f, 360f * f.ringProgress, false, gestureStrokePaint)
                canvas.drawCircle(fx, fy, 7f * density, gestureDotPaint)
                drawGestureTag(canvas, f.tag, fx, fy + r + 24f * density)
            }
            DemoGestureType.DRAG -> {
                val sx = spec.start.x - locX
                val sy = spec.start.y - locY
                val ex = spec.end.x - locX
                val ey = spec.end.y - locY
                gestureStrokePaint.alpha = 130
                canvas.drawLine(sx, sy, ex, ey, gestureStrokePaint)
                gestureStrokePaint.alpha = 255
                canvas.drawCircle(fx, fy, 13f * density, gestureDotPaint)
            }
            DemoGestureType.SCROLL -> {
                val sx = spec.start.x - locX
                val sy = spec.start.y - locY
                gestureStrokePaint.alpha = 110
                canvas.drawLine(sx, sy, f.x - locX, f.y - locY, gestureStrokePaint)
                gestureStrokePaint.alpha = 255
                canvas.drawCircle(fx, fy, 11f * density, gestureDotPaint)
            }
        }
    }

    private fun drawGestureTag(canvas: Canvas, text: String, cx: Float, cy: Float) {
        if (text.isBlank()) return
        val halfW = (text.length * 15f) * density / 2f + 8f * density
        val box = RectF(cx - halfW, cy - 15f * density, cx + halfW, cy + 15f * density)
        canvas.drawRoundRect(box, 14f * density, 14f * density, gestureTagBgPaint)
        canvas.drawText(text, cx, cy + 5f * density, gestureTagTextPaint)
    }

    private fun drawBubble(canvas: Canvas, w: Float, h: Float, hole: RectF?, preview: RectF?) {
        if (hint.isEmpty()) return
        val padH = 20f * density
        val padV = 14f * density
        val maxTextW = (w - padH * 2 - 48f * density).toInt().coerceAtLeast(100)
        val textW = textPaint.measureText(hint).toInt().coerceIn(1, maxTextW)
        val layout = StaticLayout.Builder
            .obtain(hint, 0, hint.length, textPaint, textW)
            .setMaxLines(1)
            .setLineSpacing(0f, 1f)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val bw = layout.width + padH * 2
        val bh = layout.height + padV * 2

        val gap = 16f * density
        val location = IntArray(2)
        getLocationOnScreen(location)
        val minTop = 12f * density
        val maxTop = h - bh - minTop
        if (maxTop < minTop) return
        val barTop = barTopScreen - location[1].toFloat()
        val barBottom = barBottomScreen - location[1].toFloat()
        val preferred = if (hole == null) h * 0.34f else hole.top - gap - bh
        val candidates = listOfNotNull(
            preferred.coerceIn(minTop, maxTop),
            hole?.let { it.bottom + gap }, preview?.let { it.bottom + gap },
            barBottom + gap, barTop - gap - bh, minTop, maxTop
        )
        val top = candidates.firstOrNull { y ->
            y in minTop..maxTop &&
                (y + bh <= barTop - gap || y >= barBottom + gap) &&
                (hole == null || y + bh <= hole.top - gap || y >= hole.bottom + gap) &&
                (preview == null || y + bh <= preview.top - gap || y >= preview.bottom + gap)
        } ?: return
        val centerX = if (hole != null) hole.centerX() else w / 2f
        val minLeft = 24f * density
        val maxLeft = (w - bw - 24f * density).coerceAtLeast(minLeft)
        val left = (centerX - bw / 2f).coerceIn(minLeft, maxLeft)
        val bubble = RectF(left, top, left + bw, top + bh)
        canvas.drawRoundRect(bubble, 24f * density, 24f * density, bubblePaint)
        canvas.save()
        canvas.translate(left + padH, top + padV)
        layout.draw(canvas)
        canvas.restore()
    }
}

package com.stuteam.secura.usageguide

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import com.stuteam.secura.access.UserActionSignal
import com.stuteam.secura.capture.PageSnapshotCollector
import com.stuteam.secura.capture.toRecognitionSnapshot
import com.stuteam.secura.flow.usageguide.LessonState
import com.stuteam.secura.flow.usageguide.RecoveryAction
import com.stuteam.secura.flow.usageguide.RecoveryDecision
import com.stuteam.secura.flow.usageguide.ScaffoldLevel
import com.stuteam.secura.flow.usageguide.ScaffoldingPolicy
import com.stuteam.secura.permission.GuidePrivacyPolicy
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader

/**
 * A-21 跨应用引导会话控制器：把 LessonEngine、C-17 撤架、C-18 恢复、页面快照匹配、
 * 悬浮层渲染、TTS 播报与锁屏/权限弹窗生命周期绑到无障碍服务。
 */
class GuideSessionController(
    private val service: AccessibilityService,
    private val homePackages: Set<String>,
    private val speakPrompt: (String) -> Unit,
    private val stopSpeaking: () -> Unit,
    private val onClosed: () -> Unit = {},
    /** C-22 风险/清单抢占播报：立即打断并跳过起播延迟；默认与普通播报同路径。 */
    private val urgentSpeakPrompt: (String) -> Unit = speakPrompt
) {
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private val undo = ExitUndo(service)
    private var policy: GuideSessionPolicy? = null

    private var boxView: View? = null
    private var barView: LinearLayout? = null
    private var hintView: TextView? = null
    private var prevBtn: TextView? = null
    private var lowerBtn: TextView? = null
    private var nextBtn: TextView? = null
    private var barParams: WindowManager.LayoutParams? = null
    private var lastRecordedGuideId: String? = null
    private var lastRecoverySpokenKey: String? = null
    private var screenReceiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val p = policy ?: return
            if (undo.active) return stop()
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> p.onScreenLocked(true)
                Intent.ACTION_USER_PRESENT -> p.onScreenLocked(false)
            }
        }
    }

    private val density get() = service.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    private val evalRunnable: Runnable = object : Runnable {
        override fun run() {
            val p = policy ?: return
            if (p.stopped) return
            p.tick(SystemClock.uptimeMillis())
            evaluateNow()
            if (policy?.stopped == false) {
                handler.postDelayed(this, TICK_MS)
            }
        }
    }

    fun start(guideId: String): Boolean {
        val guide = loadGuide(guideId) ?: return false
        val targetPkgs = guide.steps.flatMap { it.page.packages }.toSet()
        if (targetPkgs.isEmpty()) return false
        createOverlayViews()
        ensureScreenReceiverRegistered()
        val preferred = GuidePracticeLevelStore.loadSaved(service, guideId)
            ?.let { ScaffoldLevel.entries.firstOrNull { l -> l.ordinal + 1 == it.code } }
        val completedCount = runCatching {
            LearningLocalStore.progressStore(service).all().firstOrNull { it.guideId == guideId }?.completeCount ?: 0
        }.getOrDefault(0)
        val initialScaffold = ScaffoldingPolicy.recommendInitialLevel(completedCount, preferred)
        val p = GuideSessionPolicy(
            ownPackage = service.packageName,
            targetPackages = targetPkgs,
            homePackages = homePackages,
            permissionPackages = GuidePrivacyPolicy.PERMISSION_DIALOG_PACKAGES,
            speakEnabled = true,
            hooks = GuideSessionHooks(
                onRender = { view, snap -> renderSnapshot(view, snap) },
                onVisibility = { visible ->
                    if (policy?.stopped == false) applyBarVisibility(visible)
                },
                onSpeak = { text -> if (!text.isNullOrBlank()) speakPrompt(text) },
                onUrgentSpeak = { text -> if (!text.isNullOrBlank()) urgentSpeakPrompt(text) },
                onStopSpeaking = { stopSpeaking() },
                onRequestReevaluate = { delayMs ->
                    if (policy?.stopped == false) {
                        handler.removeCallbacks(evalRunnable)
                        handler.postDelayed(evalRunnable, delayMs)
                    }
                },
                onReleaseOverlay = {
                    undo.clear()
                    handler.removeCallbacksAndMessages(null)
                    unregisterScreenReceiver()
                    removeOverlayViews()
                    onClosed()
                },
                onScaffoldLevelChanged = { level ->
                    val pl = GuidePracticeLevel.fromCode(level.ordinal + 1)
                    GuidePracticeLevelStore.save(service, guideId, pl)
                }
            ),
            initialScaffoldLevel = initialScaffold,
            clockMs = { SystemClock.uptimeMillis() },
            funnelStore = LearningLocalStore.funnelStore(service)
        )
        policy = p
        if (!p.loadLesson(guide)) {
            p.stop()
            return false
        }
        p.startFirstStep()
        handler.removeCallbacks(evalRunnable)
        handler.postDelayed(evalRunnable, TICK_MS)
        return true
    }

    private fun loadGuide(guideId: String): UsageGuide? = runCatching {
        val dirs = listOf("contact", "setting", "media", "health", "safety")
        for (dir in dirs) {
            val path = "guides/$dir/$guideId.json"
            val exists = service.assets.list("guides/$dir")?.contains("$guideId.json") == true
            if (!exists) continue
            val json = service.assets.open(path).bufferedReader().use { it.readText() }
            val res = UsageGuideLoader.load("$dir/$guideId.json", json)
            if (res is GuideLoadResult.Loaded) return res.value
        }
        null
    }.getOrNull()

    fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (undo.active) return
        val p = policy ?: return
        if (p.stopped) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            p.onWindowPackage(event.packageName?.toString().orEmpty())
        }
    }

    fun onUserActionSignal(signal: UserActionSignal) {
        if (undo.active) return
        policy?.takeIf { !it.stopped }?.onSignal(signal)
    }

    fun onConfigurationChanged() {
        if (undo.active) return
        val p = policy ?: return
        if (p.stopped) return
        barParams?.let {
            it.y = (service.resources.displayMetrics.heightPixels - dp(110)).coerceAtLeast(0)
            it.width = (service.resources.displayMetrics.widthPixels - dp(16)).coerceAtLeast(dp(280))
            barView?.let { v -> runCatching { wm.updateViewLayout(v, it) } }
        }
        p.onConfigurationChanged(screenRect())
        evaluateNow()
    }

    fun onHostAppResumed() {
        if (undo.active) return
        policy?.onHostAppResumed()
    }

    fun stop() {
        policy?.stop()
    }

    private fun evaluateNow() {
        val p = policy ?: return
        if (p.stopped || !p.overlayVisible || p.isScreenLocked) return
        val root = service.rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        if (!GuidePrivacyPolicy.shouldCollectWindow(pkg, service.packageName, p.targetPackages, p.isScreenLocked)) return
        // 首次协议可能在窗口事件送达前出现，先检查结构，避免采集正文。
        if (pkg == "com.coloros.calendar" && root != null &&
            root.findAccessibilityNodeInfosByViewId("com.coloros.calendar:id/disagree").any { it.isVisibleToUser }
        ) {
            stop()
            android.widget.Toast.makeText(service, "请先自行确认日历协议，再回来跟练", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val snap = PageSnapshotCollector.collect(root, pkg).toRecognitionSnapshot()
        p.onPageSnapshot(snap, screenRect())
    }

    private fun screenRect() = ScreenRect(
        0, 0,
        service.resources.displayMetrics.widthPixels,
        service.resources.displayMetrics.heightPixels
    )

    private fun ensureScreenReceiverRegistered() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                service.registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                service.registerReceiver(screenReceiver, filter)
            }
            screenReceiverRegistered = true
        }
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { service.unregisterReceiver(screenReceiver) }
        screenReceiverRegistered = false
    }

    private fun createOverlayViews() {
        removeOverlayViews()
        val border = GradientDrawable().apply {
            setColor(android.graphics.Color.TRANSPARENT)
            setStroke(dp(3), android.graphics.Color.parseColor("#2E7D32"))
            cornerRadius = dp(8).toFloat()
        }
        val box = View(service).apply { background = border }
        val boxLp = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.LEFT }
        wm.addView(box, boxLp)
        boxView = box

        val bar = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val bg = GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#F2FFFFFF"))
                cornerRadius = dp(16).toFloat()
            }
            background = bg
            setPadding(dp(10), dp(4), dp(4), dp(4))
        }
        val hint = TextView(service).apply {
            textSize = 15f
            setTextColor(android.graphics.Color.parseColor("#173D2E"))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, dp(6), 0)
        }
        bar.addView(hint, LinearLayout.LayoutParams(0, dp(48), 1f))
        hintView = hint

        fun smallBtn(label: String, onClick: () -> Unit): TextView = TextView(service).apply {
            text = label
            textSize = 14f
            maxLines = 1
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.parseColor("#173D2E"))
            val bg = GradientDrawable().apply {
                setColor(android.graphics.Color.parseColor("#D9EFE2"))
                cornerRadius = dp(10).toFloat()
            }
            background = bg
            setOnClickListener { onClick() }
        }
        val lower = smallBtn("慢一点") { policy?.manualLowerDifficulty() }
        val prev = smallBtn("上一步") { policy?.goPrevious() }
        val next = smallBtn("下一步") { policy?.goNextManual() }
        val exit = smallBtn("退出") {
            val current = policy
            if (current == null || !current.suspendForUndo()) stop()
            else {
                handler.removeCallbacks(evalRunnable)
                undo.offer(current.targetPackages, current::resumeFromUndo, ::stop)
            }
        }
        lowerBtn = lower
        prevBtn = prev
        nextBtn = next
        for (btn in listOf(lower, prev, next, exit)) {
            val lp = LinearLayout.LayoutParams(dp(56), dp(44)).apply { marginEnd = dp(4) }
            bar.addView(btn, lp)
            btn.visibility = if (btn === lower) View.GONE else View.VISIBLE
        }
        val w = (service.resources.displayMetrics.widthPixels - dp(16)).coerceAtLeast(dp(280))
        val blp = WindowManager.LayoutParams(
            w, dp(60), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = dp(8)
            y = (service.resources.displayMetrics.heightPixels - dp(110)).coerceAtLeast(0)
        }
        wm.addView(bar, blp)
        barView = bar
        barParams = blp
    }

    private fun applyBarVisibility(visible: Boolean) {
        barView?.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) boxView?.visibility = View.GONE
    }

    private fun renderSnapshot(
        view: com.stuteam.secura.flow.usageguide.LessonViewState,
        snap: StepResolutionSnapshot?
    ) {
        val p = policy ?: return
        if (p.stopped) return
        if (view.state == LessonState.REVIEW && lastRecordedGuideId != view.guideId) {
            lastRecordedGuideId = view.guideId
            view.guideId?.let { gid ->
                LearningLocalStore.progressStore(service)
                    .recordCompletion(gid, p.currentScaffoldLevel.ordinal + 1)
            }
        } else if (view.state != LessonState.REVIEW) {
            lastRecordedGuideId = null
        }
        val box = boxView ?: return
        val hint = hintView ?: return
        hint.text = when {
            view.blocked -> (view.blockReason ?: "先停一下，别点这里").take(14)
            view.state == LessonState.REVIEW -> "练完了，点退出"
            p.recoveryMessage != null -> p.recoveryMessage!!.take(24)
            else -> view.correction ?: view.hintShort.orEmpty()
        }
        val terminal = view.blocked || view.state == LessonState.REVIEW || !view.isStepActive
        nextBtn?.visibility = if (terminal || !p.canConfirmManually) View.GONE else View.VISIBLE
        prevBtn?.visibility = if (terminal || !view.canGoPrevious) View.GONE else View.VISIBLE
        lowerBtn?.visibility = if (terminal || !p.canLowerDifficulty) View.GONE else View.VISIBLE
        val lp = barParams
        if (lp != null) {
            val newY = (service.resources.displayMetrics.heightPixels - dp(110)).coerceAtLeast(0)
            if (lp.y != newY) {
                lp.y = newY
                barView?.let { runCatching { wm.updateViewLayout(it, lp) } }
            }
        }
        if (terminal || !p.overlayVisible || snap == null) {
            box.visibility = View.GONE
        } else {
            val width = (snap.targetRight - snap.targetLeft + dp(12)).coerceIn(dp(32), service.resources.displayMetrics.widthPixels)
            val height = (snap.targetBottom - snap.targetTop + dp(12)).coerceIn(dp(32), service.resources.displayMetrics.heightPixels)
            box.layoutParams.width = width
            box.layoutParams.height = height
            (box.layoutParams as? WindowManager.LayoutParams)?.let { params ->
                params.x = (snap.targetLeft - dp(6)).coerceAtLeast(0)
                params.y = (snap.targetTop - dp(6)).coerceAtLeast(0)
                runCatching { wm.updateViewLayout(box, params) }
            }
            box.visibility = View.VISIBLE
        }
    }

    private fun removeOverlayViews() {
        boxView?.let { runCatching { wm.removeView(it) } }
        barView?.let { runCatching { wm.removeView(it) } }
        boxView = null
        barView = null
        hintView = null
        prevBtn = null
        lowerBtn = null
        nextBtn = null
        barParams = null
    }

    companion object {
        private const val TICK_MS = 1000L
    }
}

package com.stuteam.secura.usageguide

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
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
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader

/**
 * A-21 跨应用引导会话控制器：把 LessonEngine、页面快照匹配、悬浮层渲染与 TTS 播报绑到无障碍生命周期。
 */
class GuideSessionController(
    private val service: AccessibilityService,
    private val homePackages: Set<String>,
    private val speakPrompt: (String) -> Unit,
    private val stopSpeaking: () -> Unit,
    private val onClosed: () -> Unit = {}
) {
    private val wm = service.getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var policy: GuideSessionPolicy? = null

    private var boxView: View? = null
    private var barView: LinearLayout? = null
    private var hintView: TextView? = null
    private var nextBtn: TextView? = null
    private var barParams: WindowManager.LayoutParams? = null
    private var lastRecordedGuideId: String? = null

    private val density get() = service.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).toInt()

    private val evalRunnable: Runnable = object : Runnable {
        override fun run() {
            if (policy?.stopped != false) return
            evaluateNow()
            if (policy?.overlayVisible == true && policy?.stopped == false) {
                handler.postDelayed(this, TICK_MS)
            }
        }
    }

    fun start(guideId: String): Boolean {
        val guide = loadGuide(guideId) ?: return false
        val targetPkgs = guide.steps.flatMap { it.page.packages }.toSet()
        if (targetPkgs.isEmpty()) return false
        createOverlayViews()
        val p = GuideSessionPolicy(
            ownPackage = service.packageName,
            targetPackages = targetPkgs,
            homePackages = homePackages,
            speakEnabled = true,
            hooks = GuideSessionHooks(
                onRender = { view, snap -> renderSnapshot(view, snap) },
                onVisibility = { visible ->
                    if (policy?.stopped == false) applyBarVisibility(visible)
                },
                onSpeak = { text -> if (!text.isNullOrBlank()) speakPrompt(text) },
                onStopSpeaking = { stopSpeaking() },
                onRequestReevaluate = { delayMs ->
                    if (policy?.stopped == false) {
                        handler.removeCallbacks(evalRunnable)
                        handler.postDelayed(evalRunnable, delayMs)
                    }
                },
                onReleaseOverlay = {
                    handler.removeCallbacksAndMessages(null)
                    removeOverlayViews()
                    onClosed()
                }
            )
        )
        policy = p
        if (!p.loadLesson(guide)) {
            p.stop()
            return false
        }
        p.startFirstStep()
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
        val p = policy ?: return
        if (p.stopped) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            p.onWindowPackage(event.packageName?.toString().orEmpty())
        }
    }

    fun onUserActionSignal(signal: UserActionSignal) {
        policy?.takeIf { !it.stopped }?.onSignal(signal)
    }

    fun onConfigurationChanged() {
        val p = policy ?: return
        if (p.stopped) return
        barParams?.let {
            it.y = (service.resources.displayMetrics.heightPixels - dp(110)).coerceAtLeast(0)
            barView?.let { v -> runCatching { wm.updateViewLayout(v, it) } }
        }
        p.onConfigurationChanged(screenRect())
        evaluateNow()
    }

    fun onHostAppResumed() {
        policy?.onHostAppResumed()
    }

    fun stop() {
        policy?.stop()
    }

    private fun evaluateNow() {
        val p = policy ?: return
        if (p.stopped || !p.overlayVisible) return
        val root = service.rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == service.packageName || pkg !in p.targetPackages) return
        val snap = PageSnapshotCollector.collect(root, pkg).toRecognitionSnapshot()
        p.onPageSnapshot(snap, screenRect())
    }

    private fun screenRect() = ScreenRect(
        0, 0,
        service.resources.displayMetrics.widthPixels,
        service.resources.displayMetrics.heightPixels
    )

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
            setPadding(dp(12), dp(4), dp(6), dp(4))
        }
        val hint = TextView(service).apply {
            textSize = 16f
            setTextColor(android.graphics.Color.parseColor("#173D2E"))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, 0, dp(8), 0)
        }
        bar.addView(hint, LinearLayout.LayoutParams(0, dp(48), 1f))
        hintView = hint

        fun smallBtn(label: String, onClick: () -> Unit): TextView = TextView(service).apply {
            text = label
            textSize = 15f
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
        val prev = smallBtn("上一步") { policy?.goPrevious() }
        val next = smallBtn("下一步") { policy?.goNextManual() }
        val exit = smallBtn("退出") { stop() }
        nextBtn = next
        for (btn in listOf(prev, next, exit)) {
            val lp = LinearLayout.LayoutParams(dp(64), dp(44)).apply { marginEnd = dp(6) }
            bar.addView(btn, lp)
        }
        val w = (service.resources.displayMetrics.widthPixels - dp(24)).coerceAtLeast(dp(280))
        val blp = WindowManager.LayoutParams(
            w, dp(60), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = dp(12)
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
                    .recordCompletion(gid, GuidePracticeLevelStore.load(service, gid).code)
            }
        } else if (view.state != LessonState.REVIEW) {
            lastRecordedGuideId = null
        }
        val box = boxView ?: return
        val hint = hintView ?: return
        hint.text = when {
            view.blocked -> (view.blockReason ?: "先停一下，别点这里").take(14)
            view.state == LessonState.REVIEW -> "练完了，点退出"
            else -> view.correction ?: view.hintShort.orEmpty()
        }
        nextBtn?.visibility = if (view.blocked || view.state == LessonState.REVIEW) View.GONE else View.VISIBLE
        val lp = barParams
        if (lp != null) {
            val newY = (service.resources.displayMetrics.heightPixels - dp(110)).coerceAtLeast(0)
            if (lp.y != newY) {
                lp.y = newY
                barView?.let { runCatching { wm.updateViewLayout(it, lp) } }
            }
        }
        if (view.blocked || view.state == LessonState.REVIEW || !view.isStepActive || snap == null) {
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
        nextBtn = null
        barParams = null
    }

    companion object {
        private const val TICK_MS = 1100L
    }
}

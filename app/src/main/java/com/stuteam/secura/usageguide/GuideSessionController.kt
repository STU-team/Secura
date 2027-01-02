package com.stuteam.secura.usageguide

import android.accessibilityservice.AccessibilityService
import com.stuteam.secura.capture.WechatTabs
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
    private val shield = PracticeTouchShield(service, wm)
    private var policy: GuideSessionPolicy? = null

    private var boxView: View? = null
    private var barView: LinearLayout? = null
    private var hintView: TextView? = null
    private var prevBtn: TextView? = null
    private var lowerBtn: TextView? = null
    private var nextBtn: TextView? = null
    private var barParams: WindowManager.LayoutParams? = null
    private var lastDebugState: String? = null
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

    private var refreshPending = false
    private val earlyRefresh = Runnable {
        refreshPending = false
        if (!undo.active) evaluateNow()
    }

    private val evalRunnable: Runnable = object : Runnable {
        override fun run() {
            val p = policy ?: return
            if (p.stopped) return
            if (!undo.active) {
                p.tick(SystemClock.uptimeMillis())
                evaluateNow()
            }
            if (policy?.stopped == false) {
                handler.postDelayed(this, TICK_MS)
            }
        }
    }

    private var fontTrack: ScreenRect? = null
    private var tabs: com.stuteam.secura.capture.WechatTabReader? = null
    private var ocr: com.stuteam.secura.capture.GuideOcr? = null

    fun start(guideId: String, allowFontOcr: Boolean = false): Boolean {
        val guide = loadGuide(guideId) ?: return false
        val sourcePkgs = guide.steps.flatMap { it.page.packages }.toSet()
        PracticeApps.courses[guideId]?.let { if (it.packages.toSet() != sourcePkgs) return false }
        val targetPkgs = if (guideId == "camera_photo") sourcePkgs + "com.coloros.gallery3d" else sourcePkgs
        if (targetPkgs.isEmpty()) return false
        try {
            createOverlayViews()
        } catch (_: RuntimeException) {
            removeOverlayViews()
            return false
        }
        if (Build.VERSION.SDK_INT >= 30 && guideId == "wx_font_size" && allowFontOcr) {
            ocr = runCatching { com.stuteam.secura.capture.GuideOcr(service) { evaluateNow() } }.getOrNull()
        }
        if (Build.VERSION.SDK_INT >= 30 && allowFontOcr && guideId in setOf("wx_font_size", "transit_qr")) {
            tabs = runCatching { com.stuteam.secura.capture.WechatTabReader(service) { evaluateNow() } }.getOrNull()
        }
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
                        // 列表持续刷新时不要无限推迟已计划的检查。
                        if (!refreshPending) {
                            refreshPending = true
                            handler.postDelayed(earlyRefresh, delayMs)
                        }
                    }
                },
                onReleaseOverlay = {
                    undo.clear()
                    handler.removeCallbacksAndMessages(null)
                    if (Build.VERSION.SDK_INT >= 30) ocr?.close()
                    ocr = null
                    if (Build.VERSION.SDK_INT >= 30) tabs?.close()
                    tabs = null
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
        val dirs = listOf("contact", "setting", "travel", "media", "health", "safety")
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
        if (Build.VERSION.SDK_INT >= 30 && event.packageName?.toString() != service.packageName &&
            (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED)) tabs?.invalidate()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString().orEmpty()
            if (Build.VERSION.SDK_INT >= 30 && pkg != service.packageName)
                tabs?.windowChanged(pkg, event.className?.toString().orEmpty())
            // 工具条自己的窗口事件不能清掉目标页的操作前快照。
            val mapKeyboard = p.engine.guide?.id == "map_nav_home" && pkg.isNotBlank() &&
                pkg !in p.targetPackages && pkg == android.provider.Settings.Secure.getString(
                    service.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD
                )?.substringBefore('/')
            if ((pkg == service.packageName || mapKeyboard) &&
                service.rootInActiveWindow?.packageName?.toString() in p.targetPackages) return
            if (Build.VERSION.SDK_INT >= 30) ocr?.invalidate()
            shield.hide()
            boxView?.visibility = View.GONE
            p.onWindowPackage(pkg)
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
        if (p.stopped || p.isScreenLocked) return
        val root = service.rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()
        if (!p.overlayVisible) {
            // 部分输入法收起后不会再发地图窗口事件。仅在地图重新获得焦点时恢复。
            if (p.engine.guide?.id != "map_nav_home" || pkg !in p.targetPackages ||
                root?.window?.isFocused != true || undo.active) return
            p.onWindowPackage(pkg)
            if (!p.overlayVisible) return
        }
        if (!GuidePrivacyPolicy.shouldCollectWindow(pkg, service.packageName, p.targetPackages, p.isScreenLocked)) {
            shield.hide()
            boxView?.visibility = View.GONE
            return
        }
        if (barView?.visibility == View.GONE && !undo.active && pkg in p.targetPackages) {
            applyBarVisibility(true)
        }
        // 首次协议可能在窗口事件送达前出现，先检查结构，避免采集正文。
        if (pkg == "com.coloros.calendar" && root != null &&
            root.findAccessibilityNodeInfosByViewId("com.coloros.calendar:id/disagree").any { it.isVisibleToUser }
        ) {
            stop()
            android.widget.Toast.makeText(service, "请先自行确认日历协议，再回来跟练", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val raw = PageSnapshotCollector.collect(root, pkg).toRecognitionSnapshot()
        // 相册只保留预览根控件，最近任务只保留清理控件，不把应用名或照片信息留在会话。
        val captured = when (pkg) {
            "com.coloros.gallery3d" -> raw.copy(nodes = raw.nodes.filter {
                it.resourceId == "com.coloros.gallery3d:id/picture_root_view" || it.password
            }.map { it.copy(text = "", desc = "") })
            "com.oppo.launcher" -> raw.copy(nodes = raw.nodes.filter {
                it.resourceId == "$pkg:id/clear_all_panel" || it.resourceId == "$pkg:id/btn_clear" ||
                    it.password || it.text in setOf("已清理", "已释放", "没有最近任务", "暂无最近任务")
            })
            "com.tencent.mm" -> if (p.engine.guide?.id == "wx_font_size") raw.copy(
                nodes = WechatTabs.menuNodes(raw.nodes, Build.VERSION.SDK_INT >= 30 &&
                    tabs?.currentMenu == WechatTabs.Menu.NEW_SETTINGS)
            ) else raw
            "com.coloros.soundrecorder" -> RecorderControls.minimize(raw)
            else -> raw
        }
        val snap = if (pkg == "com.ss.android.ugc.aweme") captured.copy(mediaVolume = readMediaVolume()) else captured
        val step = p.engine.currentStep
        fontTrack = null
        val screen = if (Build.VERSION.SDK_INT >= 30 && pkg == "com.tencent.mm") {
            val bounds = wm.currentWindowMetrics.bounds
            ScreenRect(0, 0, bounds.width(), bounds.height())
        } else screenRect()
        if (Build.VERSION.SDK_INT >= 30 && tabs != null && pkg == "com.tencent.mm" && step != null &&
            step.id in WechatTabs.steps &&
            p.engine.state in setOf(LessonState.WAITING_ACTION, LessonState.CORRECTING) &&
            WechatTabs.needsFallback(snap.nodes, screen)) {
            val found = tabs?.read(step.id, screen.right, screen.bottom).orEmpty()
            if (found.isNotEmpty()) {
                fontTrack = found.singleOrNull { it.className == "android.widget.SeekBar" }?.bounds
                p.onPageSnapshot(snap.copy(nodes = found), screen)
                return
            }
        }
        val enriched = if (Build.VERSION.SDK_INT >= 30 && step != null && !undo.active &&
            p.engine.state == LessonState.WAITING_ACTION) ocr?.enrich(step, snap, screen, tabs?.currentMenu) else null
        p.onPageSnapshot(enriched ?: snap, screen)
    }

    private fun readMediaVolume() = runCatching {
        val audio = service.getSystemService(android.media.AudioManager::class.java)
        val stream = android.media.AudioManager.STREAM_MUSIC
        val routes = audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)
            .map { it.id }.sorted().joinToString(",")
        com.stuteam.secura.recognize.MediaVolume(
            audio.getStreamVolume(stream), audio.getStreamMaxVolume(stream), routes
        )
    }.getOrNull()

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

    // 窗口坐标使用物理左上角，不能按 RTL 方向反转。
    @android.annotation.SuppressLint("RtlHardcoded")
    private fun createOverlayViews() {
        removeOverlayViews()
        shield.attach()
        val border = GradientDrawable().apply {
            setColor(android.graphics.Color.TRANSPARENT)
            setStroke(dp(3), android.graphics.Color.parseColor("#2E7D32"))
            cornerRadius = dp(8).toFloat()
        }
        val box = View(service).apply { background = border }
        val boxLp = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) setFitInsetsTypes(0)
        }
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
            textSize = 17f
            setTextColor(android.graphics.Color.parseColor("#173D2E"))
            maxLines = 2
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
                shield.hide()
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
        if (!visible) {
            if (Build.VERSION.SDK_INT >= 30) ocr?.invalidate()
            shield.hide()
            boxView?.visibility = View.GONE
        }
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
                // 导航和乘车码完成后仍需查看目的应用，保留前台画面。
                if (gid in PracticeApps.courses) {
                    handler.post {
                        if (policy !== p || p.stopped || p.engine.state != LessonState.REVIEW) return@post
                        val shouldReturn = gid !in setOf("map_nav_home", "transit_qr") &&
                            service.rootInActiveWindow?.packageName?.toString() in p.targetPackages
                        stop()
                        if (shouldReturn) {
                            val intent = Intent(service, com.stuteam.secura.MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            runCatching { service.startActivity(intent) }
                        }
                        android.widget.Toast.makeText(service, "这次练习完成", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        } else if (view.state != LessonState.REVIEW) {
            lastRecordedGuideId = null
        }
        val box = boxView ?: return
        val hint = hintView ?: return
        hint.text = when {
            view.blocked -> (view.blockReason ?: "先停一下，别点这里").take(14)
            view.state == LessonState.REVIEW && view.guideId in PracticeApps.courses -> "练习完成"
            view.state == LessonState.REVIEW -> "练完了，点退出"
            p.engine.resolution?.actionHint != null && p.engine.resolution?.stepId == view.step?.id ->
                p.engine.resolution?.actionHint
            p.confirmWechatSave -> "刚才点了完成吗？"
            p.recoveryMessage != null -> p.recoveryMessage!!.take(24)
            else -> view.correction ?: view.hintShort.orEmpty()
        }
        if (com.stuteam.secura.BuildConfig.DEBUG && view.guideId in PracticeApps.courses) {
            val state = "${view.guideId}/${view.step?.id}/${view.state}/highlight=${snap != null}"
            if (lastDebugState != state) {
                android.util.Log.d("SecuraPractice", state)
                lastDebugState = state
            }
        }
        val terminal = view.blocked || view.state == LessonState.REVIEW || !view.isStepActive
        nextBtn?.text = if (p.confirmWechatSave) "点了" else "下一步"
        prevBtn?.text = if (p.confirmWechatSave) "重调" else "上一步"
        nextBtn?.visibility = if (terminal || !p.canConfirmManually) View.GONE else View.VISIBLE
        prevBtn?.visibility = if (terminal || !view.canGoPrevious) View.GONE else View.VISIBLE
        lowerBtn?.visibility = if (terminal || p.confirmWechatSave || !p.canLowerDifficulty) View.GONE else View.VISIBLE
        val lp = barParams
        if (lp != null) {
            val height = service.resources.displayMetrics.heightPixels
            val bottom = (height - dp(110)).coerceAtLeast(0)
            val newY = if (view.step?.id in setOf("wx_font_size_font", "wx_font_size_adjust", "wx_font_size_save") &&
                (fontTrack != null || snap == null)) height / 3
            else if (snap != null && snap.targetBottom >= bottom - dp(16)) dp(40) else bottom
            if (lp.y != newY) {
                lp.y = newY
                barView?.let { runCatching { wm.updateViewLayout(it, lp) } }
            }
        }
        // 自选终点、自由输入等步骤要保留其它合法操作，不能用单孔锁住。
        val guarded = view.step?.action?.overlayTouchMode ==
            com.stuteam.secura.recognize.usageguide.model.OverlayTouchMode.SHIELD_OUTSIDE_HOLE ||
            view.step?.id in setOf("take_photo", "view_photo")
        shield.show(snap?.takeIf {
            guarded && !terminal && p.overlayVisible && p.engine.resolution?.pageMatched == true &&
                p.engine.resolution?.targetFound == true && p.engine.resolution?.stepId == view.step?.id
        }, fontTrack?.takeIf { view.step?.id == "wx_font_size_save" })
        if (terminal || !p.overlayVisible || snap == null || p.engine.resolution?.stepId != view.step?.id) {
            box.visibility = View.GONE
        } else {
            val width = (snap.targetRight - snap.targetLeft).coerceAtLeast(1)
            val height = (snap.targetBottom - snap.targetTop).coerceAtLeast(1)
            box.layoutParams.width = width
            box.layoutParams.height = height
            (box.layoutParams as? WindowManager.LayoutParams)?.let { params ->
                params.x = snap.targetLeft.coerceAtLeast(0)
                params.y = snap.targetTop.coerceAtLeast(0)
                runCatching { wm.updateViewLayout(box, params) }
            }
            box.visibility = View.VISIBLE
        }
    }

    private fun removeOverlayViews() {
        shield.release()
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

package com.stuteam.secura.access

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.stuteam.secura.R
import com.stuteam.secura.capture.ImagePromotionRecognizer
import com.stuteam.secura.capture.PageSnapshotCollector
import com.stuteam.secura.capture.RecognitionRequester
import com.stuteam.secura.capture.RecognitionResultJson
import com.stuteam.secura.capture.SnapshotRecognitionRequester
import com.stuteam.secura.capture.PageSnapshot
import com.stuteam.secura.capture.toRecognitionSnapshot
import com.stuteam.secura.flow.GuideState
import com.stuteam.secura.flow.learning.FunnelPrivacy
import com.stuteam.secura.flow.speak.SpeechSpeaker
import com.stuteam.secura.recognize.RecognitionResult
import com.stuteam.secura.recognize.SceneType
import com.stuteam.secura.guard.GuardController
import com.stuteam.secura.guide.FallbackOverlayManager
import com.stuteam.secura.guide.GuideOverlayManager
import com.stuteam.secura.guide.RiskOverlayManager
import com.stuteam.secura.usageguide.UsageGuideSession
import com.stuteam.secura.screen.ScreenEnvironment
import com.stuteam.secura.screen.ScreenEnvironmentReader

/** 无障碍服务：承载按键与语音唤起，并把页面快照交给识别层 */
class SecuraAccessibilityService : AccessibilityService() {

    private var overlay: GuideOverlayManager? = null
    private var risk: RiskOverlayManager? = null
    private var fallback: FallbackOverlayManager? = null
    private var usageGuideSession: UsageGuideSession? = null
    private var guideController: com.stuteam.secura.usageguide.GuideSessionController? = null
    private var actionBridge: UserActionSignalBridge? = null
    private var volumeKey: VolumeKeyTrigger? = null
    private var volumeBridge: VolumeKeyMediaBridge? = null
    private var recognizer: RecognitionRequester = SnapshotRecognitionRequester
    private var speaker: SpeechSpeaker? = null
    private var imageRecognizer: ImagePromotionRecognizer? = null
    private var imageResult: RecognitionResult? = null
    private var imagePackage = ""
    private var imageWindow = -1
    private var imageGeneration = 0L
    private var imagePending = false
    private var imageMisses = 0
    private var lastImageAttempt = 0L
    private var speechReady = false
    private var pendingRiskSpeech: String? = null

    private var screen: ScreenEnvironment? = null
    private var lastPackage = ""
    private var lastTurnAt = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private var contentRefreshScheduled = false
    private var guidedAdPackage: String? = null
    private var guidedScene: SceneType? = null
    private var adMissingSince: Long? = null
    private var lastSpokenGuide = ""
    private val gameCategoryCache = mutableMapOf<String, Boolean>()
    private val confirmAdGone = Runnable { if (GuardController.isGuarding) applyTarget() }
    private val contentRefresh = Runnable {
        contentRefreshScheduled = false
        if (GuardController.isGuarding) applyTarget()
    }

    // 进入引导后立刻在当前页找一个可点控件作为高亮目标，识别层接入后换成真实步骤
    private val guardListener = object : GuardController.Listener {
        override fun onGuardStateChanged(state: GuideState, trigger: GuardController.Trigger) {
            if (state == GuideState.GUIDING) {
                fallback?.hide()
                lastSpokenGuide = ""
                mainHandler.postDelayed({ applyTarget() }, TARGET_DELAY_MS)
            } else {
                mainHandler.removeCallbacks(contentRefresh)
                contentRefreshScheduled = false
                clearAdTracking()
                clearImageRecognition()
                lastSpokenGuide = ""
                if (state != GuideState.BLOCKED) {
                    pendingRiskSpeech = null
                    speaker?.interrupt()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        screen = ScreenEnvironmentReader.read(this)
        overlay = GuideOverlayManager(this, screen)
        risk = RiskOverlayManager(this)
        fallback = FallbackOverlayManager(this)
        usageGuideSession = UsageGuideSession(this)
        actionBridge = UserActionSignalBridge(packageName)
        actionBridge?.onSignal = { sig -> guideController?.onUserActionSignal(sig) }
        UsageGuideSession.onShieldTouchSignal = { x, y, ts -> actionBridge?.onShieldTouch(x, y, ts) }
        volumeKey = VolumeKeyTrigger(this).also { volumeBridge = VolumeKeyMediaBridge(this, it) }
        val riskSpeaker = SpeechSpeaker(this)
        speaker = riskSpeaker
        riskSpeaker.init { result ->
            if (speaker === riskSpeaker) {
                speechReady = result == SpeechSpeaker.InitResult.Ready
                speakPendingRisk()
            }
        }
        GuardController.addListener(guardListener)
        Log.d(TAG, "screen " + screen?.toJson())
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val info = event ?: return
        actionBridge?.onAccessibilityEvent(info)
        guideController?.onAccessibilityEvent(info)
        val session = usageGuideSession
        session?.onAccessibilityEvent(info)
        if (session?.isActive == true) return
        val pkg = info.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName || !GuardController.isGuarding) return

        if (info.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (!contentRefreshScheduled) {
                contentRefreshScheduled = true
                mainHandler.postDelayed(contentRefresh, THROTTLE_MS)
            }
            return
        }

        if (info.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        // 同一页面的连续事件合并，避免刷屏
        val now = SystemClock.uptimeMillis()
        if (pkg == lastPackage && now - lastTurnAt < THROTTLE_MS) return
        lastPackage = pkg
        lastTurnAt = now

        val current = ScreenEnvironmentReader.read(this)
        screen = current
        overlay?.update("", null)
        overlay?.updateScreen(current)
        applyTarget()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val current = ScreenEnvironmentReader.read(this)
        screen = current
        overlay?.updateScreen(current)
        guideController?.onConfigurationChanged()
        Log.d(TAG, "screen-changed " + current.toJson())
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = volumeKey?.onKeyEvent(event) ?: false

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        release()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    val latestScreen: ScreenEnvironment?
        get() = screen

    // 所有能处理桌面入口的应用，用来判断当前是不是停在桌面
    private val homePackages: Set<String> by lazy {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        packageManager.queryIntentActivities(intent, 0)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()
    }

    fun setRecognizer(requester: RecognitionRequester?) {
        recognizer = requester ?: SnapshotRecognitionRequester
    }

    fun startUsageGuide(guideId: String, levelCode: Int = 1) {
        usageGuideSession?.start(guideId, levelCode)
    }

    /** A-21 LessonEngine 2.0 编排入口，供健康生活、安全防骗等课程使用 */
    fun startGuidedLesson(guideId: String): Boolean {
        stopGuidedLesson()
        val controller = com.stuteam.secura.usageguide.GuideSessionController(
            service = this,
            homePackages = homePackages,
            speakPrompt = { text ->
                if (speechReady) {
                    speaker?.interrupt()
                    speaker?.speak(text)
                }
            },
            urgentSpeakPrompt = { text ->
                // C-22 风险/核对清单：先停旧语音，再跳过 0.3s 延迟立即起播。
                if (speechReady) {
                    speaker?.interrupt()
                    speaker?.speakImmediate(text)
                }
            },
            stopSpeaking = { speaker?.interrupt() },
            onClosed = { guideController = null }
        )
        val ok = controller.start(guideId)
        if (ok) guideController = controller else controller.stop()
        return ok
    }

    fun stopGuidedLesson() {
        // C-23：退出引导先作废在途 OCR 识别并清空结果引用，再停会话，避免临时截图/OCR 缓存残留。
        com.stuteam.secura.flow.learning.SessionCleaner(
            listOf(object : com.stuteam.secura.flow.learning.TransientCache {
                override val name = "ocr-image-result"
                override fun clear() = clearImageRecognition()
            })
        ).cleanup()
        guideController?.stop()
        guideController = null
    }

    fun notifyLessonHostResumed() {
        guideController?.onHostAppResumed()
    }

    /** 识别层接入前的风险态自检入口 */
    fun previewRisk() {
        GuardController.block(getString(R.string.risk_preview_reason))
    }

    /** 兜底态自检入口 */
    fun previewFallback() {
        fallback?.show()
    }

    // 只看当前窗口里能点、且尺寸正常的控件，避开顶部栏与底部导航，避免把返回键当成目标
    private fun applyTarget() {
        if (!GuardController.isGuarding) return
        val manager = overlay ?: return
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()

        // 桌面没有操作流程可讲，圈到天气部件反而误导；从直播、游戏或拍摄退出到桌面时结束护航
        if (pkg.isNotEmpty() && pkg in homePackages) {
            if (guidedAdPackage != null) {
                GuardController.exit()
                Log.d(TAG, "back to home; guide exited")
                return
            }
            manager.update("", null)
            manager.updateStatus(getString(R.string.guide_status_unsure))
            Log.d(TAG, "home-screen skip " + pkg)
            return
        }

        val environment = screen ?: ScreenEnvironmentReader.read(this)
        val snapshot = PageSnapshotCollector.collect(root, pkg, isGameCategory(pkg))
        val treeResult = recognizer.recognize(snapshot, environment)
        if (imagePackage != pkg || imageWindow != root?.windowId) {
            clearImageRecognition()
            imagePackage = pkg
            imageWindow = root?.windowId ?: -1
        }
        var result = treeResult
        if (treeResult?.sceneType == SceneType.UNKNOWN && pkg.isNotBlank() &&
            pkg != packageName && (guidedAdPackage == null || imageResult != null)
        ) {
            val sensitivePrompt = snapshot.nodes.any { node ->
                listOf("密码", "验证码", "付款", "转账").any { word ->
                    node.text.contains(word) || node.desc.contains(word)
                }
            }
            if (!sensitivePrompt) {
                requestImageRecognition(manager, pkg, imageWindow, snapshot)
                result = imageResult?.let { if (imageMisses > 0) it.copy(steps = emptyList()) else it } ?: treeResult
            } else if (imageResult != null) {
                clearImageRecognition()
                clearAdTracking()
            }
        } else if (treeResult?.sceneType != SceneType.UNKNOWN && imageResult != null) {
            clearImageRecognition()
        }
        Log.d(TAG, "result " + RecognitionResultJson.of(result))
        if (guidedAdPackage != null && guidedAdPackage != pkg) clearAdTracking()
        if (result?.blocked == true) {
            speaker?.interrupt()
            pendingRiskSpeech = result.speakText
            GuardController.block(result.blockReason ?: getString(R.string.risk_default_reason))
            speakPendingRisk()
            return
        }

        if (result == null || result.sceneType == SceneType.UNKNOWN) {
            manager.update("", null)
            if (result != null && guidedAdPackage == pkg && snapshot.nodes.any { !it.bounds.isEmpty }) {
                val now = SystemClock.uptimeMillis()
                val confirmMs = if (guidedScene == SceneType.AD) AD_GONE_CONFIRM_MS else GUIDE_DONE_CONFIRM_MS
                val missingSince = adMissingSince
                if (missingSince == null) {
                    adMissingSince = now
                    mainHandler.postDelayed(confirmAdGone, confirmMs)
                } else if (now - missingSince >= confirmMs) {
                    GuardController.exit()
                    Log.d(TAG, "guided target gone; guide exited")
                    return
                }
                manager.updateStatus(getString(
                    if (guidedScene == SceneType.AD) R.string.guide_status_ad_checking
                    else R.string.guide_status_checking
                ))
            } else {
                adMissingSince = null
                mainHandler.removeCallbacks(confirmAdGone)
                manager.updateStatus(getString(
                    if (imagePending) R.string.guide_status_visual_checking else R.string.guide_status_unsure
                ))
            }
            return
        }

        if (result.sceneType == SceneType.AD || result.steps.isNotEmpty()) {
            val step = result.steps.firstOrNull()
            val coordinates = step?.targetRect
            val target = coordinates?.takeIf { it.size == 4 }?.let {
                android.graphics.Rect(it[0], it[1], it[2], it[3])
            }
            val hasTarget = target != null && !target.isEmpty
            if (result.sceneType == SceneType.AD) {
                mainHandler.removeCallbacks(confirmAdGone)
                adMissingSince = null
                if (hasTarget) {
                    guidedAdPackage = pkg
                    guidedScene = SceneType.AD
                } else {
                    guidedAdPackage = null
                    guidedScene = null
                }
            } else {
                clearAdTracking()
                // 即使当前没有圈到关闭按钮，只要页面还识别为直播、游戏或拍摄，就保持退出引导；回到别的页面后自动结束
                guidedAdPackage = pkg
                guidedScene = result.sceneType
            }
            manager.update(step?.hint.orEmpty(), target)
            manager.updateStatus(
                if (result.sceneType == SceneType.AD && imageMisses > 0) {
                    getString(R.string.guide_status_ad_checking)
                } else {
                    result.title
                }
            )
            speakGuide(result.speakText.ifBlank { step?.hint.orEmpty() })
            return
        }

        clearAdTracking()
        val width = environment.widthPx
        val height = environment.heightPx

        // 很多应用的整行条目本身不带 clickable，这里按有文字、尺寸像一行来判断
        val inBody = snapshot.nodes.filter { node ->
            (node.text.isNotBlank() || node.desc.isNotBlank()) &&
                // 桌面部件、其他应用的浮层会带着自己的包名混进来，一律不要
                (node.packageName.isEmpty() || node.packageName == pkg) &&
                node.bounds.top > height * 0.12f &&
                node.bounds.bottom < height * 0.92f &&
                node.bounds.width() > width * 0.25f &&
                node.bounds.height() > height * 0.012f &&
                node.bounds.height() < height * 0.2f
        }

        // 能点的优先，其次才是纯文字条目
        val candidate = inBody.firstOrNull { it.clickable } ?: inBody.firstOrNull()
        Log.d(TAG, "pick total=" + snapshot.nodes.size + " clickable=" + snapshot.nodes.count { it.clickable } + " body=" + inBody.size)

        if (candidate == null) {
            manager.update("", null)
            manager.updateStatus(getString(R.string.guide_status_unsure))
            return
        }

        manager.update(getString(R.string.guide_tap_here), expandToRow(candidate.bounds, width, height))
        manager.updateStatus(getString(R.string.guide_status_checking))
        Log.d(TAG, "target bounds=" + candidate.bounds)
    }

    // 文字节点往往只是条目里的一行，放大到整条的高度与宽度，圈起来才像一行
    private fun expandToRow(bounds: android.graphics.Rect, width: Int, height: Int): android.graphics.Rect {
        val density = resources.displayMetrics.density
        val minHeight = (64 * density).toInt()
        val minWidth = (width * 0.72f).toInt()
        val centerY = bounds.centerY()
        val halfHeight = (maxOf(bounds.height(), minHeight) / 2f).toInt()
        val halfWidth = (maxOf(bounds.width(), minWidth) / 2f).toInt()
        val centerX = bounds.centerX()
        return android.graphics.Rect(
            (centerX - halfWidth).coerceAtLeast(0),
            (centerY - halfHeight).coerceAtLeast(0),
            (centerX + halfWidth).coerceAtMost(width),
            (centerY + halfHeight).coerceAtMost(height)
        )
    }

    private fun requestImageRecognition(manager: GuideOverlayManager, pkg: String, windowId: Int, snapshot: PageSnapshot) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || imagePending ||
            serviceInfo.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT == 0
        ) return
        val now = SystemClock.uptimeMillis()
        if (now - lastImageAttempt < IMAGE_INTERVAL_MS) return
        val hideGuide = lastImageAttempt == 0L
        lastImageAttempt = now
        imagePending = true
        val generation = imageGeneration
        val previous = imageResult
        if (hideGuide) manager.setCaptureVisible(false)
        mainHandler.postDelayed({
            if (!GuardController.isGuarding || generation != imageGeneration) {
                imagePending = false
                manager.setCaptureVisible(true)
                return@postDelayed
            }
            val engine = imageRecognizer ?: ImagePromotionRecognizer(this).also { imageRecognizer = it }
            engine.capture(
                previous = previous,
                structuredNodes = snapshot.toRecognitionSnapshot().nodes,
                onCaptured = { if (hideGuide) manager.setCaptureVisible(true) },
                onResult = { outcome ->
                    imagePending = false
                    if (!GuardController.isGuarding || generation != imageGeneration ||
                        rootInActiveWindow?.packageName?.toString() != pkg ||
                        rootInActiveWindow?.windowId != windowId
                    ) return@capture
                    if (outcome.isSuccess) {
                        val detected = outcome.getOrNull()
                        if (detected != null) {
                            imageResult = detected
                            imageMisses = 0
                        } else if (imageResult != null && imageMisses == 0) {
                            // 动画或截图时机可能引起单帧漏读，先隐藏目标，不直接认定广告已消失。
                            imageMisses = 1
                            lastImageAttempt = SystemClock.uptimeMillis() - IMAGE_INTERVAL_MS + IMAGE_RECHECK_MS
                            mainHandler.postDelayed({
                                if (GuardController.isGuarding && imageGeneration == generation) applyTarget()
                            }, IMAGE_RECHECK_MS)
                        } else {
                            imageResult = null
                            imageMisses = 0
                        }
                        // C-23：识别结果可能含页面文本/号码，logcat 输出前先掩码。
                        Log.d(TAG, "image recognition: " + FunnelPrivacy.redact(RecognitionResultJson.of(detected).toString()))
                    } else {
                        if (imageResult != null) clearAdTracking()
                        imageResult = null
                        imageMisses = 0
                        Log.d(TAG, "image recognition unavailable")
                    }
                    applyTarget()
                }
            )
        }, if (hideGuide) IMAGE_CAPTURE_DELAY_MS else 0L)
    }

    /** C-23：退出引导/服务释放时清空 OCR 结果与在途代次；位图本身在识别回调中已 recycle。 */
    internal fun clearImageRecognition() {
        imageGeneration++
        imageResult = null
        imageMisses = 0
        lastImageAttempt = 0L
        overlay?.setCaptureVisible(true)
    }

    private fun clearAdTracking() {
        guidedAdPackage = null
        guidedScene = null
        adMissingSince = null
        mainHandler.removeCallbacks(confirmAdGone)
    }

    private fun isGameCategory(pkg: String): Boolean {
        if (pkg.isEmpty()) return false
        return gameCategoryCache.getOrPut(pkg) {
            runCatching {
                val info = packageManager.getApplicationInfo(pkg, 0)
                info.category == ApplicationInfo.CATEGORY_GAME
            }.getOrDefault(false)
        }
    }

    private fun speakGuide(text: String) {
        if (!speechReady || !GuardController.isGuarding || text.isBlank() || text == lastSpokenGuide) return
        lastSpokenGuide = text
        speaker?.speak(text)
    }

    private fun speakPendingRisk() {
        if (!speechReady || GuardController.state != GuideState.BLOCKED) return
        val text = pendingRiskSpeech ?: return
        pendingRiskSpeech = null
        speaker?.speak(text)
    }

    private fun release() {
        guideController?.stop()
        guideController = null
        UsageGuideSession.onShieldTouchSignal = null
        actionBridge?.onSignal = null
        actionBridge?.clear()
        actionBridge = null
        usageGuideSession?.release()
        usageGuideSession = null
        mainHandler.removeCallbacksAndMessages(null)
        contentRefreshScheduled = false
        clearAdTracking()
        clearImageRecognition()
        imagePending = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) imageRecognizer?.close()
        imageRecognizer = null
        pendingRiskSpeech = null
        speechReady = false
        speaker?.shutdown()
        speaker = null
        GuardController.removeListener(guardListener)
        fallback?.hide()
        fallback = null
        risk?.release()
        risk = null
        overlay?.release()
        overlay = null
        volumeBridge?.release()
        volumeBridge = null
        volumeKey = null
        recognizer = SnapshotRecognitionRequester
        // 系统重绑时新实例可能先连上、旧实例后销毁，别把新实例的引用清掉
        if (instance === this) instance = null
    }

    companion object {
        private const val TAG = "Secura"
        private const val THROTTLE_MS = 600L
        private const val TARGET_DELAY_MS = 260L
        private const val AD_GONE_CONFIRM_MS = 450L
        private const val GUIDE_DONE_CONFIRM_MS = 900L
        private const val IMAGE_INTERVAL_MS = 2200L
        private const val IMAGE_CAPTURE_DELAY_MS = 100L
        private const val IMAGE_RECHECK_MS = 750L

        @Volatile
        var instance: SecuraAccessibilityService? = null
            private set
    }
}

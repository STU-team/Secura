package com.stuteam.secura.access

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.stuteam.secura.R
import com.stuteam.secura.capture.PageSnapshotCollector
import com.stuteam.secura.capture.RecognitionRequester
import com.stuteam.secura.capture.RecognitionResultJson
import com.stuteam.secura.flow.GuideState
import com.stuteam.secura.guard.GuardController
import com.stuteam.secura.guide.FallbackOverlayManager
import com.stuteam.secura.guide.GuideOverlayManager
import com.stuteam.secura.guide.RiskOverlayManager
import com.stuteam.secura.screen.ScreenEnvironment
import com.stuteam.secura.screen.ScreenEnvironmentReader

/** 无障碍服务：承载按键与语音唤起，并把页面快照交给识别层 */
class SecuraAccessibilityService : AccessibilityService() {

    private var overlay: GuideOverlayManager? = null
    private var risk: RiskOverlayManager? = null
    private var fallback: FallbackOverlayManager? = null
    private var volumeKey: VolumeKeyTrigger? = null
    private var recognizer: RecognitionRequester? = null

    private var screen: ScreenEnvironment? = null
    private var lastPackage = ""
    private var lastTurnAt = 0L

    private val mainHandler = Handler(Looper.getMainLooper())

    // 进入引导后立刻在当前页找一个可点控件作为高亮目标，识别层接入后换成真实步骤
    private val guardListener = object : GuardController.Listener {
        override fun onGuardStateChanged(state: GuideState, trigger: GuardController.Trigger) {
            if (state == GuideState.GUIDING) {
                mainHandler.postDelayed({ applyTarget() }, TARGET_DELAY_MS)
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
        volumeKey = VolumeKeyTrigger(this)
        GuardController.addListener(guardListener)
        Log.d(TAG, "screen " + screen?.toJson())
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val info = event ?: return
        if (info.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val pkg = info.packageName?.toString().orEmpty()
        if (pkg.isEmpty() || pkg == packageName) return

        // 同一页面的连续事件合并，避免刷屏
        val now = SystemClock.uptimeMillis()
        if (pkg == lastPackage && now - lastTurnAt < THROTTLE_MS) return
        lastPackage = pkg
        lastTurnAt = now

        val current = ScreenEnvironmentReader.read(this)
        screen = current
        val snapshot = PageSnapshotCollector.collect(rootInActiveWindow, pkg)
        Log.d(TAG, "page " + snapshot.toJson())

        val result = recognizer?.recognize(snapshot, current)
        Log.d(TAG, "result " + RecognitionResultJson.of(result))

        // 引导中页面换了，高亮跟着重新找目标，避免圈在上一页的位置
        if (GuardController.isGuarding) mainHandler.post { applyTarget() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val current = ScreenEnvironmentReader.read(this)
        screen = current
        overlay?.updateScreen(current)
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
        recognizer = requester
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
        val manager = overlay ?: return
        val root = rootInActiveWindow
        val pkg = root?.packageName?.toString().orEmpty()

        // 桌面没有操作流程可讲，圈到天气部件反而误导，这里只说明当前看不了
        if (pkg.isNotEmpty() && pkg in homePackages) {
            manager.update("", null)
            manager.updateStatus(getString(R.string.guide_status_unsure))
            Log.d(TAG, "home-screen skip " + pkg)
            return
        }

        val snapshot = PageSnapshotCollector.collect(root, pkg)
        val width = screen?.widthPx ?: resources.displayMetrics.widthPixels
        val height = screen?.heightPx ?: resources.displayMetrics.heightPixels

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
        Log.d(TAG, "target " + candidate.text + " " + candidate.bounds)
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

    private fun release() {
        GuardController.removeListener(guardListener)
        fallback?.hide()
        fallback = null
        risk?.release()
        risk = null
        overlay?.release()
        overlay = null
        volumeKey = null
        recognizer = null
        // 系统重绑时新实例可能先连上、旧实例后销毁，别把新实例的引用清掉
        if (instance === this) instance = null
    }

    companion object {
        private const val TAG = "Secura"
        private const val THROTTLE_MS = 300L
        private const val TARGET_DELAY_MS = 260L

        @Volatile
        var instance: SecuraAccessibilityService? = null
            private set
    }
}

package com.stuteam.secura.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.annotation.RequiresApi
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.stuteam.secura.recognize.PageNode as Node
import com.stuteam.secura.recognize.PageSnapshot as Snapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.UsageGuideStep

/** 仅在本次明确选择辅助识别后，补微信设置列表中的缺字。仅缓存命中词与矩形。 */
@RequiresApi(30)
internal class GuideOcr(private val service: AccessibilityService, private val refresh: () -> Unit) {
    private val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    private val handler = Handler(Looper.getMainLooper())
    private val cache = FrameCache<Node>()
    private var closed = false
    private var processing = false

    fun enrich(step: UsageGuideStep, snap: Snapshot, screen: ScreenRect, menu: WechatTabs.Menu?): Snapshot {
        val pair = when (step.id) {
            "wx_font_size_general" -> if (menu == WechatTabs.Menu.NEW_SETTINGS) "设置" to "界面与显示"
                else if (menu == WechatTabs.Menu.SETTINGS) "设置" to "通用" else return snap.also { invalidate() }
            "wx_font_size_font" -> if (menu == WechatTabs.Menu.DISPLAY) "界面与显示" to "字体大小"
                else if (menu == WechatTabs.Menu.GENERAL) "通用" to "字体大小" else return snap.also { invalidate() }
            else -> return snap.also { invalidate() }
        }
        if (closed || snap.packageName != "com.tencent.mm" || snap.nodes.any { it.password } ||
            snap.nodes.none { it.text == pair.first && it.bounds.top < screen.bottom / 5 } ||
            snap.nodes.any { it.text == pair.second || it.desc == pair.second } ||
            PageStepMatcher.resolve("wx_font_size", step, snap, screen).blocked
        ) return snap.also { invalidate() }

        val frame = listOf(step.id, menu, screen, snap).hashCode()
        cache.value(frame)?.let { return snap.copy(nodes = snap.nodes + it) }
        if (processing) return snap
        val ticket = cache.begin(frame) ?: return snap
        val deadline = android.os.SystemClock.elapsedRealtime() + 800L
        processing = true
        handler.postDelayed({ cache.expire(ticket) }, 800L)
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onFailure(errorCode: Int) = discard()
            fun discard() {
                processing = false
                cache.expire(ticket)
            }
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                val bitmap = try {
                    if (closed || !cache.pending(ticket) ||
                        service.rootInActiveWindow?.packageName?.toString() != snap.packageName) null
                    else runCatching {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                        try {
                            if (hw == null || hw.width != screen.right || hw.height != screen.bottom)
                                return@runCatching null
                            // 固定菜单在左列，不将右侧状态和值交给文字识别。
                            val column = Bitmap.createBitmap(hw, 0, 0, hw.width / 2, hw.height)
                            try { column.copy(Bitmap.Config.ARGB_8888, false) } finally { column.recycle() }
                        } finally { hw?.recycle() }
                    }.getOrNull()
                } finally { result.hardwareBuffer.close() }
                if (bitmap == null || bitmap.width != screen.right / 2 || bitmap.height != screen.bottom) {
                    bitmap?.recycle()
                    discard()
                    return
                }
                try {
                    recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                        processing = false
                        bitmap.recycle()
                        if (closed || !task.isSuccessful || !cache.pending(ticket) ||
                            android.os.SystemClock.elapsedRealtime() > deadline) return@addOnCompleteListener
                        val rect = task.result.textBlocks.flatMap { it.lines }
                            .singleOrNull { it.text.trim() == pair.second }?.boundingBox
                        val node = rect?.takeIf { it.left >= 0 && it.right <= screen.right &&
                            it.top > screen.bottom / 10 && it.bottom < screen.bottom * 9 / 10 && !it.isEmpty
                        }?.let { Node(pair.second, "", false, ScreenRect(it.left,it.top,it.right,it.bottom)) }
                        if (cache.finish(ticket, node) && node != null) refresh()
                    }
                } catch (_: RuntimeException) {
                    bitmap.recycle()
                    discard()
                }
            }
        }
        try { service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback) }
        catch (_: RuntimeException) { callback.discard() }
        return snap
    }

    fun invalidate() = cache.clear()
    fun close() {
        closed = true
        invalidate()
        handler.removeCallbacksAndMessages(null)
        recognizer.close()
    }
}

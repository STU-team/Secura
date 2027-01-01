package com.stuteam.secura.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.Display
import androidx.annotation.RequiresApi
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.ScreenRect

/** 仅本轮授权。首页识别底栏，字号课确认选中「我」后才裁取固定菜单列。 */
@RequiresApi(30)
internal class WechatTabReader(private val service: AccessibilityService, private val refresh: () -> Unit) {
    private val reader = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    private var words = emptyList<PageNode>()
    private var lastRead = -5000L
    private var expires = 0L
    var currentMenu: WechatTabs.Menu? = null
        private set

    fun windowChanged(pkg: String, name: String) {
        val fromDisplay = currentMenu == WechatTabs.Menu.DISPLAY &&
            SystemClock.elapsedRealtime() < verifiedFontUntil
        fontEditor = pkg == "com.tencent.mm" && name == "com.tencent.mm.ui.vas.VASCommonActivity" &&
            (fromDisplay || fontEditor && fontWindowId == service.rootInActiveWindow?.windowId)
        fontWindowId = if (fontEditor) service.rootInActiveWindow?.windowId else null
        verifiedFontUntil = 0L
        invalidate()
        currentMenu = if (pkg != "com.tencent.mm") null else when (name) {
            "com.tencent.mm.plugin.setting.ui.setting_new.MainSettingsUI" -> WechatTabs.Menu.NEW_SETTINGS
            "com.tencent.mm.plugin.setting.ui.setting_new.CommonSettingsUI" -> WechatTabs.Menu.DISPLAY
            "com.tencent.mm.plugin.setting.ui.setting.SettingsUI" -> WechatTabs.Menu.SETTINGS
            "com.tencent.mm.plugin.setting.ui.setting.SettingsAboutSystemUI",
            "com.tencent.mm.plugin.setting.ui.setting_new.SettingsAboutSystemUI",
            "com.tencent.mm.plugin.setting.ui.setting_new.GeneralSettingsUI" -> WechatTabs.Menu.GENERAL
            else -> null
        }
    }

    private var fontEditor = false
    private var fontWindowId: Int? = null
    private var verifiedFontUntil = 0L
    private var anchors = emptyMap<String, Int>()
    private var selectedContacts = false
    private var selectedMe = false
    private var busy = false
    private var closed = false
    private var epoch = 0
    private var key = ""

    fun invalidate() {
        anchors = emptyMap()
        epoch++
        selectedContacts = false
        selectedMe = false
        words = emptyList()
        expires = 0
    }

    fun close() {
        closed = true
        invalidate()
        reader.close()
    }

    // 微信选中态为绿色，单字「我」在浅底上容易漏识别。仅处理底栏的颜色。
    private fun boost(strip: Bitmap): Bitmap {
        val w = strip.width
        val h = strip.height
        val px = IntArray(w * h)
        strip.getPixels(px, 0, w, 0, 0, w, h)
        val backgrounds = IntArray(4) { col ->
            android.graphics.Color.red(px[h / 2 * w + col * w / 4 + w / 20])
        }
        for (i in px.indices) {
            val p = px[i]
            val green = android.graphics.Color.green(p)
            val red = android.graphics.Color.red(p)
            val col = (i % w) * 4 / w
            val bg = backgrounds[col]
            if (green > red + 36 && green > android.graphics.Color.blue(p) + 20) {
                px[i] = android.graphics.Color.BLACK
            } else if (bg in 72..155) {
                val value = ((red - 16) * 255 / (bg - 16)).coerceIn(0, 255)
                px[i] = android.graphics.Color.rgb(value, value, value)
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun selectedColumn(strip: Bitmap): Int {
        val w = strip.width
        val h = strip.height
        val selected = (0..3).filter { col ->
            var green = 0
            val center = (2 * col + 1) * w / 8
            for (y in h / 6 until h * 2 / 3 step 2) {
                for (x in center - w / 24 until center + w / 24 step 2) {
                    val p = strip.getPixel(x, y)
                    val g = android.graphics.Color.green(p)
                    if (g > android.graphics.Color.red(p) + 40 &&
                        g > android.graphics.Color.blue(p) + 20) green++
                }
            }
            green > w / 10
        }
        return selected.singleOrNull() ?: -1
    }

    private fun foreground() = service.rootInActiveWindow?.let {
        it.packageName?.toString() == "com.tencent.mm" && !it.isPassword
    } == true

    fun read(step: String, width: Int, height: Int, searchContacts: Boolean = false): List<PageNode> {
        if (closed || step !in WechatTabs.steps || width >= height || !foreground()) {
            invalidate()
            return emptyList()
        }
        val editor = fontEditor && fontWindowId != null && fontWindowId == service.rootInActiveWindow?.windowId &&
            step in setOf("wx_font_size_font", "wx_font_size_adjust", "wx_font_size_save")
        val font = step == "wx_font_size_me" || step == "wx_font_size_settings"
        val fixed = currentMenu?.takeIf { step.startsWith("wx_font_size_") }
        if (!editor && !font && fixed == null && step.startsWith("wx_font_size_")) return emptyList()
        val frame = "${fixed?.name ?: if (editor) "editor" else if (font) "font" else step}/$width/$height"
        if (key != frame) {
            invalidate()
            key = frame
        }
        val now = SystemClock.elapsedRealtime()
        if (now >= expires) words = emptyList()
        if (busy || now - lastRead < 950) return words
        busy = true
        lastRead = now
        val ticket = epoch
        val stripTop = height - width / 7
        var top = stripTop
        var left = 0
        var track: WechatFontTrack.Reading? = null
        var search: ScreenRect? = null
        var active = -1
        var menu = false
        val zoom = if (width <= 1080) 2 else 1
        val callback = object : AccessibilityService.TakeScreenshotCallback {
            override fun onFailure(errorCode: Int) { busy = false }
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                val strip = try {
                    if (closed || ticket != epoch || !foreground()) null else runCatching {
                        val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                            ?: return@runCatching null
                        try {
                            if (hw.width != width || hw.height != height) return@runCatching null
                            fun crop(x: Int, y: Int, w: Int, h: Int): Bitmap {
                                val part = Bitmap.createBitmap(hw, x, y, w, h)
                                return try { checkNotNull(part.copy(Bitmap.Config.ARGB_8888, false)) }
                                    finally { part.recycle() }
                            }
                            if (editor) {
                                // OCR 仅接收顶部；底部只算亮度，不把预览区送入识别器。
                                menu = true
                                top = 0
                                val h = minOf(width / 2, height / 5)
                                val bottom = crop(0, height - h, width, h)
                                val px = IntArray(width * h)
                                try { bottom.getPixels(px, 0, width, 0, 0, width, h) }
                                finally { bottom.recycle() }
                                for (i in px.indices) px[i] = (px[i] ushr 8) and 255
                                track = WechatFontTrack.detect(width, h, height - h, px)
                                return@runCatching crop(0, 0, width, minOf(width / 4, height / 8))
                            }
                            if (fixed != null) {
                                menu = true
                                left = width / 36
                                top = height / 9
                                return@runCatching crop(left, top, width * 45 / 100, height * 8 / 10)
                            }
                            val nav = crop(0, stripTop, width, height - stripTop)
                            active = selectedColumn(nav)
                            if (searchContacts && selectedContacts && active == 1 && now < expires) {
                                // 蒙版已显示时，只在上次高亮框内复核图形，排除描边和灰色背景。
                                val old = words.singleOrNull { it.desc == "搜索" }?.bounds
                                val inset = width / 70
                                val x = old?.let { it.left + inset } ?: (width * 2 / 3)
                                val y = old?.let { it.top + inset } ?: (width / 12)
                                val right = old?.let { it.right - inset } ?: width
                                val bottom = old?.let { it.bottom - inset } ?: (y + width / 6)
                                val part = crop(x, y, right - x, bottom - y)
                                try {
                                    val px = IntArray(part.width * part.height)
                                    part.getPixels(px, 0, part.width, 0, 0, part.width, part.height)
                                    search = ContactSearchIcon.find(px, part.width, part.height, x, y, width)
                                } finally { part.recycle() }
                            }
                            if (font && selectedMe && active == 3 && now < expires) {
                                nav.recycle()
                                menu = true
                                left = width / 9
                                top = height * 3 / 10
                                crop(left, top, width * 2 / 5, height * 62 / 100)
                            } else try { boost(nav) } finally { nav.recycle() }
                        } finally { hw.recycle() }
                    }.getOrNull()
                } finally { result.hardwareBuffer.close() }
                if (strip == null) { busy = false; return }
                try {
                    val scaled = if (menu) Bitmap.createScaledBitmap(strip, strip.width * zoom, strip.height * zoom, true)
                    else {
                        // 分开文字和图标，避免底部手势横条粘连文字。两种大小的识别结果按列合并。
                        val lines = Bitmap.createBitmap(width * 3, strip.height * 6, Bitmap.Config.ARGB_8888)
                        lines.eraseColor(android.graphics.Color.WHITE)
                        val canvas = android.graphics.Canvas(lines)
                        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                        canvas.drawBitmap(strip, null, android.graphics.Rect(0, 0, width * zoom, strip.height * zoom), paint)
                        val band = android.graphics.Rect(0, strip.height * 3 / 5, width, strip.height * 9 / 10)
                        canvas.drawBitmap(strip, band, android.graphics.Rect(0, strip.height * 4,
                            width * 3, strip.height * 4 + band.height() * 3), paint)
                        lines
                    }
                    if (scaled !== strip) strip.recycle()
                    reader.process(InputImage.fromBitmap(scaled, 0)).addOnCompleteListener { task ->
                        scaled.recycle()
                        busy = false
                        if (closed || ticket != epoch || !foreground()) return@addOnCompleteListener
                        val allowed = if (editor) setOf("字体大小", "完成")
                            else if (fixed != null) fixed.anchors + fixed.target
                            else if (menu) WechatTabs.menuLabels else WechatTabs.labels.toSet()
                        val candidates = if (!task.isSuccessful) emptyList() else
                            task.result.textBlocks.flatMap { it.lines }.flatMap { line ->
                                val clean = line.text.filterNot { it.isWhitespace() }
                                if (clean in allowed) listOf(clean to line.boundingBox)
                                else line.elements.map { it.text to it.boundingBox }
                            }.mapNotNull { line ->
                                val label = line.first
                                val r = line.second ?: return@mapNotNull null
                                if (label !in allowed) return@mapNotNull null
                                val h = height - top
                                val second = !menu && r.top >= h * 4
                                val factor = if (second) 3 else zoom
                                val dy = if (second) h * 4 else 0
                                val y = if (second) top + h * 3 / 5 else top
                                PageNode(label, "", false, ScreenRect(left + r.left / factor, y + (r.top - dy) / factor,
                                    left + r.right / factor, y + (r.bottom - dy) / factor))
                            }
                        if (editor) {
                            if (fontWindowId != service.rootInActiveWindow?.windowId) return@addOnCompleteListener
                            val found = WechatFontTrack.nodes(candidates, track, width)
                            // 框线偶尔遮住「完成」。仅同窗、同标题、同档位时保留一帧，不延长缓存。
                            if (found.isEmpty() && candidates.singleOrNull()?.text == "字体大小" &&
                                track != null && words.lastOrNull()?.rangeCurrent == track?.index?.toDouble() &&
                                words.lastOrNull()?.bounds == track?.bounds && SystemClock.elapsedRealtime() < expires)
                                return@addOnCompleteListener
                            words = found
                        } else if (fixed != null) {
                            val found = WechatTabs.settings(candidates, fixed, width, height)
                            // 描边可能遮住短文字。锚点原位不动时仅沿用到原缓存到期，不能无限续期。
                            if (found.isEmpty() && candidates.none { it.text == fixed.target } &&
                                words.size == 2 && words.last().text == fixed.target &&
                                anchors.size >= 2 && anchors.all { (label, y) ->
                                    candidates.singleOrNull { it.text == label }?.let {
                                        kotlin.math.abs(it.bounds.top - y) <= 6
                                    } == true
                                } && SystemClock.elapsedRealtime() < expires) {
                                return@addOnCompleteListener
                            }
                            anchors = candidates.filter { it.text in fixed.anchors }.associate { it.text to it.bounds.top }
                            if (fixed == WechatTabs.Menu.DISPLAY && found.isNotEmpty())
                                verifiedFontUntil = SystemClock.elapsedRealtime() + 3000
                            words = found
                        } else if (menu) {
                            words = WechatTabs.profile(candidates, width, height)
                            selectedMe = words.isNotEmpty()
                        } else {
                            words = WechatTabs.match(candidates.distinctBy { it.text to (it.bounds.left * 4 / width) }, width, height)
                                .mapIndexed { index, node -> node.copy(selected = index == active) }
                            selectedMe = active == 3 && words.isNotEmpty()
                            selectedContacts = active == 1 && words.isNotEmpty()
                            if (searchContacts && selectedContacts) search?.let { words = words + PageNode("", "搜索", true, it) }
                        }
                        expires = SystemClock.elapsedRealtime() + 2500
                        refresh()
                    }
                } catch (_: RuntimeException) {
                    strip.recycle()
                    busy = false
                }
            }
        }
        try { service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor, callback) }
        catch (_: RuntimeException) { busy = false }
        return words
    }
}

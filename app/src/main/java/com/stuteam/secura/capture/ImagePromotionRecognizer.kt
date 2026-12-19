package com.stuteam.secura.capture

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.view.Display
import androidx.annotation.RequiresApi
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.stuteam.secura.recognize.GuideStep
import com.stuteam.secura.recognize.PageNode
import com.stuteam.secura.recognize.PromotionEvidenceDetector
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.RecognitionResult
import com.stuteam.secura.recognize.RiskLevel
import com.stuteam.secura.recognize.SceneType
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** 护航时的离线图片推广识别；画面与识别出的原文仅在内存中使用。 */
@RequiresApi(Build.VERSION_CODES.R)
internal class ImagePromotionRecognizer(private val service: AccessibilityService) {

    private val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    private val executor = Executors.newSingleThreadExecutor()
    private var closed = false
    private var processing = false

    fun capture(previous: RecognitionResult?, structuredNodes: List<PageNode>, onCaptured: () -> Unit,
                onResult: (Result<RecognitionResult?>) -> Unit) {
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, service.mainExecutor,
                object : AccessibilityService.TakeScreenshotCallback {
                    override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                        onCaptured()
                        if (closed) {
                            screenshot.hardwareBuffer.close()
                            onResult(Result.failure(IllegalStateException("OCR closed")))
                            return
                        }
                        val bitmap = runCatching {
                            val hardware = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                            try {
                                hardware?.copy(Bitmap.Config.ARGB_8888, false)
                            } finally {
                                hardware?.recycle()
                            }
                        }.getOrNull()
                        screenshot.hardwareBuffer.close()
                        if (bitmap == null) {
                            onResult(Result.failure(IllegalStateException("Screenshot unavailable")))
                            return
                        }
                        processing = true

                        recognizer.process(InputImage.fromBitmap(bitmap, 0))
                            .addOnCompleteListener(executor) { task ->
                                val result = try {
                                    runCatching {
                                        if (!task.isSuccessful) throw task.exception ?: IllegalStateException("OCR failed")
                                        val lines = task.result.textBlocks.flatMap { it.lines }
                                        val evidence = lines.mapNotNull { line ->
                                            line.boundingBox?.let { VisualLine(line.text, it) }
                                        }
                                        findPromotion(bitmap, evidence, previous, structuredNodes)
                                    }
                                } finally {
                                    bitmap.recycle()
                                }
                                service.mainExecutor.execute {
                                    processing = false
                                    if (closed) executor.shutdown()
                                    onResult(result)
                                }
                            }
                    }

                    override fun onFailure(errorCode: Int) {
                        onCaptured()
                        onResult(Result.failure(IllegalStateException("Screenshot error $errorCode")))
                    }
                })
        } catch (error: Exception) {
            onCaptured()
            onResult(Result.failure(error))
        }
    }

    fun close() {
        closed = true
        recognizer.close()
        if (!processing) executor.shutdown()
    }

    private data class VisualLine(val text: String, val bounds: Rect)

    private fun findPromotion(
        bitmap: Bitmap, lines: List<VisualLine>, previous: RecognitionResult?,
        structuredNodes: List<PageNode>
    ): RecognitionResult? {
        val previousTarget = previous?.steps?.firstOrNull()?.targetRect
            ?.takeIf { it.size == 4 }?.let { Rect(it[0], it[1], it[2], it[3]) }
        val visualNodes = lines.map { line ->
            val bounds = line.bounds
            PageNode(line.text, "", false, ScreenRect(bounds.left, bounds.top, bounds.right, bounds.bottom))
        }
        val evidence = PromotionEvidenceDetector.detect(visualNodes + structuredNodes)
        if (evidence == null) {
            return if (previousTarget != null && findVisualClose(bitmap, null, previousTarget) != null) {
                previous
            } else null
        }

        // 优先给出有明确语义的真实控件，图片文字或图标只作为补充。
        val actualTargets = PromotionEvidenceDetector.closeTargets(structuredNodes, evidence)
        val visualTextTargets = PromotionEvidenceDetector.closeTargets(
            visualNodes.filter { it.text.trim().length > 1 }.map { it.copy(clickable = true) }, evidence
        )
        val candidates = if (actualTargets.isNotEmpty()) actualTargets else visualTextTargets
        val target = when {
            candidates.size > 1 -> null
            candidates.size == 1 -> candidates.single().let { Rect(it.left, it.top, it.right, it.bottom) }
            else -> findVisualClose(bitmap, evidence, previousTarget)
        }
        val title = if (evidence.reward) "奖励推广页面" else "广告页面"
        val speak = if (evidence.reward) "疑似奖励推广，请先关闭。" else "疑似广告页面，请先关闭。"
        val steps = target?.let {
            listOf(GuideStep(0, "点这里关闭推广", intArrayOf(it.left, it.top, it.right, it.bottom)))
        }.orEmpty()
        return RecognitionResult(
            SceneType.AD, if (evidence.reward) RiskLevel.MEDIUM else RiskLevel.LOW,
            if (target != null) 0.75f else 0.65f, title, speak, steps
        )
    }

    /**
     * 从推广操作文案下方、中轴附近寻找唯一的浅色交叉图标。
     * 对角线必须同时高于附近水平和垂直方向的亮度，含糊时不提供坐标。
     */
    private fun findVisualClose(bitmap: Bitmap, evidence: PromotionEvidenceDetector.Evidence?, previousTarget: Rect?): Rect? {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val scale = width / 720f
        val radii = listOf(7, 9, 11, 13, 15).map { max(3, (it * scale).roundToInt()) }.distinct()
        val margin = radii.max() + 2
        fun brightness(x: Int, y: Int): Int {
            val color = pixels[y * width + x]
            return ((color shr 16 and 255) * 77 + (color shr 8 and 255) * 150 + (color and 255) * 29) shr 8
        }

        fun peak(x: Int, y: Int): Int {
            var result = 0
            for (dy in -1..1) for (dx in -1..1) {
                result = max(result, brightness(x + dx, y + dy))
            }
            return result
        }

        fun score(x: Int, y: Int, radius: Int): Float {
            val half = max(2, radius / 2)
            fun arm(dx: Int, dy: Int): Float =
                (peak(x + dx * half, y + dy * half) +
                    peak(x + dx * radius, y + dy * radius)) / 2f
            val weakest = minOf(peak(x, y).toFloat(), arm(1, 1), arm(1, -1), arm(-1, 1), arm(-1, -1))
            fun axis(distance: Int): Int = brightness(x + distance, y) + brightness(x - distance, y) +
                brightness(x, y + distance) + brightness(x, y - distance)
            return weakest - (axis(half) + axis(radius)) / 8f
        }

        // 已高亮的叉号位于透明区域，直接核对其附近像素，不移动已确认的坐标。
        if (previousTarget != null) {
            val cx = previousTarget.centerX()
            val cy = previousTarget.centerY()
            if (cx in (margin + 4)..(width - margin - 5) && cy in (margin + 4)..(height - margin - 5)) {
                for (dy in -4..4 step 2) for (dx in -4..4 step 2) {
                    if (radii.maxOf { score(cx + dx, cy + dy, it) } >= 30f) return previousTarget
                }
            }
        }
        if (evidence == null) return null
        val action = evidence.action
        val marker = evidence.marker
        val center = (action.left + action.right) / 2
        val searchBottom = Rect(
            center - (width * 0.11).toInt(),
            action.bottom + (height * 0.025).toInt(),
            center + (width * 0.11).toInt(),
            min((height * 0.90).toInt(), action.bottom + (height * 0.24).toInt())
        )
        val header = min(marker.top, action.top)
        val searchTop = Rect(
            max((width * 0.67).toInt(), marker.right - (width * 0.18).toInt()),
            max((height * 0.04).toInt(), header - (height * 0.22).toInt()),
            (width * 0.97).toInt(),
            min(action.top, header + (height * 0.05).toInt())
        )
        data class Candidate(val x: Int, val y: Int, val score: Float)
        val candidates = mutableListOf<Candidate>()
        val step = max(2, (3 * scale).roundToInt())
        for ((region, threshold) in listOf(searchBottom to 36f, searchTop to 44f)) {
            if (!region.intersect(margin, margin, width - margin - 1, height - margin - 1)) continue
            for (y in region.top..region.bottom step step) for (x in region.left..region.right step step) {
                val best = radii.maxOf { score(x, y, it) }
                if (best >= threshold) candidates.add(Candidate(x, y, best))
            }
        }
        val strongest = candidates.maxByOrNull { it.score } ?: return null
        val separation = max(12, (28 * scale).roundToInt())
        if (candidates.any { candidate ->
                (abs(candidate.x - strongest.x) > separation || abs(candidate.y - strongest.y) > separation) &&
                    candidate.score >= strongest.score * 0.72f
            }
        ) return null

        val radius = max(13, (26 * scale).roundToInt())
        return Rect(strongest.x - radius, strongest.y - radius,
            strongest.x + radius, strongest.y + radius)
    }
}

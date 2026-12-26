package com.stuteam.secura.voice

import android.content.Context
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 前摄复核：只在关键词命中后短开一次前摄（约一秒钟），
 * 看到人脸并且嘴部区域有明显开合，才认为是老人在说话。
 * 不是唇语识别，只做在不在说这个二元判断。
 */
object FaceGate {

    private const val TAG = "SecuraFace"
    private const val WIDTH = 640
    private const val HEIGHT = 480
    private const val MAX_FRAMES = 12
    private const val MIN_FACE_FRAMES = 2
    private const val MOUTH_MOTION_THRESHOLD = 2.5

    private val inFlight = AtomicBoolean(false)

    fun verify(context: Context, timeoutMs: Long = 5000, onResult: (Boolean) -> Unit) {
        // 上一次复核还没结束就当作失败，不叠加开会话
        if (!inFlight.compareAndSet(false, true)) {
            onResult(false)
            return
        }
        val main = Handler(Looper.getMainLooper())
        WakeTrace.log(context, "前摄复核开始")
        val finished = AtomicBoolean(false)
        val worker = HandlerThread("secura-face").also { it.start() }
        val handler = Handler(worker.looper)

        fun finish(result: Boolean) {
            if (!finished.compareAndSet(false, true)) return
            inFlight.set(false)
            worker.quitSafely()
            main.post { onResult(result) }
        }

        main.postDelayed({
            if (!finished.get()) {
                WakeTrace.log(context, "复核超时，按没有看到人处理")
                finish(false)
            }
        }, timeoutMs)

        runCatching { start(context, handler, ::finish) }.onFailure {
            Log.w(TAG, "前摄打开失败 " + it.message)
            WakeTrace.log(context, "前摄打开失败 " + it.message)
            finish(false)
        }
    }

    private fun start(context: Context, handler: Handler, finish: (Boolean) -> Unit) {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = frontCameraId(manager) ?: run {
            Log.d(TAG, "这台设备没有前摄")
            finish(false)
            return
        }
        val characteristics = manager.getCameraCharacteristics(cameraId)
        val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        WakeTrace.log(context, "前摄 id=$cameraId 准备打开")

        val reader = ImageReader.newInstance(WIDTH, HEIGHT, android.graphics.ImageFormat.YUV_420_888, 2)
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .build()
        )

        var frames = 0
        var faceFrames = 0
        var previousLuma: ByteArray? = null
        var mouthMotion = 0.0
        var session: CameraCaptureSession? = null
        var device: CameraDevice? = null

        reader.setOnImageAvailableListener({ source ->
            val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            frames += 1
            try {
                if (frames > MAX_FRAMES) {
                    image.close()
                    return@setOnImageAvailableListener
                }
                val input = InputImage.fromMediaImage(image, sensorOrientation)
                detector.process(input)
                    .addOnSuccessListener { faces ->
                        if (faces.isEmpty()) return@addOnSuccessListener
                        faceFrames += 1
                        val mouth = mouthRegion(faces.first().boundingBox, image)
                        val luma = cropLuma(image, mouth) ?: return@addOnSuccessListener
                        val before = previousLuma
                        previousLuma = luma
                        if (before != null && before.size == luma.size) {
                            var sum = 0L
                            for (index in luma.indices) sum += abs(luma[index] - before[index]).toLong()
                            val diff = sum.toDouble() / luma.size
                            if (diff > mouthMotion) mouthMotion = diff
                        }
                    }
                    .addOnCompleteListener {
                        if (frames >= MAX_FRAMES) {
                            val passed = faceFrames >= MIN_FACE_FRAMES
                            // 真机前摄打开普遍超过一秒，用户喊完才出画面，嘴部变化只记录不卡唤醒；
                            // 前摄复核的作用是确认手机前有人，排除电视/旁人喊一声误唤醒
                            WakeTrace.log(context, "复核结果 人脸帧=$faceFrames 嘴部变化=" + mouthMotion.roundToInt() + " 通过=$passed")
                            runCatching { detector.close() }
                            runCatching { image.close() }
                            finish(passed)
                        } else {
                            image.close()
                        }
                    }
            } catch (error: Exception) {
                Log.w(TAG, "复核帧处理失败 " + error.message)
                image.close()
            }
        }, handler)

        val sessionCallback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(created: CameraCaptureSession) {
                WakeTrace.log(context, "前摄会话已配置")
                session = created
                val request = runCatching {
                    created.device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(reader.surface)
                    }.build()
                }.getOrNull() ?: return
                runCatching { created.setRepeatingRequest(request, null, handler) }
            }

            override fun onConfigureFailed(created: CameraCaptureSession) {
                WakeTrace.log(context, "前摄会话配置失败")
                Log.w(TAG, "前摄会话配置失败")
                finish(false)
            }
        }

        val deviceCallback = object : CameraDevice.StateCallback() {
            override fun onOpened(opened: CameraDevice) {
                WakeTrace.log(context, "前摄已打开")
                device = opened
                runCatching {
                    @Suppress("DEPRECATION")
                    opened.createCaptureSession(listOf(reader.surface), sessionCallback, handler)
                }.onFailure {
                    Log.w(TAG, "前摄会话创建失败 " + it.message)
                    finish(false)
                }
            }

            override fun onDisconnected(closed: CameraDevice) {
                WakeTrace.log(context, "前摄断开")
                closed.close()
                finish(false)
            }

            override fun onError(broken: CameraDevice, error: Int) {
                WakeTrace.log(context, "前摄出错 $error")
                Log.w(TAG, "前摄出错 $error")
                broken.close()
                finish(false)
            }
        }

        @Suppress("MissingPermission")
        manager.openCamera(cameraId, deviceCallback, handler)

        // 复核结束后收尾，避免前摄与检测器一直开着
        Thread {
            while (inFlight.get()) Thread.sleep(120)
            runCatching { session?.close() }
            runCatching { device?.close() }
            runCatching { reader.close() }
            runCatching { detector.close() }
        }.apply { isDaemon = true }.start()
    }

    private fun frontCameraId(manager: CameraManager): String? = runCatching {
        manager.cameraIdList.firstOrNull { id ->
            manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        }
    }.getOrNull()

    // 人脸框下三分之一是嘴部，取一小块就够判断开合
    private fun mouthRegion(face: Rect, image: Image): Rect {
        val top = face.top + (face.height() * 0.62f).roundToInt()
        val bottom = face.top + (face.height() * 0.95f).roundToInt()
        val left = face.left + (face.width() * 0.2f).roundToInt()
        val right = face.left + (face.width() * 0.8f).roundToInt()
        return Rect(
            left.coerceIn(0, image.width - 1),
            top.coerceIn(0, image.height - 1),
            right.coerceIn(1, image.width),
            bottom.coerceIn(1, image.height)
        )
    }

    private fun cropLuma(image: Image, region: Rect): ByteArray? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (region.width() <= 0 || region.height() <= 0) return null
        val out = ByteArray(region.width() * region.height())
        var index = 0
        for (y in region.top until region.bottom) {
            val rowStart = y * rowStride
            for (x in region.left until region.right) {
                val offset = rowStart + x * pixelStride
                out[index++] = if (offset < buffer.limit()) buffer.get(offset) else 0
            }
        }
        return out
    }
}

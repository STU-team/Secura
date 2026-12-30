package com.stuteam.secura.usageguide

import android.content.Context
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.TextView

/** 在安引内核对系统公开的状态，不枚举通知，不读取控制中心内容，不替用户开关。 */
internal class QuickControlsPractice(private val context: Context, private val label: TextView) {
    private val handler = Handler(Looper.getMainLooper())
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val torches = mutableMapOf<String, Boolean>()
    private var registered = false
    private var running = false
    private var firstBrightness: Pair<Int, Float>? = null
    private var firstVolume: Int? = null
    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torches[cameraId] = enabled
            if (running) update()
        }
        override fun onTorchModeUnavailable(cameraId: String) {
            torches.remove(cameraId)
        }
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (!running) return
            update()
            handler.postDelayed(this, 750L)
        }
    }

    fun start() {
        if (running) return
        running = true
        if (firstBrightness == null) firstBrightness = brightness()
        if (firstVolume == null) firstVolume = volume()
        registered = runCatching { cameras.registerTorchCallback(callback, handler) }.isSuccess
        refresh.run()
    }

    fun stop() {
        running = false
        handler.removeCallbacks(refresh)
        if (registered) runCatching { cameras.unregisterTorchCallback(callback) }
        registered = false
        torches.clear()
    }

    private fun volume() = runCatching { audio.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrNull()

    private fun brightness() = runCatching {
        val resolver = context.contentResolver
        val mode = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE)
        val key = if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            "screen_auto_brightness_adj" else Settings.System.SCREEN_BRIGHTNESS
        mode to Settings.System.getFloat(resolver, key)
    }.getOrNull()

    private fun update() {
        val torch = when {
            torches.values.any { it } -> "已打开，用完请关掉"
            torches.isEmpty() -> "请看图标确认开关"
            else -> "已关闭"
        }
        val b = brightness()
        val start = firstBrightness
        val light = when {
            b == null || start == null || b.first != start.first -> "请看屏幕确认"
            b.second > start.second -> "已调亮"
            b.second < start.second -> "已调暗"
            else -> "与开始时相同"
        }
        val v = volume()
        val sound = if (v == null) "请看音量条确认" else
            "当前第 ${v} 档" + (firstVolume?.let { "（原来第 ${it} 档）" } ?: "")
        val text = "① 从屏幕顶端下拉两次，点手电筒。\n手电筒：$torch\n\n" +
            "② 左右拖动亮度条，再收起面板。\n亮度：$light\n\n" +
            "③ 在声音设置里调媒体音量，再返回。\n媒体音量：$sound"
        if (label.text != text) label.text = text
    }
}

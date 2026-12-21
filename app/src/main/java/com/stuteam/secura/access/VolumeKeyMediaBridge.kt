package com.stuteam.secura.access

import android.content.Context
import android.media.AudioManager
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.stuteam.secura.voice.WakeTrace

/**
 * 不依赖无障碍按键过滤的音量键通道：注册远程音量会话接管音量键。
 * 注意必须设置 MediaSession.Callback，否则 Android 11 的 dispatchAdjustVolume
 * 只会投递到回调 Handler，VolumeProvider 收不到 onAdjustVolume。
 * 系统回调 ADJUST_LOWER(-1) 后开始计时，按住满 0.5 秒触发引导；
 * 松开时回调 ADJUST_SAME(0)，没满 0.5 秒则按普通短按照常调音量。
 */
class VolumeKeyMediaBridge(
    private val context: Context,
    private val trigger: VolumeKeyTrigger
) {
    private val main = Handler(Looper.getMainLooper())
    private val session = MediaSession(context, "SecuraVolume")
    private var pressed = false
    private var fired = false
    private var downAt = 0L

    private val longPressRunnable = Runnable {
        if (pressed) fireLongPress()
    }

    private val provider = object : VolumeProvider(
        VOLUME_CONTROL_ABSOLUTE,
        100,
        context.getSystemService(AudioManager::class.java)?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 50
    ) {
        override fun onSetVolumeTo(volume: Int) {
            WakeTrace.log(context, "remote volume set=$volume")
            context.getSystemService(AudioManager::class.java)?.setStreamVolume(
                AudioManager.STREAM_MUSIC,
                volume.coerceIn(0, 100),
                0
            )
        }

        override fun onAdjustVolume(direction: Int) {
            WakeTrace.log(context, "remote volume dir=$direction pressed=$pressed fired=$fired dt=" + (System.currentTimeMillis() - downAt))
            when (direction) {
                AudioManager.ADJUST_LOWER -> onVolumeDown()
                AudioManager.ADJUST_RAISE -> adjust(AudioManager.ADJUST_RAISE)
                AudioManager.ADJUST_SAME -> onVolumeUp()
                else -> adjust(direction)
            }
        }
    }

    init {
        // Android 11 起音量键回调会先投递到 MediaSession.Callback 的 Handler，
        // 没有设置 Callback 时 VolumeProvider 不会被调用
        session.setCallback(object : MediaSession.Callback() {})
        session.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS)
        session.setPlaybackToRemote(provider)
        session.setPlaybackState(
            PlaybackState.Builder()
                .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .setActions(PlaybackState.ACTION_PLAY_PAUSE)
                .build()
        )
        session.isActive = true
        WakeTrace.log(context, "remote volume bridge init active=" + session.isActive)
    }

    private fun onVolumeDown() {
        val now = System.currentTimeMillis()
        if (!pressed) {
            pressed = true
            fired = false
            downAt = now
            main.removeCallbacks(longPressRunnable)
            main.postDelayed(longPressRunnable, HOLD_MS)
        } else if (!fired && now - downAt >= HOLD_MS) {
            // 长按会在满 0.5 秒后继续收到重复回调，或由定时器兜底触发
            fireLongPress()
        }
    }

    private fun onVolumeUp() {
        if (!pressed) return
        pressed = false
        main.removeCallbacks(longPressRunnable)
        if (fired) {
            fired = false
            return
        }
        adjust(AudioManager.ADJUST_LOWER)
    }

    private fun fireLongPress() {
        if (fired || !pressed) return
        fired = true
        WakeTrace.log(context, "volume long press wake")
        trigger.onLongPress()
    }

    private fun adjust(direction: Int) {
        runCatching {
            context.getSystemService(AudioManager::class.java)?.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                direction,
                AudioManager.FLAG_SHOW_UI
            )
        }
    }

    fun release() {
        main.removeCallbacks(longPressRunnable)
        session.isActive = false
        session.release()
    }

    private companion object {
        const val TAG = "Secura"
        const val HOLD_MS = 500L
    }
}
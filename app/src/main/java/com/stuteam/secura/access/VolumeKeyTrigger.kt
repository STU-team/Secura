package com.stuteam.secura.access

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import com.stuteam.secura.guard.GuardController

/** 音量下键长按唤起，短按照旧调音量，触发后把音量恢复原值 */
class VolumeKeyTrigger(private val context: Context) {

    private var pressedAt = 0L
    private var tracking = false
    private var volumeOnPress = -1

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    pressedAt = SystemClock.uptimeMillis()
                    tracking = true
                    volumeOnPress = audio()?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
                }
                false
            }

            KeyEvent.ACTION_UP -> {
                if (!tracking) return false
                tracking = false
                val held = SystemClock.uptimeMillis() - pressedAt
                if (held >= HOLD_MS) {
                    restoreVolume()
                    // 正在引导时再长按一次就是收起，避免误唤醒后关不掉
                    GuardController.toggle(GuardController.Trigger.VOLUME_KEY)
                    true
                } else {
                    false
                }
            }

            else -> false
        }
    }

    private fun audio(): AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private fun restoreVolume() {
        val manager = audio() ?: return
        if (volumeOnPress < 0) return
        runCatching { manager.setStreamVolume(AudioManager.STREAM_MUSIC, volumeOnPress, 0) }
        volumeOnPress = -1
    }

    private companion object {
        const val HOLD_MS = 500L
    }
}

package com.stuteam.secura.access

import android.content.Context
import android.media.AudioManager
import android.util.Log
import android.view.KeyEvent
import com.stuteam.secura.guard.GuardController

/** 短按调音量，长按切换护航。同一次按键的按下、重复和松开统一处理。 */
class VolumeKeyTrigger(private val context: Context) {

    private var pressedAt = 0L
    private var tracking = false

    fun onLongPress() {
        Log.d("Secura", "volume key long press wake")
        GuardController.toggle(GuardController.Trigger.VOLUME_KEY)
    }

    fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        Log.d("Secura", "volume key action=" + event.action + " repeat=" + event.repeatCount + " hold=" + (event.eventTime - pressedAt))
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    pressedAt = event.eventTime
                    tracking = true
                }
                tracking
            }

            KeyEvent.ACTION_UP -> {
                if (!tracking) return false
                tracking = false
                if (!event.isCanceled) {
                    if (event.eventTime - pressedAt >= HOLD_MS) {
                        onLongPress()
                    } else {
                        context.getSystemService(AudioManager::class.java)?.adjustSuggestedStreamVolume(
                            AudioManager.ADJUST_LOWER,
                            AudioManager.STREAM_MUSIC,
                            AudioManager.FLAG_SHOW_UI
                        )
                    }
                }
                true
            }

            else -> false
        }
    }

    private companion object {
        const val HOLD_MS = 500L
    }
}

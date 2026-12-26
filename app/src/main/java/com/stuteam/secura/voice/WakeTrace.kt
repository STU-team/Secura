package com.stuteam.secura.voice

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 真机排查用轻量日志：同时写 logcat 和 files/wake_trace.log，方便 adb run-as 直接读 */
object WakeTrace {
    private const val TAG = "SecuraWake"
    private val format = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun log(context: Context, message: String) {
        Log.d(TAG, message)
        runCatching {
            val file = File(context.filesDir, "wake_trace.log")
            if (file.length() > 96 * 1024) file.writeText("")
            file.appendText(format.format(Date()) + " " + message + "\n")
        }
    }
}
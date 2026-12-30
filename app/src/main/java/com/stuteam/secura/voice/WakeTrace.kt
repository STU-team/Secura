package com.stuteam.secura.voice

import android.content.Context
import android.util.Log
import com.stuteam.secura.flow.learning.FunnelPrivacy
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 真机排查用轻量日志：同时写 logcat 和 files/wake_trace.log，方便 adb run-as 直接读。 */
object WakeTrace {
    private const val TAG = "SecuraWake"
    private val format = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun log(context: Context, message: String) {
        // C-23：日志落盘/打印前统一掩码手机号、验证码、密码等，避免敏感文本进入日志文件。
        val safe = FunnelPrivacy.redact(message)
        Log.d(TAG, safe)
        runCatching {
            val file = File(context.filesDir, "wake_trace.log")
            if (file.length() > 96 * 1024) file.writeText("")
            file.appendText(format.format(Date()) + " " + safe + "\n")
        }
    }
}
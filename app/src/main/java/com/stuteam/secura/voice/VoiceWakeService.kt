package com.stuteam.secura.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.stuteam.secura.MainActivity
import com.stuteam.secura.R
import com.stuteam.secura.guard.GuardController

/**
 * 语音唤醒：常驻前台服务，麦克风听「安引」，命中后短开前摄复核，两项都对上才唤起引导。
 * 关掉这个服务，麦克风与前摄都不会再启动。
 */
class VoiceWakeService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private var engine: KeywordWakeEngine? = null
    private var dialogPending = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        listening = true
        listen()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_TRIGGER) {
            triggerGuide()
            return START_STICKY
        }
        return START_STICKY
    }

    private fun triggerGuide() {
        if (!listening || GuardController.isGuarding) return
        Log.d(TAG, "通知栏唤起，直接进入引导")
        GuardController.enter(GuardController.Trigger.VOICE_WAKE)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        listening = false
        engine?.stop()
        engine = null
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun listen() {
        if (!listening) return
        // 复用同一个引擎，命中一次后模型仍留在内存，复核结束能立刻继续听
        val next = engine ?: KeywordWakeEngine(this).also { engine = it }
        next.start { onKeywordHit() }
    }

    private fun onKeywordHit() {
        if (!listening || dialogPending) return
        dialogPending = true
        Log.d(TAG, "关键词命中，开始前摄复核")
        // 前摄只开这一小会儿，看到人说话才唤起
        FaceGate.verify(this) { passed ->
            dialogPending = false
            if (passed && listening) {
                Log.d(TAG, "复核通过，进入引导")
                GuardController.enter(GuardController.Trigger.VOICE_WAKE)
            } else {
                Log.d(TAG, "复核未通过，继续听")
            }
            main.postDelayed({ listen() }, RELISTEN_DELAY_MS)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        // 旧通道是重要度低，会被 ColorOS 折叠到不重要通知里，通知栏按钮等于找不到；
        // 换新通道用默认重要度，直接显示在通知栏主列表
        runCatching { manager.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.wake_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        channel.description = getString(R.string.wake_channel_desc)
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val trigger = PendingIntent.getService(
            this,
            1,
            Intent(this, VoiceWakeService::class.java).setAction(ACTION_TRIGGER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return builder
            .setContentTitle(getString(R.string.wake_running_title))
            .setContentText(getString(R.string.wake_running_text))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            // 点通知正文也直接进入引导，避免点开应用后还要再找按钮
            .setContentIntent(trigger)
            .addAction(
                android.R.drawable.ic_btn_speak_now,
                getString(R.string.wake_action_trigger),
                trigger
            )
            .addAction(
                android.R.drawable.ic_menu_manage,
                getString(R.string.wake_action_open),
                open
            )
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "SecuraWake"
        private const val CHANNEL_ID = "secura_wake_v2"
        private const val LEGACY_CHANNEL_ID = "secura_wake"
        private const val NOTIFICATION_ID = 2001
        private const val ACTION_STOP = "com.stuteam.secura.voice.STOP"
        private const val ACTION_TRIGGER = "com.stuteam.secura.voice.TRIGGER"
        private const val RELISTEN_DELAY_MS = 1500L

        @Volatile
        var listening: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, VoiceWakeService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            listening = false
            context.stopService(Intent(context, VoiceWakeService::class.java))
        }
    }
}

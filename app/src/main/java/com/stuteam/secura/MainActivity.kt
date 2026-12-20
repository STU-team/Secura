package com.stuteam.secura

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.stuteam.secura.access.SecuraAccessibilityService
import com.stuteam.secura.guard.GuardController
import com.stuteam.secura.permission.PermissionChecker
import com.stuteam.secura.permission.PermissionType
import com.stuteam.secura.voice.VoiceWakeService

class MainActivity : AppCompatActivity() {

    private data class Row(val type: PermissionType, val container: View)

    private lateinit var rows: List<Row>
    private lateinit var voiceStatus: TextView
    private lateinit var voiceToggle: Button

    // 语音唤醒要的两项运行时权限，允许之后自动接着开服务
    private val wakePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) startWake() else showWakePermissionHint()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rows = listOf(
            Row(PermissionType.OVERLAY, findViewById(R.id.rowOverlay)),
            Row(PermissionType.ACCESSIBILITY, findViewById(R.id.rowAccessibility)),
            Row(PermissionType.NOTIFICATION, findViewById(R.id.rowNotification))
        )

        rows.forEach { row ->
            row.container.findViewById<TextView>(R.id.permName).setText(titleOf(row.type))
            row.container.findViewById<Button>(R.id.permButton).setOnClickListener {
                openSetting(row.type)
            }
        }

        voiceStatus = findViewById(R.id.voiceStatus)
        voiceToggle = findViewById(R.id.voiceToggle)
        voiceToggle.setOnClickListener { toggleWake() }

        findViewById<android.view.View>(R.id.navProfile).setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
        markNavSelected()
    }

    /** 底部两页，首页这侧深雾绿，另一侧退到灰 */
    private fun markNavSelected() {
        tintNav(R.id.navHomeIcon, R.id.navHomeText, true)
        tintNav(R.id.navProfileIcon, R.id.navProfileText, false)
    }

    private fun tintNav(iconId: Int, textId: Int, selected: Boolean) {
        val color = ContextCompat.getColor(
            this,
            if (selected) R.color.brand_deep else R.color.text_muted
        )
        findViewById<ImageView>(iconId).setColorFilter(color)
        findViewById<TextView>(textId).setTextColor(color)
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置返回后重新检测，不停留在旧状态
        refreshStatus()
        refreshWake()
        // 无障碍服务可能比界面晚连上，界面在前台时轻度轮询刷新
        handler.postDelayed(wakeTick, 600)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(wakeTick)
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val wakeTick = object : Runnable {
        override fun run() {
            refreshStatus()
            refreshWake()
            handler.postDelayed(this, 600)
        }
    }

    private fun refreshStatus() {
        rows.forEach { row ->
            val granted = PermissionChecker.isGranted(this, row.type)
            val status = row.container.findViewById<TextView>(R.id.permStatus)
            val button = row.container.findViewById<Button>(R.id.permButton)

            status.setText(if (granted) R.string.status_granted else R.string.status_denied)
            status.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (granted) R.color.status_ok else R.color.status_pending
                )
            )
            status.setBackgroundResource(
                if (granted) R.drawable.badge_ok else R.drawable.badge_pending
            )
            button.isEnabled = !granted
            button.setText(if (granted) R.string.action_granted else R.string.action_grant)
            // 已开启就不再占一块灰色按钮，靠右侧徽标表达状态
            button.visibility = if (granted) View.GONE else View.VISIBLE
        }
        refreshVolumeHint()
    }

    /**
     * ColorOS 一类的定制系统会拒绝带按键过滤的无障碍服务，此时音量键拿不到事件，
     * 提示语不能还挂在那里，否则等于对用户承诺一个不存在的入口。
     */
    private fun refreshVolumeHint() {
        val manager = getSystemService(AccessibilityManager::class.java)
        val supported = manager?.getInstalledAccessibilityServiceList()
            ?.any {
                it.resolveInfo.serviceInfo.packageName == packageName &&
                    (it.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS) != 0
            } ?: false
        findViewById<View>(R.id.volumeHint).visibility =
            if (supported) View.VISIBLE else View.GONE
    }

    private fun refreshWake() {
        val service = SecuraAccessibilityService.instance
        val listening = VoiceWakeService.listening
        when {
            listening -> {
                voiceStatus.setText(R.string.wake_voice_listening)
                voiceStatus.setTextColor(ContextCompat.getColor(this, R.color.status_ok))
                voiceStatus.setBackgroundResource(R.drawable.badge_ok)
            }

            service == null -> {
                voiceStatus.setText(R.string.wake_need_accessibility)
                voiceStatus.setTextColor(ContextCompat.getColor(this, R.color.status_pending))
                voiceStatus.setBackgroundResource(R.drawable.badge_pending)
            }

            else -> {
                voiceStatus.setText(R.string.wake_voice_off)
                voiceStatus.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
                voiceStatus.setBackgroundResource(R.drawable.badge_neutral)
            }
        }
        voiceToggle.setText(
            if (listening) R.string.wake_voice_stop else R.string.wake_voice_start
        )
    }

    private fun toggleWake() {
        if (VoiceWakeService.listening) {
            VoiceWakeService.stop(this)
            handler.postDelayed({ refreshWake() }, 300)
            return
        }
        val missing = WAKE_PERMISSIONS.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) startWake() else wakePermissionLauncher.launch(missing.toTypedArray())
    }

    private fun startWake() {
        runCatching { VoiceWakeService.start(this) }
            .onFailure {
                Toast.makeText(this, R.string.wake_voice_failed, Toast.LENGTH_LONG).show()
            }
        handler.postDelayed({ refreshWake() }, 400)
    }

    // 权限被拒时直接说清缺哪一项，不让用户去猜
    private fun showWakePermissionHint() {
        val micGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hint = if (micGranted) R.string.wake_voice_need_camera else R.string.wake_voice_need_mic
        Toast.makeText(this, hint, Toast.LENGTH_LONG).show()
    }

    private fun openSetting(type: PermissionType) {
        when (type) {
            PermissionType.OVERLAY -> runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }.onFailure { openAppDetailSetting() }

            PermissionType.ACCESSIBILITY ->
                runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    .onFailure { openAppDetailSetting() }

            PermissionType.NOTIFICATION ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    requestPermissions(
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                        REQ_NOTIFICATION
                    )
                } else {
                    openAppDetailSetting()
                }
        }
    }

    // 部分定制系统缺少对应跳转页时，退回应用详情页
    private fun openAppDetailSetting() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }

    @StringRes
    private fun titleOf(type: PermissionType): Int = when (type) {
        PermissionType.OVERLAY -> R.string.permission_overlay_name
        PermissionType.ACCESSIBILITY -> R.string.permission_accessibility_name
        PermissionType.NOTIFICATION -> R.string.permission_notification_name
    }

    private companion object {
        const val REQ_NOTIFICATION = 1001
        val WAKE_PERMISSIONS = arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
    }
}

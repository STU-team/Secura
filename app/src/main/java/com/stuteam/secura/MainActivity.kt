package com.stuteam.secura

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.stuteam.secura.access.SecuraAccessibilityService
import com.stuteam.secura.guard.GuardController
import com.stuteam.secura.permission.PermissionChecker
import com.stuteam.secura.permission.PermissionType
import com.stuteam.secura.voice.VoiceWakeService

class MainActivity : AppCompatActivity() {

    private lateinit var systemPermissionToggles: Map<PermissionType, SwitchCompat>
    private lateinit var voiceStatus: TextView
    private lateinit var voiceToggle: SwitchCompat
    private lateinit var accessibilityToggle: SwitchCompat
    private lateinit var accessibilityHint: TextView

    // 语音唤醒要的两项运行时权限，允许之后自动接着开服务
    private val wakePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) startWake() else showWakePermissionHint()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        systemPermissionToggles = mapOf(
            PermissionType.OVERLAY to findViewById(R.id.overlayToggle),
            PermissionType.NOTIFICATION to findViewById(R.id.notificationToggle)
        )
        systemPermissionToggles.forEach { (type, toggle) ->
            toggle.setOnClickListener {
                toggle.isChecked = PermissionChecker.isGranted(this, type)
                openSetting(type)
            }
        }

        accessibilityToggle = findViewById(R.id.accessibilityToggle)
        accessibilityHint = findViewById(R.id.accessibilityHint)
        accessibilityToggle.setOnClickListener { toggleAccessibility() }

        voiceStatus = findViewById(R.id.voiceStatus)
        voiceToggle = findViewById(R.id.voiceToggle)
        voiceToggle.setOnClickListener {
            toggleWake()
            refreshWake()
        }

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

    private fun toggleAccessibility() {
        val enabled = PermissionChecker.isGranted(this, PermissionType.ACCESSIBILITY)
        val service = SecuraAccessibilityService.instance
        if (enabled && service != null) {
            GuardController.exit()
            VoiceWakeService.stop(this)
            service.disableSelf()
            refreshWake()
        } else {
            accessibilityToggle.isChecked = false
            openSetting(PermissionType.ACCESSIBILITY)
        }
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
        val enabled = PermissionChecker.isGranted(this, PermissionType.ACCESSIBILITY)
        val active = enabled && SecuraAccessibilityService.instance != null
        accessibilityToggle.isChecked = active
        accessibilityHint.setText(
            when {
                // ColorOS 11 会拦截申请按键过滤的无障碍服务，已去掉音量键唤起，不再提示
                active -> R.string.home_accessibility_active
                enabled -> R.string.home_accessibility_disconnected
                else -> R.string.home_accessibility_enable_hint
            }
        )
        systemPermissionToggles.forEach { (type, toggle) ->
            toggle.isChecked = PermissionChecker.isGranted(this, type)
        }
    }


    private fun refreshWake() {
        val accessibilityActive = SecuraAccessibilityService.instance != null &&
            PermissionChecker.isGranted(this, PermissionType.ACCESSIBILITY)
        val listening = VoiceWakeService.listening
        voiceToggle.isChecked = listening
        voiceToggle.isEnabled = accessibilityActive || listening
        voiceStatus.setText(
            when {
                listening -> R.string.wake_voice_listening
                !accessibilityActive -> R.string.wake_need_accessibility
                else -> R.string.home_voice_hint
            }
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
        if (SecuraAccessibilityService.instance == null ||
            !PermissionChecker.isGranted(this, PermissionType.ACCESSIBILITY)
        ) {
            refreshWake()
            return
        }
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

            PermissionType.NOTIFICATION -> runCatching {
                startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                )
            }.onFailure { openAppDetailSetting() }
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


    private companion object {
        val WAKE_PERMISSIONS = arrayOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
    }
}

package com.stuteam.secura

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.stuteam.secura.access.SecuraAccessibilityService
import com.stuteam.secura.permission.PermissionChecker
import com.stuteam.secura.permission.PermissionType

class MainActivity : AppCompatActivity() {

    private data class Row(val type: PermissionType, val container: View)

    private lateinit var rows: List<Row>
    private lateinit var floatingStatus: TextView
    private lateinit var floatingToggle: Button
    private lateinit var riskPreview: Button
    private lateinit var fallbackPreview: Button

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
            row.container.findViewById<TextView>(R.id.permDesc).setText(descOf(row.type))
            row.container.findViewById<Button>(R.id.permButton).setOnClickListener {
                openSetting(row.type)
            }
        }

        floatingStatus = findViewById(R.id.floatingStatus)
        floatingToggle = findViewById(R.id.floatingToggle)
        floatingToggle.setOnClickListener { toggleFloating() }
        riskPreview = findViewById(R.id.riskPreview)
        riskPreview.setOnClickListener {
            SecuraAccessibilityService.instance?.previewRisk()
        }

        fallbackPreview = findViewById(R.id.fallbackPreview)
        fallbackPreview.setOnClickListener {
            SecuraAccessibilityService.instance?.previewFallback()
        }

        findViewById<Button>(R.id.privacyEntry).setOnClickListener {
            startActivity(Intent(this, PrivacyActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        // 从系统设置返回后重新检测，不停留在旧状态
        refreshStatus()
        refreshFloating()
        // 无障碍服务可能比界面晚连上，界面在前台时轻度轮询刷新
        handler.postDelayed(floatingTick, 600)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(floatingTick)
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val floatingTick = object : Runnable {
        override fun run() {
            refreshStatus()
            refreshFloating()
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
            button.isEnabled = !granted
            button.setText(if (granted) R.string.action_granted else R.string.action_grant)
        }
    }

    private fun refreshFloating() {
        val service = SecuraAccessibilityService.instance
        val shown = service?.isFloatingVisible == true

        floatingStatus.setText(
            when {
                service == null -> R.string.floating_need_accessibility
                shown -> R.string.floating_status_on
                else -> R.string.floating_status_off
            }
        )
        floatingStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (shown) R.color.status_ok else R.color.status_pending
            )
        )
        floatingToggle.isEnabled = service != null
        floatingToggle.setText(
            if (shown) R.string.floating_action_hide else R.string.floating_action_show
        )
        riskPreview.isEnabled = service != null
        fallbackPreview.isEnabled = service != null
    }

    private fun toggleFloating() {
        val service = SecuraAccessibilityService.instance
        if (service == null) {
            Toast.makeText(this, R.string.floating_need_accessibility, Toast.LENGTH_SHORT).show()
            return
        }
        service.setFloatingVisible(!service.isFloatingVisible)
        refreshFloating()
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

    @StringRes
    private fun descOf(type: PermissionType): Int = when (type) {
        PermissionType.OVERLAY -> R.string.permission_overlay_desc
        PermissionType.ACCESSIBILITY -> R.string.permission_accessibility_desc
        PermissionType.NOTIFICATION -> R.string.permission_notification_desc
    }

    private companion object {
        const val REQ_NOTIFICATION = 1001
    }
}

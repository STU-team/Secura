package com.stuteam.secura

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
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
import com.stuteam.secura.usageguide.GuideCategory
import com.stuteam.secura.usageguide.UsageGuideCatalog
import com.stuteam.secura.usageguide.UsageGuideUi
import com.stuteam.secura.voice.VoiceWakeService

/** 安引首页：功能引导中心。权限与可选语音唤起收进顶部一条权限简条，主区域放功能大卡 */
class MainActivity : AppCompatActivity() {

    private lateinit var systemPermissionToggles: Map<PermissionType, SwitchCompat>
    private lateinit var voiceStatus: TextView
    private lateinit var voiceToggle: SwitchCompat
    private lateinit var accessibilityToggle: SwitchCompat
    private lateinit var accessibilityHint: TextView
    private lateinit var permissionPanel: LinearLayout
    private var permissionExpanded = false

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

        permissionPanel = findViewById(R.id.permissionPanel)
        findViewById<View>(R.id.permissionStrip).setOnClickListener {
            permissionExpanded = !permissionExpanded
            renderPermissionStrip()
        }

        renderCatalogSections()

        findViewById<View>(R.id.navProfile).setOnClickListener {
            startActivity(Intent(this, ProfileActivity::class.java))
        }
        markNavSelected()
    }

    override fun onResume() {
        super.onResume()
        renderRecentSection()
        refreshStatus()
        refreshWake()
        handler.postDelayed(wakeTick, 600)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(wakeTick)
    }

    private val handler = Handler(Looper.getMainLooper())
    private val wakeTick = object : Runnable {
        override fun run() {
            refreshStatus()
            refreshWake()
            handler.postDelayed(this, 800)
        }
    }

    private fun renderCatalogSections() {
        val visible = UsageGuideCatalog.visibleGuides(this, BuildConfig.DEBUG)

        val popular = visible.filter { it.popular }.ifEmpty { visible.take(6) }.take(6)
        val popularContainer = findViewById<LinearLayout>(R.id.popularContainer)
        popularContainer.removeAllViews()
        popular.forEach { item ->
            val card = UsageGuideUi.popularCard(this, item) { openDetail(item.id) }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = UsageGuideUi.dp(this, 10)
            popularContainer.addView(card, lp)
        }

        val categories = GuideCategory.entries
        val categoryViews = categories.map { category ->
            val count = visible.count { it.category == category }
            UsageGuideUi.categoryCard(this, category, count) {
                startActivity(
                    Intent(this, GuideListActivity::class.java)
                        .putExtra(GuideListActivity.EXTRA_CATEGORY, category.key)
                )
            }
        }
        val categoryContainer = findViewById<LinearLayout>(R.id.categoryContainer)
        categoryContainer.removeAllViews()
        UsageGuideUi.addTwoColumnRows(this, categoryContainer, categoryViews, rowMarginTopDp = 10)
    }

    private fun renderRecentSection() {
        val recent = UsageGuideCatalog.recent(this, BuildConfig.DEBUG, limit = 2)
        val section = findViewById<View>(R.id.recentSection)
        val container = findViewById<LinearLayout>(R.id.recentContainer)
        container.removeAllViews()
        if (recent.isEmpty()) {
            section.visibility = View.GONE
            return
        }
        section.visibility = View.VISIBLE
        recent.forEach { item ->
            val card = UsageGuideUi.guideRowCard(this, item) { openDetail(item.id) }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = UsageGuideUi.dp(this, 10)
            container.addView(card, lp)
        }
    }

    private fun openDetail(id: String) {
        startActivity(
            Intent(this, GuideDetailActivity::class.java)
                .putExtra(GuideDetailActivity.EXTRA_GUIDE_ID, id)
        )
    }

    private fun renderPermissionStrip() {
        val strip = findViewById<LinearLayout>(R.id.permissionStrip)
        val summary = findViewById<TextView>(R.id.permissionSummary)
        val action = findViewById<TextView>(R.id.permissionStripAction)
        val missingCount = PermissionType.entries.count { !PermissionChecker.isGranted(this, it) }

        strip.setBackgroundResource(
            if (missingCount == 0) R.drawable.bg_permission_ready else R.drawable.bg_permission_pending
        )
        summary.text = if (missingCount == 0) {
            getString(R.string.guide_perm_ready_summary)
        } else {
            getString(R.string.guide_perm_missing_summary, missingCount)
        }
        action.text = if (permissionExpanded) {
            getString(R.string.guide_perm_collapse)
        } else {
            getString(R.string.guide_perm_expand)
        }
        permissionPanel.visibility = if (permissionExpanded) View.VISIBLE else View.GONE
    }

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

    private fun refreshStatus() {
        val enabled = PermissionChecker.isGranted(this, PermissionType.ACCESSIBILITY)
        val active = enabled && SecuraAccessibilityService.instance != null
        accessibilityToggle.isChecked = active
        accessibilityHint.setText(
            when {
                active -> R.string.home_accessibility_active
                enabled -> R.string.home_accessibility_disconnected
                else -> R.string.home_accessibility_enable_hint
            }
        )
        systemPermissionToggles.forEach { (type, toggle) ->
            toggle.isChecked = PermissionChecker.isGranted(this, type)
        }
        renderPermissionStrip()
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
                else -> R.string.home_voice_optional_hint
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

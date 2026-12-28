package com.stuteam.secura

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.stuteam.secura.permission.PermissionChecker
import com.stuteam.secura.permission.PermissionType
import com.stuteam.secura.access.SecuraAccessibilityService
import com.stuteam.secura.recognize.usageguide.match.ColorOsTimeoutProfile
import com.stuteam.secura.usageguide.GuideForm
import com.stuteam.secura.usageguide.UsageGuideCatalog
import com.stuteam.secura.usageguide.UsageGuideItem
import com.stuteam.secura.usageguide.UsageGuideUi
import com.stuteam.secura.usageguide.UsageGuideSteps

/** 精简引导详情：一行动作短句 + 必要提示 + 直接打开目标应用 */
class GuideDetailActivity : AppCompatActivity() {

    private lateinit var item: UsageGuideItem
    private var mnemonicExpanded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guide_detail)

        val found = UsageGuideCatalog.find(this, intent.getStringExtra(EXTRA_GUIDE_ID).orEmpty())
        if (found == null) {
            Toast.makeText(this, R.string.guide_not_found, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        item = found
        UsageGuideCatalog.markOpened(this, item.id)
        findViewById<android.view.View>(R.id.guideDetailBack).setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        if (::item.isInitialized) renderContent()
    }

    private fun renderContent() {
        val content = findViewById<LinearLayout>(R.id.guideDetailContent)
        content.removeAllViews()

        content.addView(UsageGuideUi.text(this, item.title, 27f, R.color.text_primary, true))

        val tipCard = cardContainer(accent = false)
        val summary = if (item.id == ColorOsTimeoutProfile.GUIDE_ID) {
            val initial = Settings.System.getLong(contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, -1L)
            val minutes = if (initial == ColorOsTimeoutProfile.TWO_MINUTES) 5 else 2
            getString(R.string.guide_timeout_summary, minutes)
        } else item.summary
        tipCard.addView(UsageGuideUi.text(this, summary, 21f, R.color.text_primary, true))
        content.addView(tipCard, marginLp(top = 18, bottom = 12))

        if (item.form != GuideForm.FULL) {
            val shortSafety = when (item.form) {
                GuideForm.HALF -> "到确认付款前停下，不动真钱"
                GuideForm.KNOWLEDGE -> "只在模拟图里练，不动真钱"
                GuideForm.FULL -> ""
            }
            val safeCard = cardContainer(accent = true)
            safeCard.addView(UsageGuideUi.text(this, shortSafety, 17f, R.color.status_pending, true))
            content.addView(safeCard, marginLp(bottom = 12))
        }

        val targetLine = when {
            item.launchKind == "none" -> "${shortTargetName()}：手动打开操作"
            canResolveLaunchIntent() -> "${shortTargetName()}：已安装"
            else -> "${shortTargetName()}：本机未安装"
        }
        content.addView(
            UsageGuideUi.text(this, targetLine, 16f, R.color.text_secondary),
            marginLp(top = 2, bottom = 16)
        )

        // 开发目录中只有简介的课仍可查看，不能靠点一次「完成」冒充跟练成功。
        if (item.form != GuideForm.KNOWLEDGE && !UsageGuideSteps.hasSteps(item.id)) {
            content.addView(UsageGuideUi.text(this, getString(R.string.guide_preview), 18f, R.color.guide_ink, true),
                marginLp(bottom = 16))
            val preview = buildTargetIntent()?.takeIf { item.form == GuideForm.FULL }
            if (preview == null) {
                content.addView(makeActionButton("返回选课", primary = true) { finish() })
            } else {
                content.addView(makeActionButton("仅打开应用", primary = true) {
                    runCatching { startActivity(preview) }.onFailure {
                        Toast.makeText(this, R.string.guide_launch_failed, Toast.LENGTH_SHORT).show()
                    }
                })
            }
            return
        }
        val guideReady = canRunGuide()
        if (item.id == "sys_font_size" || item.id == ColorOsTimeoutProfile.GUIDE_ID) {
            content.addView(UsageGuideUi.text(this, getString(R.string.guide_self), 17f, R.color.guide_ink),
                marginLp(bottom = 12))
        }
        if (item.id == "sys_wifi" || item.id == "sys_bluetooth") {
            content.addView(UsageGuideUi.text(this, getString(R.string.guide_wireless_self), 17f, R.color.guide_ink),
                marginLp(bottom = 12))
        }
        if (!guideReady && buildTargetIntent() != null) {
            content.addView(
                UsageGuideUi.text(this, "需开启无障碍权限后开始跟练", 16f, R.color.status_pending, true),
                marginLp(bottom = 14)
            )
        }

        if (item.form == GuideForm.KNOWLEDGE) {
            content.addView(
                makeActionButton(if (mnemonicExpanded) "收起口诀" else "看防骗口诀", true) {
                    mnemonicExpanded = !mnemonicExpanded
                    renderContent()
                },
                marginLp(top = 4, bottom = 12)
            )
            if (mnemonicExpanded) {
                val mnemonicCard = cardContainer(accent = true)
                listOf(
                    "1. 要验证码要转账，先停下",
                    "2. 付款码绝不发给别人",
                    "3. 拿不准先退出问家人"
                ).forEachIndexed { index, line ->
                    mnemonicCard.addView(
                        UsageGuideUi.text(this, line, 18f, R.color.text_primary, true),
                        marginLp(top = if (index == 0) 0 else 12)
                    )
                }
                content.addView(mnemonicCard, marginLp(top = 2))
            }
            return
        }

        if (buildTargetIntent() != null) {
            content.addView(
                makeActionButton(if (guideReady) "开始跟练" else "去开无障碍权限", primary = true) {
                    if (guideReady) startGuidedPractice() else openPermissionSettings()
                },
                marginLp(top = 4, bottom = 12)
            )
        } else {
            content.addView(makeActionButton("知道了", primary = true) { finish() }, marginLp(top = 4, bottom = 12))
        }
    }

    private fun canRunGuide(): Boolean =
        PermissionChecker.isGranted(this, PermissionType.ACCESSIBILITY) &&
            SecuraAccessibilityService.instance != null

    private fun startGuidedPractice() {
        val service = SecuraAccessibilityService.instance
        if (service == null || !canRunGuide()) {
            openPermissionSettings()
            return
        }
        val targetIntent = buildTargetIntent()
        if (targetIntent != null) {
            try {
                startActivity(targetIntent)
            } catch (e: Exception) {
                Toast.makeText(this, R.string.guide_launch_failed, Toast.LENGTH_SHORT).show()
                return
            }
        }
        service.startUsageGuide(item.id)
        finish()
    }

    private fun canResolveLaunchIntent(): Boolean = buildTargetIntent() != null

    private fun buildTargetIntent(): Intent? = when {
        item.id == "sys_font_size" || item.id == ColorOsTimeoutProfile.GUIDE_ID ->
            Intent(Settings.ACTION_DISPLAY_SETTINGS)
        item.id == "sys_wifi" -> Intent(Settings.ACTION_WIFI_SETTINGS)
        item.id == "sys_bluetooth" -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        item.launchKind == "package" -> {
            if (item.launchTarget.isBlank()) null
            else packageManager.getLaunchIntentForPackage(item.launchTarget)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        item.launchKind == "dialer" -> Intent(Intent.ACTION_DIAL)
        item.launchKind == "camera" -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        else -> null
    }

    private fun shortTargetName(): String = when (item.id) {
        "sys_background_clean" -> "最近任务"
        "transit_qr" -> "乘车码应用"
        "video_controls" -> "视频应用"
        "recorder_note" -> "录音机"
        "calendar_remind" -> "日历"
        "weather_city" -> "天气"
        "hospital_register" -> "挂号入口"
        "utility_bill" -> "生活缴费"
        "safety_exit_page" -> "演示页面"
        "payment_code_awareness", "transfer_redpacket_guard", "scam_link_awareness" -> "模拟练习"
        else -> when (item.launchTarget) {
            "com.tencent.mm" -> "微信"
            "com.android.settings" -> "手机设置"
            "com.autonavi.minimap" -> "地图"
            else -> when (item.launchKind) {
                "dialer" -> "电话"
                "camera" -> "相机"
                else -> item.targetLabel.substringBefore("（")
            }
        }
    }

    private fun openPermissionSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            .onFailure {
                runCatching {
                    startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName")
                        )
                    )
                }
            }
    }

    private fun cardContainer(accent: Boolean): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = ContextCompat.getDrawable(
            this@GuideDetailActivity,
            if (accent) R.drawable.bg_permission_pending else R.drawable.bg_guide_card
        )
        setPadding(
            UsageGuideUi.dp(this@GuideDetailActivity, 16),
            UsageGuideUi.dp(this@GuideDetailActivity, 16),
            UsageGuideUi.dp(this@GuideDetailActivity, 16),
            UsageGuideUi.dp(this@GuideDetailActivity, 16)
        )
    }

    private fun makeActionButton(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 22f
            val pad = UsageGuideUi.dp(this@GuideDetailActivity, 12)
            setPadding(pad, pad, pad, pad)
            gravity = Gravity.CENTER
            minimumHeight = UsageGuideUi.dp(this@GuideDetailActivity, 64)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(
                ContextCompat.getColor(
                    this@GuideDetailActivity,
                    if (primary) R.color.text_on_brand else R.color.brand_deep
                )
            )
            background = ContextCompat.getDrawable(
                this@GuideDetailActivity,
                if (primary) R.drawable.bg_guide_action else R.drawable.btn_secondary
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun marginLp(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.topMargin = UsageGuideUi.dp(this, top)
        lp.bottomMargin = UsageGuideUi.dp(this, bottom)
        return lp
    }

    companion object {
        const val EXTRA_GUIDE_ID = "extra_guide_id"
    }
}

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
import com.stuteam.secura.recognize.usageguide.match.ColorOsWirelessProfile
import com.stuteam.secura.usageguide.PracticeApps
import com.stuteam.secura.usageguide.GuideCategory
import com.stuteam.secura.usageguide.GuideForm
import com.stuteam.secura.usageguide.GuidePracticeLevel
import com.stuteam.secura.usageguide.GuidePracticeLevelStore
import com.stuteam.secura.usageguide.UsageGuideCatalog
import com.stuteam.secura.usageguide.UsageGuideItem
import com.stuteam.secura.usageguide.UsageGuideUi
import com.stuteam.secura.usageguide.UsageGuideSteps
import org.json.JSONObject

/** 精简引导详情：一行动作短句 + 必要提示 + 直接打开目标应用 */
class GuideDetailActivity : AppCompatActivity() {

    private lateinit var item: UsageGuideItem
    private val practice get() = PracticeApps.courses[item.id]
    private val manualEntry get() = practice?.manual == true
    private var quick: com.stuteam.secura.usageguide.QuickControlsPractice? = null

    override fun onStop() {
        quick?.stop()
        super.onStop()
    }

    private var mnemonicExpanded = false
    private var selectedLevel: GuidePracticeLevel = GuidePracticeLevel.L1
    private var partnerConfirmed = false
    private var allowFontOcr = false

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
        selectedLevel = GuidePracticeLevelStore.load(this, item.id)
        UsageGuideCatalog.markOpened(this, item.id)
        findViewById<android.view.View>(R.id.guideDetailBack).setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        SecuraAccessibilityService.instance?.notifyLessonHostResumed()
        if (::item.isInitialized) {
            if (quick != null) quick?.start() else renderContent()
        }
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

        practice?.let { profile ->
            content.addView(UsageGuideUi.text(this, profile.preparation, 19f, R.color.text_primary),
                marginLp(bottom = 12))
        }
        if (item.id == "sys_quick_controls") {
            val status = UsageGuideUi.text(this, "", 20f, R.color.text_primary, true)
            content.addView(status, marginLp(bottom = 16))
            content.addView(makeActionButton("打开声音设置", primary = true) {
                runCatching { startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) }.onFailure {
                    Toast.makeText(this, "请在设置里找声音与振动", Toast.LENGTH_LONG).show()
                }
            }, marginLp(bottom = 12))
            content.addView(makeActionButton("返回选课", false) { finish() })
            quick = com.stuteam.secura.usageguide.QuickControlsPractice(this, status).also { it.start() }
            return
        }
        val targetLine = when {
            practice != null && !canResolveLaunchIntent() -> "${shortTargetName()}：未找到支持的应用"
            manualEntry -> "最近任务：请手动打开"
            practice != null -> "${shortTargetName()}：已安装"
            item.id == "calendar_remind" && canResolveLaunchIntent() -> "日历：已安装"
            item.launchKind == "none" -> "${shortTargetName()}：手动打开操作"
            canResolveLaunchIntent() -> "${shortTargetName()}：已安装"
            else -> "${shortTargetName()}：本机未安装"
        }
        content.addView(
            UsageGuideUi.text(this, targetLine, 16f, R.color.text_secondary),
            marginLp(top = 2, bottom = 6)
        )
        val count = stepCount()
        if (count > 0) {
            content.addView(
                UsageGuideUi.text(this, "预计共 ${count} 步", 16f, R.color.text_secondary),
                marginLp(bottom = 10)
            )
        }
        if (item.form == GuideForm.FULL && item.id != "sys_font_size" &&
            item.id != ColorOsTimeoutProfile.GUIDE_ID && !ColorOsWirelessProfile.handles(item.id)
        ) {
            addLevelPicker(content)
        }
        prepPermissionText()?.let { permText ->
            content.addView(
                prepActionLine(permText, false) { openTargetAppPermissions() },
                marginLp(top = 2, bottom = 8)
            )
        }
        if ((item.id.startsWith("wx_") && item.id != "wx_answer_call" || item.id == "transit_qr") &&
            android.os.Build.VERSION.SDK_INT >= 30 && canResolveLaunchIntent()) {
            content.addView(android.widget.CheckBox(this).apply {
                text = if (item.id == "wx_font_size") "本次允许截图识别微信底栏、「我」、设置菜单、字号页顶部按钮及底部滑块（仅本机处理，不保存）"
                    else if (item.id in com.stuteam.secura.usageguide.WechatPractice.searchCourses) "本次允许截图识别微信底栏和通讯录搜索图标（仅本机处理，不保存）"
                    else "本次允许截图识别微信底栏（仅本机处理，不保存）"
                textSize = 17f
                isChecked = allowFontOcr
                setOnCheckedChangeListener { _, checked -> allowFontOcr = checked }
            }, marginLp(bottom = 10))
        }
        if (item.id == "wx_answer_call") {
            content.addView(
                prepActionLine(
                    if (partnerConfirmed) "搭档准备：家人已准备好" else "搭档准备：点这确认家人在旁边",
                    partnerConfirmed
                ) {
                    partnerConfirmed = !partnerConfirmed
                    renderContent()
                },
                marginLp(top = 2, bottom = 8)
            )
        }

        // 开发目录中只有简介的课仍可查看，不能靠点一次「完成」冒充跟练成功。
        if (item.form != GuideForm.KNOWLEDGE && !UsageGuideSteps.hasSteps(item.id) &&
            !((item.id == "calendar_remind" || practice != null) && count > 0 && canResolveLaunchIntent())) {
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
        if (!guideReady && canResolveLaunchIntent()) {
            content.addView(
                UsageGuideUi.text(this, "需开启无障碍权限后开始跟练", 16f, R.color.status_pending, true),
                marginLp(bottom = 14)
            )
        }

        val toolRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnH = (46 * resources.displayMetrics.density).toInt()
        toolRow.addView(makeActionButton("复习卡", false) {
            startActivity(android.content.Intent(this, ReviewCardActivity::class.java))
        }, LinearLayout.LayoutParams(0, btnH, 1f).apply { marginEnd = (8 * resources.displayMetrics.density).toInt() })
        toolRow.addView(makeActionButton("常用信息", false) {
            startActivity(android.content.Intent(this, FamilyPresetActivity::class.java))
        }, LinearLayout.LayoutParams(0, btnH, 1f))
        content.addView(toolRow, marginLp(bottom = 12))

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

        if (canResolveLaunchIntent()) {
            content.addView(
                makeActionButton(if (guideReady) "开始跟练" else "去开无障碍权限", primary = true) {
                    if (guideReady) startGuidedPractice() else openPermissionSettings()
                },
                marginLp(top = 4, bottom = 12)
            )
        } else {
            if (item.launchKind == "package") {
                content.addView(
                    UsageGuideUi.text(this, "请先安装${shortTargetName()}，或换已安装的手机", 16f, R.color.status_pending, true).apply { maxLines = 1 },
                    marginLp(top = 2, bottom = 10)
                )
                content.addView(makeActionButton("去安装${shortTargetName()}", primary = true) {
                    openMarketForTarget()
                }, marginLp(top = 2, bottom = 12))
            } else {
                content.addView(makeActionButton("知道了", primary = true) { finish() }, marginLp(top = 4, bottom = 12))
            }
        }
    }

    private fun canRunGuide(): Boolean =
        PermissionChecker.isGranted(this, PermissionType.ACCESSIBILITY) &&
            SecuraAccessibilityService.instance != null

    private fun startGuidedPractice() {
        if (item.id == "wx_answer_call" && !partnerConfirmed) {
            Toast.makeText(this, "先确认家人在旁边准备打微信电话", Toast.LENGTH_SHORT).show()
            return
        }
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
        val useLessonEngine = (practice != null || item.category == GuideCategory.HEALTH || item.category == GuideCategory.SAFETY) &&
            item.form != GuideForm.KNOWLEDGE
        if (useLessonEngine) {
            val started = service.startGuidedLesson(item.id, allowFontOcr)
            if (!started) {
                Toast.makeText(this, "这节引导暂时打不开", Toast.LENGTH_SHORT).show()
                return
            }
        } else {
            service.startUsageGuide(item.id, selectedLevel.code, allowFontOcr)
        }
        GuidePracticeLevelStore.save(this, item.id, selectedLevel)
        finish()
    }

    private fun canResolveLaunchIntent(): Boolean {
        if (!manualEntry) return buildTargetIntent() != null
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launcher = packageManager.resolveActivity(home, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        return launcher?.activityInfo?.packageName in practice!!.packages
    }

    private fun buildTargetIntent(): Intent? = when {
        manualEntry -> null
        practice != null -> practice!!.packages.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
        item.id == "sys_font_size" || item.id == ColorOsTimeoutProfile.GUIDE_ID ->
            Intent(Settings.ACTION_DISPLAY_SETTINGS)
        item.id == "calendar_remind" -> listOf(
            "com.coloros.calendar", "com.android.calendar", "com.google.android.calendar",
            "com.miui.calendar", "com.huawei.calendar"
        ).firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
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

    private fun shortTargetName(): String = practice?.name ?: when (item.id) {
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

    private fun stepCount(): Int {
        val path = "guides/${item.category.key}/${item.id}.json"
        return runCatching {
            val arr = JSONObject(assets.open(path).bufferedReader().use { it.readText() }).getJSONArray("steps")
            arr.length()
        }.getOrDefault(0)
    }

    private fun addLevelPicker(content: LinearLayout) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        GuidePracticeLevel.entries.forEach { level ->
            val selected = level == selectedLevel
            val tv = TextView(this).apply {
                text = level.label
                textSize = 19f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                minimumHeight = UsageGuideUi.dp(this@GuideDetailActivity, 50)
                setTextColor(ContextCompat.getColor(this@GuideDetailActivity,
                    if (selected) R.color.text_on_brand else R.color.brand_deep))
                background = ContextCompat.getDrawable(this@GuideDetailActivity,
                    if (selected) R.drawable.bg_guide_action else R.drawable.btn_secondary)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selectedLevel = level
                    GuidePracticeLevelStore.save(this@GuideDetailActivity, item.id, level)
                    renderContent()
                }
            }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (level != GuidePracticeLevel.L1) leftMargin = UsageGuideUi.dp(this@GuideDetailActivity, 8)
            }
            row.addView(tv, lp)
        }
        content.addView(row, marginLp(top = 4, bottom = 6))
        content.addView(
            UsageGuideUi.text(this, selectedLevel.hintLine, 15f, R.color.text_secondary).apply { maxLines = 1 },
            marginLp(bottom = 10)
        )
    }

    private fun prepPermissionText(): String? = when (item.id) {
        "wx_video_call" -> "权限：点这检查微信相机/麦克风"
        "wx_voice_call" -> "权限：点这检查微信麦克风"
        "wx_voice_message" -> "权限：点这检查微信麦克风"
        "wx_location" -> "权限：点这检查微信定位权限"
        else -> null
    }

    private fun prepActionLine(text: String, done: Boolean, onClick: () -> Unit): TextView =
        UsageGuideUi.text(
            this, text, 17f,
            if (done) R.color.guide_ink else R.color.status_pending, true
        ).apply {
            maxLines = 1
            setPadding(0, UsageGuideUi.dp(this@GuideDetailActivity, 6), 0, UsageGuideUi.dp(this@GuideDetailActivity, 6))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    private fun openTargetAppPermissions() {
        if (item.launchTarget.isBlank()) return
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${item.launchTarget}")))
        }.onFailure {
            Toast.makeText(this, "请在系统设置里找到${shortTargetName()}授权", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openMarketForTarget() {
        val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${item.launchTarget}"))
        runCatching { startActivity(market) }.onFailure {
            Toast.makeText(this, "请打开应用商店搜索${shortTargetName()}安装", Toast.LENGTH_LONG).show()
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

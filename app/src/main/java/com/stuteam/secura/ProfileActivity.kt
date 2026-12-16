package com.stuteam.secura

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.stuteam.secura.access.SecuraAccessibilityService
import com.stuteam.secura.account.AccountStore
import com.stuteam.secura.guard.GuardController

/** 我的：账号、家庭社区、隐私说明、应用设置、版本；调试包底部带开发自检 */
class ProfileActivity : AppCompatActivity() {

    private lateinit var store: AccountStore
    private lateinit var accountName: TextView
    private lateinit var accountHint: TextView
    private lateinit var familyHint: TextView
    private lateinit var logoutText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profile)
        store = AccountStore.get(this)

        accountName = findViewById(R.id.accountName)
        accountHint = findViewById(R.id.accountHint)
        familyHint = findViewById(R.id.familyHint)
        logoutText = findViewById(R.id.logoutText)

        findViewById<TextView>(R.id.versionText).text = BuildConfig.VERSION_NAME

        findViewById<View>(R.id.rowAccount).setOnClickListener {
            if (store.currentPhone() == null) {
                startActivity(Intent(this, LoginActivity::class.java))
            }
        }

        findViewById<View>(R.id.rowFamily).setOnClickListener {
            startActivity(Intent(this, FamilyActivity::class.java))
        }

        logoutText.setOnClickListener {
            store.logout()
            renderAccount()
        }

        findViewById<View>(R.id.rowPrivacy).setOnClickListener {
            startActivity(Intent(this, PrivacyActivity::class.java))
        }

        findViewById<View>(R.id.rowAppSetting).setOnClickListener {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        }

        findViewById<View>(R.id.navHome).setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }

        markSelected(homeSelected = false)
        setUpDebugPanel()
    }

    override fun onResume() {
        super.onResume()
        renderAccount()
    }

    /** 未登录只显示一行提示；登录后显示号码、家庭状态和退出入口 */
    private fun renderAccount() {
        val phone = store.currentPhone()
        if (phone == null) {
            accountName.setText(R.string.profile_not_login)
            accountHint.setText(R.string.profile_login_entry)
            familyHint.text = ""
            logoutText.visibility = View.GONE
            return
        }
        accountName.text = phone
        val family = store.familyOf(phone)
        // 号码下面只留身份，家庭名放到下面那一行，避免同一个名字出现两次
        val role = family?.members?.firstOrNull { it.phone == phone }?.role
        accountHint.text = role ?: ""
        accountHint.visibility = if (role == null) View.GONE else View.VISIBLE
        familyHint.text = family?.name ?: ""
        logoutText.visibility = View.VISIBLE
    }

    /** 调试包：不依赖前摄的唤起入口 + 风险页与兜底页预览，正式包整块隐藏 */
    private fun setUpDebugPanel() {
        val previewRisk = findViewById<Button>(R.id.riskPreview)
        val previewFallback = findViewById<Button>(R.id.fallbackPreview)
        previewRisk.setOnClickListener {
            SecuraAccessibilityService.instance?.previewRisk()
        }
        previewFallback.setOnClickListener {
            SecuraAccessibilityService.instance?.previewFallback()
        }

        findViewById<Button>(R.id.debugHit).apply {
            visibility = if (BuildConfig.DEBUG) View.VISIBLE else View.GONE
            setOnClickListener { GuardController.enter(GuardController.Trigger.VOICE_WAKE) }
        }

        val debugLink = findViewById<TextView>(R.id.debugLink)
        val debugPanel = findViewById<View>(R.id.debugPanel)
        if (BuildConfig.DEBUG) {
            debugLink.visibility = View.VISIBLE
            debugLink.setOnClickListener {
                debugPanel.visibility =
                    if (debugPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
    }

    /** 选中的一侧用深雾绿，另一侧退到灰，靠颜色而不是下划线区分 */
    private fun markSelected(homeSelected: Boolean) {
        tint(R.id.navHomeIcon, R.id.navHomeText, homeSelected)
        tint(R.id.navProfileIcon, R.id.navProfileText, !homeSelected)
    }

    private fun tint(iconId: Int, textId: Int, selected: Boolean) {
        val color = ContextCompat.getColor(
            this,
            if (selected) R.color.brand_deep else R.color.text_muted
        )
        findViewById<ImageView>(iconId).setColorFilter(color)
        findViewById<TextView>(textId).setTextColor(color)
    }
}

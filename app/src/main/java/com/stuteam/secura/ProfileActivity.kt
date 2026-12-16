package com.stuteam.secura

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** 我的：隐私说明、应用设置、版本，底部与首页互相切换 */
class ProfileActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profile)

        findViewById<TextView>(R.id.versionText).text = BuildConfig.VERSION_NAME

        findViewById<android.view.View>(R.id.rowPrivacy).setOnClickListener {
            startActivity(Intent(this, PrivacyActivity::class.java))
        }

        findViewById<android.view.View>(R.id.rowAppSetting).setOnClickListener {
            runCatching {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        }

        findViewById<android.view.View>(R.id.navHome).setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }

        markSelected(homeSelected = false)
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

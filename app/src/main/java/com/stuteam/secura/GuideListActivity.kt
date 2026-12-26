package com.stuteam.secura

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.stuteam.secura.usageguide.GuideCategory
import com.stuteam.secura.usageguide.UsageGuideCatalog
import com.stuteam.secura.usageguide.UsageGuideUi

/** 某一分类下的功能引导列表；未验收项目在普通安装包隐藏、调试包标注预览 */
class GuideListActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guide_list)

        val category = GuideCategory.fromKey(intent.getStringExtra(EXTRA_CATEGORY).orEmpty())
        findViewById<TextView>(R.id.guideListTitle).text = category.shortLabel
        findViewById<android.view.View>(R.id.guideListBack).setOnClickListener { finish() }

        val items = UsageGuideCatalog.visibleGuides(this, BuildConfig.DEBUG)
            .filter { it.category == category }

        val container = findViewById<LinearLayout>(R.id.guideListContainer)
        container.removeAllViews()
        items.forEach { item ->
            val card = UsageGuideUi.guideRowCard(this, item) {
                startActivity(
                    Intent(this, GuideDetailActivity::class.java)
                        .putExtra(GuideDetailActivity.EXTRA_GUIDE_ID, item.id)
                )
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = UsageGuideUi.dp(this, 12)
            container.addView(card, lp)
        }
    }

    companion object {
        const val EXTRA_CATEGORY = "extra_category_key"
    }
}

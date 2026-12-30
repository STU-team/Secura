package com.stuteam.secura

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.stuteam.secura.recognize.usageguide.model.GuideLoadResult
import com.stuteam.secura.recognize.usageguide.model.UsageGuide
import com.stuteam.secura.recognize.usageguide.model.UsageGuideLoader
import com.stuteam.secura.usageguide.LearningLocalStore
import com.stuteam.secura.usageguide.LocalReviewCardBuilder

/** A-23 复习卡页：展示本机完成过的课程与三步短复习句，不读取任何聊天内容 */
class ReviewCardActivity : AppCompatActivity() {

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this).apply { setBackgroundColor(0xFFF5F8F6.toInt()) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        scroll.addView(root)

        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply {
            text = "返回"
            textSize = 17f
            setTextColor(0xFF2E6B4E.toInt())
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(64), dp(44)))
        top.addView(TextView(this).apply {
            text = "复习卡"
            textSize = 22f
            gravity = Gravity.CENTER
            maxLines = 1
            setTextColor(0xFF173D2E.toInt())
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        top.addView(TextView(this).apply { text = "" }, LinearLayout.LayoutParams(dp(64), dp(44)))
        root.addView(top)

        val records = LearningLocalStore.progressStore(this).all().filter { it.completeCount > 0 }
        if (records.isEmpty()) {
            root.addView(TextView(this).apply {
                text = "还没有练完的课程"
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(0xFF55665C.toInt())
            }, LinearLayout.LayoutParams(-1, dp(120)))
        } else {
            for (rec in records) {
                val guide = loadGuideMeta(rec.guideId)
                val title = guide?.title ?: rec.guideId
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(0xFFFFFFFF.toInt())
                    setPadding(dp(16), dp(12), dp(16), dp(14))
                }
                card.addView(TextView(this).apply {
                    text = "$title（练了 ${rec.completeCount} 次）"
                    textSize = 18f
                    maxLines = 1
                    setTextColor(0xFF173D2E.toInt())
                }, LinearLayout.LayoutParams(-1, dp(36)))

                val lines = LocalReviewCardBuilder.buildFromShortHints(guide?.steps?.map { it.hintShort } ?: emptyList())
                    .ifEmpty { listOf("打开跟着练一遍") }
                lines.forEachIndexed { idx, line ->
                    card.addView(TextView(this).apply {
                        text = "${idx + 1}. $line"
                        textSize = 17f
                        maxLines = 1
                        setTextColor(0xFF243C30.toInt())
                    }, LinearLayout.LayoutParams(-1, dp(34)))
                }
                val again = Button(this).apply {
                    text = "再练一次"
                    textSize = 16f
                    isSingleLine = true
                    setTextColor(0xFFFFFFFF.toInt())
                    background = rounded(0xFF2E6B4E.toInt())
                    setOnClickListener {
                        val intent = Intent(this@ReviewCardActivity, GuideDetailActivity::class.java)
                            .putExtra(GuideDetailActivity.EXTRA_GUIDE_ID, rec.guideId)
                        startActivity(intent)
                    }
                }
                card.addView(again, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
                root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            }
        }
        setContentView(scroll)
    }

    private fun loadGuideMeta(guideId: String): UsageGuide? {
        for (dir in listOf("contact", "setting", "media", "health", "safety")) {
            if (assets.list("guides/$dir")?.contains("$guideId.json") != true) continue
            val json = runCatching {
                assets.open("guides/$dir/$guideId.json").bufferedReader().use { it.readText() }
            }.getOrNull() ?: continue
            val res = UsageGuideLoader.load("$dir/$guideId.json", json)
            if (res is GuideLoadResult.Loaded) return res.value
        }
        return null
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }
}

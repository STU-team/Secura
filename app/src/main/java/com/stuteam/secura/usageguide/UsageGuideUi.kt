package com.stuteam.secura.usageguide

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.stuteam.secura.R

object UsageGuideUi {

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun text(
        context: Context,
        value: String,
        sizeSp: Float,
        colorRes: Int = R.color.text_primary,
        bold: Boolean = false,
        singleLine: Boolean = true
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(ContextCompat.getColor(context, colorRes))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        includeFontPadding = false
        if (singleLine) maxLines = 1
    }

    /** 两列等宽卡片容器，末尾不足两张自动补空白占位 */
    fun addTwoColumnRows(
        context: Context,
        container: LinearLayout,
        cards: List<View>,
        rowMarginTopDp: Int = 10
    ) {
        cards.chunked(2).forEach { pair ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                lp.topMargin = dp(context, rowMarginTopDp)
                layoutParams = lp
            }
            pair.forEachIndexed { index, card ->
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                if (index == 0) lp.marginEnd = dp(context, 6)
                else lp.marginStart = dp(context, 6)
                row.addView(card, lp)
            }
            if (pair.size == 1) {
                val placeholder = View(context)
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                lp.marginStart = dp(context, 6)
                row.addView(placeholder, lp)
            }
            container.addView(row)
        }
    }

    /** 常用功能整行大卡：徽标 + 一行标题 + 右侧去练 */
    fun popularCard(context: Context, item: UsageGuideItem, onClick: () -> Unit): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(context, R.drawable.bg_guide_card)
            minimumHeight = dp(context, 74)
            setPadding(dp(context, 14), dp(context, 12), dp(context, 16), dp(context, 12))
            isClickable = true
            isFocusable = true
            contentDescription = item.title
            setOnClickListener { onClick() }
        }
        val badge = TextView(context).apply {
            text = item.category.badgeChar
            textSize = 20f
            gravity = Gravity.CENTER
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.brand_deep))
            background = ContextCompat.getDrawable(context, R.drawable.bg_guide_badge)
        }
        card.addView(badge, LinearLayout.LayoutParams(dp(context, 42), dp(context, 42)))

        val title = text(context, item.title, 20f, R.color.text_primary, true).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        titleLp.marginStart = dp(context, 12)
        card.addView(title, titleLp)

        val go = text(context, if (item.form == GuideForm.KNOWLEDGE) "看口诀" else "去练", 15f, R.color.brand_deep, true)
        card.addView(go, LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        return card
    }

    /** 分类两列大卡：只留分类名和数量，两行都单行放下 */
    fun categoryCard(
        context: Context,
        category: GuideCategory,
        count: Int,
        onClick: () -> Unit
    ): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(context, R.drawable.bg_guide_card)
            minimumHeight = dp(context, 96)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 14), dp(context, 14))
            isClickable = true
            isFocusable = true
            contentDescription = "${category.shortLabel}，$count 项"
            setOnClickListener { onClick() }
        }
        card.addView(text(context, category.shortLabel, 20f, R.color.text_primary, true))
        val countLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        countLp.topMargin = dp(context, 10)
        card.addView(text(context, "$count 项  ›", 14f, R.color.brand_deep, true), countLp)
        return card
    }

    /** 最近记录与分类列表通用单行卡：左侧一行标题，右侧动作 */
    fun guideRowCard(context: Context, item: UsageGuideItem, onClick: () -> Unit): View {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ContextCompat.getDrawable(context, R.drawable.bg_guide_card)
            minimumHeight = dp(context, 72)
            setPadding(dp(context, 18), dp(context, 12), dp(context, 18), dp(context, 12))
            isClickable = true
            isFocusable = true
            contentDescription = item.title
            setOnClickListener { onClick() }
        }
        card.addView(
            text(context, item.title, 20f, R.color.text_primary, true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val rightLabel = if (item.form == GuideForm.KNOWLEDGE) "看口诀" else "去练"
        val go = text(context, rightLabel, 15f, R.color.brand_deep, true)
        val goLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        goLp.marginStart = dp(context, 10)
        card.addView(go, goLp)
        return card
    }
}

package com.stuteam.secura.usageguide

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ImageView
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
        bold: Boolean = false
    ): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(ContextCompat.getColor(context, colorRes))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        includeFontPadding = false
        setLineSpacing(dp(context, 2).toFloat(), 1f)
    }

    private const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT
    private const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT

    fun selectTab(activity: Activity, home: Boolean) {
        fun tab(id: Int, icon: Int, title: Int, selected: Boolean) {
            val color = ContextCompat.getColor(activity, if (selected) R.color.surface else R.color.guide_hint)
            activity.findViewById<View>(id).isSelected = selected
            activity.findViewById<ImageView>(icon).setColorFilter(color)
            activity.findViewById<TextView>(title).setTextColor(color)
        }
        tab(R.id.navHome, R.id.navHomeIcon, R.id.navHomeText, home)
        tab(R.id.navProfile, R.id.navProfileIcon, R.id.navProfileText, !home)
    }

    private fun categoryIcon(category: GuideCategory) = when (category) {
        GuideCategory.CONTACT -> R.drawable.ic_guide_chat
        GuideCategory.SETTINGS -> R.drawable.ic_guide_settings
        GuideCategory.TRAVEL -> R.drawable.ic_guide_location
        GuideCategory.MEDIA -> R.drawable.ic_guide_camera
        GuideCategory.HEALTH -> R.drawable.ic_guide_health
        GuideCategory.SAFETY -> R.drawable.ic_guide_brand
    }

    private fun icon(item: UsageGuideItem) = when (item.id) {
        "wx_video_call" -> R.drawable.ic_guide_video
        "wx_voice_message" -> R.drawable.ic_guide_mic
        "wx_location" -> R.drawable.ic_guide_location
        "phone_call", "wx_voice_call" -> R.drawable.ic_guide_phone
        "sys_font_size", "wx_font_size" -> R.drawable.ic_guide_font
        "sys_wifi" -> R.drawable.ic_guide_wifi
        "sys_lock_timeout" -> R.drawable.ic_guide_time
        else -> categoryIcon(item.category)
    }

    private fun card(context: Context, label: String, onClick: () -> Unit) = LinearLayout(context).apply {
        isFocusable = true
        contentDescription = label
        setBackgroundResource(R.drawable.bg_guide_tile)
        setOnClickListener { onClick() }
    }

    private fun LinearLayout.addIcon(drawable: Int, side: Int) {
        addView(ImageView(context).apply {
            setImageResource(drawable)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, dp(context, side), dp(context, side))
    }

    /** 按可用宽度和系统字号选择列数。两列时同排等高，单列保留完整标题。 */
    fun showPopular(container: LinearLayout, items: List<UsageGuideItem>, open: (String) -> Unit) {
        val context = container.context
        val config = context.resources.configuration
        val columns = if (config.screenWidthDp - 44 >= 310 * config.fontScale) 2 else 1
        container.removeAllViews()
        items.chunked(columns).forEach { group ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
            }
            group.forEachIndexed { index, item ->
                val tile = if (group.size == 1) guideRowCard(context, item) { open(item.id) }
                else card(context, item.title) { open(item.id) }.apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    minimumHeight = dp(context, 106)
                    setPadding(dp(context, 6), dp(context, 12), dp(context, 6), dp(context, 12))
                    addIcon(icon(item), 42)
                    val title = text(context, item.title, 19f, bold = true).apply {
                        gravity = Gravity.CENTER
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                    addView(title, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(context, 8) })
                }
                row.addView(tile, LinearLayout.LayoutParams(0, MATCH, 1f).apply {
                    if (index > 0) marginStart = dp(context, 12)
                })
            }
            addRow(container, row)
        }
    }

    fun addRow(container: LinearLayout, view: View) {
        container.addView(view, LinearLayout.LayoutParams(MATCH, WRAP).apply {
            topMargin = dp(container.context, 10)
        })
    }

    private fun row(context: Context, name: String, drawable: Int, detail: String?, onClick: () -> Unit): View =
        card(context, listOfNotNull(name, detail).joinToString("，"), onClick).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 72)
            setPadding(dp(context, 14), dp(context, 12), dp(context, 12), dp(context, 12))
            addIcon(drawable, 34)
            val title = text(context, name, 20f, bold = true)
            addView(title, LinearLayout.LayoutParams(0, WRAP, 1f).apply {
                marginStart = dp(context, 12)
                marginEnd = dp(context, 6)
            })
            if (detail != null) addView(text(context, detail, 17f, R.color.guide_hint))
            addIcon(R.drawable.ic_guide_next, 22)
            // 整行只有一个读屏焦点，不重复朗读标题及箭头。
            for (i in 0 until childCount) getChildAt(i).importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

    fun categoryCard(context: Context, category: GuideCategory, count: Int, onClick: () -> Unit): View =
        row(context, category.shortLabel, categoryIcon(category),
            context.getString(R.string.guide_category_summary_format, count), onClick)

    fun guideRowCard(context: Context, item: UsageGuideItem, onClick: () -> Unit): View =
        row(context, item.title, icon(item), null, onClick)
}

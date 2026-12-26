package com.stuteam.secura.usageguide

import android.content.Context
import org.json.JSONObject

/** 六类功能引导分类，徽标用文字首字而非颜色区分，照顾色弱长辈 */
enum class GuideCategory(
    val key: String,
    val label: String,
    val shortLabel: String,
    val subtitle: String,
    val badgeChar: String
) {
    CONTACT("contact", "微信与联系", "微信聊天", "发语音、视频电话、位置和照片", "聊"),
    SETTINGS("setting", "手机设置", "手机设置", "字体、Wi-Fi、亮度音量和蓝牙", "设"),
    TRAVEL("travel", "出行位置", "出门与位置", "导航回家、查公交和乘车码", "行"),
    MEDIA("media", "拍摄娱乐", "拍照娱乐", "拍照录像、看视频和录音", "拍"),
    HEALTH("health", "健康生活", "健康缴费", "日历提醒、天气与缴费挂号", "康"),
    SAFETY("safety", "安全防骗", "防骗与退出", "退出广告、付款码认知和求助", "安");

    companion object {
        fun fromKey(key: String): GuideCategory =
            entries.firstOrNull { it.key == key } ?: CONTACT
    }
}

/** 三种引导形式：全程跟做、安全截断半程、模拟闯关认知 */
enum class GuideForm(val raw: String, val label: String, val shortTip: String) {
    FULL("FULL", "边做边学", "在真实应用里自己动手"),
    HALF("HALF", "半程安全引导", "教到付款确认前停下"),
    KNOWLEDGE("KNOWLEDGE", "防骗认知练习", "模拟图闯关不动真钱");

    companion object {
        fun fromRaw(raw: String): GuideForm =
            entries.firstOrNull { it.raw == raw } ?: FULL
    }
}

data class UsageGuideItem(
    val id: String,
    val title: String,
    val category: GuideCategory,
    val form: GuideForm,
    val wave: String,
    val popular: Boolean,
    val ready: Boolean,
    val targetLabel: String,
    val launchKind: String,
    val launchTarget: String,
    val summary: String,
    val preparation: List<String>,
    val safetyNote: String
)

/** 只负责读取目录元数据；具体分步规则 JSON 由 B 的引擎定义 */
object UsageGuideCatalog {

    private const val PREFS_NAME = "usage_guide_progress"
    private const val KEY_RECENT_IDS = "recent_guide_ids"
    private const val ASSET_PATH = "guides/catalog.json"

    @Volatile
    private var cachedAll: List<UsageGuideItem>? = null

    fun loadAll(context: Context): List<UsageGuideItem> {
        cachedAll?.let { return it }
        val parsed = runCatching {
            val text = context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val array = JSONObject(text).getJSONArray("guides")
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val prepArray = obj.optJSONArray("preparation")
                    val prep = buildList {
                        if (prepArray != null) {
                            for (j in 0 until prepArray.length()) add(prepArray.optString(j))
                        }
                    }.filter { it.isNotBlank() }
                    add(
                        UsageGuideItem(
                            id = obj.getString("id"),
                            title = obj.getString("title"),
                            category = GuideCategory.fromKey(obj.getString("category")),
                            form = GuideForm.fromRaw(obj.getString("form")),
                            wave = obj.getString("wave"),
                            popular = obj.optBoolean("popular", false),
                            ready = obj.optBoolean("ready", false),
                            targetLabel = obj.optString("targetLabel", "手机应用"),
                            launchKind = obj.optString("launchKind", "none"),
                            launchTarget = obj.optString("launchTarget", ""),
                            summary = obj.optString("summary", ""),
                            preparation = prep,
                            safetyNote = obj.optString("safetyNote", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
        cachedAll = parsed
        return parsed
    }

    /** 普通安装包只展示已通过验收的引导；调试包显示全部目录并标内测预览 */
    fun visibleGuides(context: Context, debugBuild: Boolean): List<UsageGuideItem> {
        val all = loadAll(context)
        return if (debugBuild) all else all.filter { it.ready }
    }

    fun find(context: Context, id: String): UsageGuideItem? =
        loadAll(context).firstOrNull { it.id == id }

    fun markOpened(context: Context, id: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = (prefs.getString(KEY_RECENT_IDS, "") ?: "")
            .split(',')
            .filter { it.isNotBlank() && it != id }
            .take(5)
        prefs.edit().putString(KEY_RECENT_IDS, (listOf(id) + current).joinToString(",")).apply()
    }

    fun recent(context: Context, debugBuild: Boolean, limit: Int = 2): List<UsageGuideItem> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ids = (prefs.getString(KEY_RECENT_IDS, "") ?: "").split(',').filter { it.isNotBlank() }
        val visible = visibleGuides(context, debugBuild).associateBy { it.id }
        return ids.mapNotNull { visible[it] }.take(limit)
    }
}

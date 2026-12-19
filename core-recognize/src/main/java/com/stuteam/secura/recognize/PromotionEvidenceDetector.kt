package com.stuteam.secura.recognize

import kotlin.math.abs
import kotlin.math.max

/** 将无障碍文字与 OCR 文字使用相同的推广证据规则。 */
object PromotionEvidenceDetector {
    data class Evidence(
        val reward: Boolean,
        val marker: ScreenRect,
        val action: ScreenRect
    )

    private val rewardMarker = Regex(
        "新人(?:福利|现金红包|红包|专享|奖励)|新用户福利|红包(?:已到账|到账)|" +
            "签到(?:领(?:取)?(?:金币|奖励)|奖励)|官方补贴|现金奖励|限时福利|金币奖励|" +
            "(?:登录|注册|签到|新人).{0,8}(?:领取|可领|领|提现).{0,12}(?:[0-9]+(?:[.][0-9]+)?元|现金|红包|金币|奖励)"
    )
    private val rewardAction = Regex(
        "(?:登录|注册|立即|马上|微信|签到|点击).{0,8}(?:领取|提现|领金币|领红包)|" +
            "可提现|领取奖励|领取红包|领取福利"
    )
    private val adMarker = Regex("^(?:广告|赞助广告|赞助|商业推广|推广|百度网盟推广|Ad|Sponsored|Advertisement)$",
        RegexOption.IGNORE_CASE)
    private val adAction = Regex(
        "查看详情|了解详情|了解更多|立即下载|立即安装|立即打开|点击下载|立即体验|去下载|去安装|Learn More|Install Now|Download",
        RegexOption.IGNORE_CASE)
    private val closeLabel = Regex(
        "^(?:关闭(?:广告|弹窗|红包)?|弹窗关闭图标|跳过(?:广告)?|暂不领取|暂不(?:登录|参加)|以后再说|稍后再说|不感兴趣|Skip(?: Ad)?|Close(?: Ad)?|Dismiss|[×✕✖Xx])$",
        RegexOption.IGNORE_CASE)
    private val closeId = Regex(
        "^(?:(?:iv|img|btn|tv|icon|button|image|view|ad|popup|dialog|banner|reward|layout)_?)*(?:close|dismiss|skip)(?:_?(?:ad|icon|btn|button|view|img|dialog|popup))?$",
        RegexOption.IGNORE_CASE)

    fun detect(nodes: List<PageNode>): Evidence? {
        val visible = nodes.filter { it.bounds.hasArea() && labels(it).any(String::isNotBlank) }
        val rewards = visible.filter { node -> labels(node).any(rewardMarker::containsMatchIn) }
        val rewardActions = visible.filter { node -> labels(node).any(rewardAction::containsMatchIn) }
        val reward = bestPair(rewards, rewardActions)
        if (reward != null) return Evidence(true, reward.first.bounds, reward.second.bounds)

        val ads = visible.filter { node -> labels(node).any(adMarker::matches) }
        val actions = visible.filter { node -> labels(node).any(adAction::containsMatchIn) }
        val ad = bestPair(ads, actions) ?: return null
        return Evidence(false, ad.first.bounds, ad.second.bounds)
    }

    /**
     * 文字或语义 ID 要明确表达关闭意图，并位于推广内容上方右侧或其下方中部。
     * 多个独立候选存在时由调用方返回空目标，不能猜测广告或领取按钮。
     */
    fun closeTargets(nodes: List<PageNode>, evidence: Evidence): List<ScreenRect> =
        nodes.filter { node ->
            val id = node.resourceId.substringAfterLast('/').trim()
            node.clickable && node.bounds.hasArea() &&
                (labels(node).any(closeLabel::matches) || (id.isNotEmpty() && closeId.matches(id))) &&
                nearPromotion(node.bounds, evidence)
        }.map { it.bounds }.distinct()

    fun nearPromotion(close: ScreenRect, evidence: Evidence): Boolean {
        val action = evidence.action
        val marker = evidence.marker
        val size = max(close.width(), close.height())
        val rightEdge = max(marker.right, action.right)
        val top = minOf(marker.top, action.top)
        val bottom = max(marker.bottom, action.bottom)
        val middle = (action.left + action.right) / 2
        val topRight = close.left >= rightEdge - max(size, action.width() / 4) &&
            close.bottom <= action.top && close.top >= top - max(size * 12, action.width() * 2)
        val bottomCenter = abs(close.centerX() - middle) <= max(action.width() / 3, size * 2) &&
            close.top >= bottom && close.top - bottom <= max(action.width(), size * 5)
        return topRight || bottomCenter
    }

    private fun bestPair(markers: List<PageNode>, actions: List<PageNode>): Pair<PageNode, PageNode>? =
        markers.flatMap { marker ->
            actions.filter { action ->
                val a = action.bounds
                val m = marker.bounds
                val maximumWidth = max(m.width(), a.width())
                val maximumHeight = max(m.height(), a.height())
                abs(a.centerX() - m.centerX()) <= maximumWidth &&
                    abs(a.top - m.bottom) <= max(maximumWidth * 2, maximumHeight * 18)
            }.map { action -> marker to action }
        }.minByOrNull { (marker, action) ->
            abs(marker.bounds.centerX() - action.bounds.centerX()) * 2 +
                abs(action.bounds.top - marker.bounds.bottom)
        }

    private fun labels(node: PageNode): List<String> =
        listOf(node.text.trim(), node.desc.trim()).flatMap { text ->
            listOf(text, text.replace(Regex("\\s+"), ""))
        }.distinct()

    private fun ScreenRect.width() = right - left
    private fun ScreenRect.height() = bottom - top
    private fun ScreenRect.centerX() = (left + right) / 2
    private fun ScreenRect.hasArea() = width() > 0 && height() > 0
}

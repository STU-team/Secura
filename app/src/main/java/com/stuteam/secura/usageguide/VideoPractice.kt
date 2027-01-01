package com.stuteam.secura.usageguide

import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.UsageGuide

/** 只按当前界面证据推进；不记录联系人、输入内容或聊天文本。 */
internal object VideoPractice {
    private val fixed = setOf("微信","通讯录","发现","我","新的朋友","群聊","搜索","取消",
        "更多功能按钮","更多","加号","视频通话","语音通话","相册","拍摄","位置","挂断",
        "切换摄像头","摄像头","免提","扬声器","麦克风","静音","支付","转账","验证码","密码")

    fun label(value: CharSequence?): String =
        value?.takeIf { it.length <= 12 }?.toString()?.trim()?.takeIf { it in fixed }.orEmpty()

    data class Frame(val step: Int, val target: ScreenRect? = null, val done: Boolean = false,
                     val risk: String? = null, val hint: String? = null)

    fun resolve(guide: UsageGuide, current: Int, snapshot: PageSnapshot, screen: ScreenRect): Frame {
        val nodes = snapshot.nodes.filter { it.enabled && it.bounds.left < screen.right &&
            it.bounds.right > 0 && it.bounds.top < screen.bottom && it.bounds.bottom > 0 }
        fun at(index: Int) = PageStepMatcher.resolve(guide.id, guide.steps[index], snapshot, screen)
        val check = at(current)
        if (check.blocked) return Frame(current, risk = check.blockReason ?: "请先退出风险页面")
        if (snapshot.packageName != guide.targetPackage) return Frame(current)
        fun has(label: String) = nodes.any { it.text == label || it.desc == label }
        fun bottom(label: String) = nodes.any { (it.text == label || it.desc == label) &&
            it.bounds.top >= screen.bottom / 2 }
        val hang = nodes.singleOrNull { it.clickable && (it.text == "挂断" || it.desc == "挂断") }
        if (current == 4 && hang != null && listOf("切换摄像头","摄像头").any(::has) &&
            listOf("免提","扬声器","麦克风","静音").any(::has)) return Frame(4, done = true)

        // 展开面板与二次选择都可能显示「视频通话」。聊天消息中的单个同名词不能触发。
        val panel = listOf("相册","拍摄","位置").count(::bottom) >= 2
        val choices = bottom("语音通话")
        if (current >= 3 && bottom("视频通话") && (panel || choices)) {
            val target = at(4).targetRect
            return Frame(4, target, hint = when {
                target == null -> "没看清通话按钮，请先别点"
                panel -> "点视频通话，查看选项"
                else -> "确认是家人，再点视频通话"
            })
        }
        if (has("取消") && nodes.any { it.className == "android.widget.EditText" &&
                it.bounds.top < screen.bottom / 3 }) return Frame(2)
        val plus = at(3).targetRect
        if (plus != null && (current >= 2 || !has("通讯录"))) return Frame(3, plus)
        if (at(1).pageMatched) return Frame(1, at(1).targetRect)
        if (at(0).targetFound) return Frame(0, at(0).targetRect)
        return Frame(current, hint = if (current == 2) "请自己搜索并选择家人" else "暂时看不清，请返回重试")
    }
}

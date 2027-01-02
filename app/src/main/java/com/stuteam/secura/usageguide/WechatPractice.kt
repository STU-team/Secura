package com.stuteam.secura.usageguide

import com.stuteam.secura.recognize.PageSnapshot
import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.match.PageStepMatcher
import com.stuteam.secura.recognize.usageguide.model.UsageGuide

/** 只保留固定控件标签，联系人、搜索词、聊天内容和地址不进入跟练状态。 */
internal object WechatPractice {
    val searchCourses = setOf("wx_video_call", "wx_voice_call", "wx_voice_message", "wx_send_photo",
        "wx_location", "wx_forward_collect")
    val courses = searchCourses + "wx_add_friend"
    private val fixed = setOf("微信","通讯录","发现","我","新的朋友","群聊","搜索","取消",
        "更多功能按钮","更多","加号","视频通话","语音通话","相册","拍摄","位置","挂断",
        "切换摄像头","摄像头","免提","扬声器","麦克风","静音","支付","转账","验证码","密码","支付密码","输入支付密码","确认支付","输入验证码",
        "切换成语音","语音输入","语音","按住说话","松开发送","松开取消","取消发送","说话时间太短",
        "发送位置","共享实时位置","共享位置","位置共享","进入","结束共享","我的位置",
        "预览","完成","发送","已发送","发送失败","转发","收藏","已收藏","选择聊天","发送给",
        "添加朋友","微信号","手机号","微信号/手机号","手机号/微信号","扫一扫","二维码","添加到通讯录")
    private val count = Regex("^(发送|预览|完成)[（(][0-9]{1,3}[）)]$")

    fun label(value: CharSequence?): String {
        if (value == null || value.length > 16) return ""
        val clean = value.toString().filterNot { it.isWhitespace() }
        if (clean in fixed) return clean
        return count.matchEntire(clean)?.groupValues?.get(1).orEmpty()
    }

    data class Frame(val step: Int, val target: ScreenRect? = null, val done: Boolean = false,
                     val risk: String? = null, val hint: String? = null, val confirm: Boolean = false)

    fun resolve(guide: UsageGuide, current: Int, snapshot: PageSnapshot, screen: ScreenRect,
                sawAction: Boolean = false): Frame {
        val nodes = snapshot.nodes.filter { it.enabled && it.bounds.left < screen.right &&
            it.bounds.right > 0 && it.bounds.top < screen.bottom && it.bounds.bottom > 0 }
        fun at(index: Int) = PageStepMatcher.resolve(guide.id, guide.steps[index], snapshot, screen)
        val check = at(current)
        if (check.blocked) return Frame(current, risk = check.blockReason ?: "请先退出风险页面")
        if (snapshot.packageName != guide.targetPackage) return Frame(current)
        fun has(label: String) = nodes.any { it.text == label || it.desc == label }
        if (listOf("支付密码","输入支付密码","确认支付","输入验证码").any(::has) ||
            ((has("支付") || has("转账")) && (has("密码") || has("验证码"))))
            return Frame(current, risk = "请先离开支付或验证页面")
        fun bottom(label: String) = nodes.any { (it.text == label || it.desc == label) &&
            it.bounds.top >= screen.bottom / 2 }
        fun unique(label: String) = nodes.singleOrNull { it.text == label || it.desc == label }?.bounds
        fun target(index: Int, hint: String? = null): Frame {
            val rect = at(index).targetRect
            return Frame(index, rect, hint = if (rect == null) "没看清按钮，请先别点" else hint)
        }
        val unknown = Frame(current, hint = "暂时看不清，请返回重试")
        val chat = nodes.any { it.className == "android.widget.EditText" && it.bounds.top >= screen.bottom / 2 }
        val panel = listOf("相册","拍摄","位置").count(::bottom) >= 2
        val call = guide.id == "wx_voice_call" || guide.id == "wx_video_call"
        if (has("发送失败") || has("说话时间太短") || has("取消发送") || has("松开取消"))
            return Frame(current, hint = "请先检查是否发送成功")
        if (call && current >= 3) {
            val voice = guide.id == "wx_voice_call"
            val hang = nodes.singleOrNull { it.clickable && (it.text == "挂断" || it.desc == "挂断") }
            val camera = has("切换摄像头") || has("摄像头")
            val audio = listOf("免提","扬声器","麦克风","静音").count(::has)
            if (current == 4 && hang != null && (if (voice) !camera && audio >= 2 else camera && audio > 0))
                return Frame(4, done = true)
            // 仅有视频入口时不推断其点击行为。
            if (panel && bottom("视频通话") && !bottom("语音通话") && voice)
                return Frame(current, hint = "没看到语音通话，先别拨号")
            val expected = if (voice) "语音通话" else "视频通话"
            if (bottom(expected) && (panel || (bottom("视频通话") && bottom("语音通话"))))
                return target(4, if (panel) "点$expected，查看选项" else "确认是家人，再点$expected")
        }
        if (guide.id == "wx_add_friend") {
            if (current == 5 && has("已发送")) return Frame(5, done = true)
            if (current in 4..5 && has("发送")) return target(5)
            if (current >= 3 && has("添加到通讯录")) return target(4)
            if (current >= 3 && (has("扫一扫") || has("二维码")) && has("相册"))
                return Frame(6, hint = "对准熟人的二维码")
            if (current >= 2 && at(3).pageMatched && !has("新的朋友")) return Frame(3)
            if (has("新的朋友") && has("添加朋友")) return target(2)
            if (has("新的朋友")) return target(1)
            return if (at(0).targetFound) target(0) else unknown
        }
        if (current >= 2) when (guide.id) {
            "wx_voice_message" -> {
                if (current == 4 && has("松开发送")) return Frame(4, hint = "松开发送，上滑取消")
                if (bottom("按住说话")) {
                    if (current == 4 && sawAction) return Frame(4, confirm = true, hint = "语音发出了吗？")
                    return target(4)
                }
            }
            "wx_send_photo" -> {
                if (current == 5 && sawAction && chat && !has("预览") && !has("取消"))
                    return Frame(5, confirm = true, hint = "照片发出了吗？")
                if (current >= 4 && (has("预览") || has("完成")) && !chat)
                    return if (has("发送")) target(5) else Frame(5, hint = "自己选择照片或视频")
                if (panel && bottom("相册")) return target(4)
            }
            "wx_location" -> {
                if (current >= 5 && has("结束共享")) return Frame(7, done = true)
                if (current == 6 && sawAction && chat && !has("取消"))
                    return Frame(6, confirm = true, hint = "位置发出了吗？")
                if (current >= 4 && has("发送位置") && has("共享实时位置"))
                    return Frame(5, hint = "自己选发送位置或实时共享")
                if (current >= 5 && !chat && has("发送") && (has("我的位置") || has("取消"))) return target(6)
                if (current >= 5 && !has("发送位置") && (has("共享位置") || has("位置共享"))) return target(7)
                if (panel && bottom("位置")) return target(4)
            }
            "wx_forward_collect" -> {
                if (current == 4 && has("已收藏")) return Frame(4, done = true)
                if (current == 6 && sawAction && chat && !has("取消"))
                    return Frame(6, confirm = true, hint = "已经转发了吗？")
                if (current >= 5 && has("发送") && (has("取消") || has("发送给"))) return target(6)
                if (current >= 4 && (has("选择聊天") || has("发送给"))) return Frame(5)
                if (has("转发") && has("收藏")) return Frame(4, unique("转发"), hint = "选转发，或点收藏自己留着")
                if (chat) return Frame(3)
            }
        }
        if (has("取消") && nodes.any { it.className == "android.widget.EditText" &&
                it.bounds.top < screen.bottom / 3 }) return Frame(2)
        if (chat && at(3).targetFound) return target(3)
        if (at(1).pageMatched) return target(1)
        if (at(0).targetFound) return target(0)
        return if (current == 2) Frame(2, hint = "请自己搜索并选择家人") else unknown
    }
}

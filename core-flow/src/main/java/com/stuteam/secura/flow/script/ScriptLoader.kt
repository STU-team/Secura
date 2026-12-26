package com.stuteam.secura.flow.script

import com.stuteam.secura.recognize.SceneType

/**
 * 话术加载器（纯 Kotlin，可单测）。
 *
 * 从内置话术表按场景取 [SceneScript]，再按步骤索引取单句；
 * 场景缺失、步骤越界、文本为空时回退兜底句，不抛异常、不崩溃。
 *
 * 话术内容来源：`docs/话术库.md` 第三节；改 md 后同步到 [defaultScripts]。
 * Android 层若改为读 res/asset 资源，只需替换数据源，加载与兜底逻辑不变。
 */
class ScriptLoader(
    private val scripts: Map<SceneType, SceneScript> = defaultScripts()
) {

    /** 取整场景话术；无对应场景返回空包（调用方走兜底） */
    fun scriptOf(scene: SceneType): SceneScript =
        scripts[scene] ?: SceneScript()

    /**
     * 取某场景第 [stepIndex] 步的播报文本。
     * @return 命中的语音文本；越界或缺失时返回兜底句，再无兜底返回 null。
     */
    fun speakFor(scene: SceneType, stepIndex: Int): String? {
        val script = scripts[scene] ?: return null
        val step = script.steps.firstOrNull { it.index == stepIndex }
        return when {
            step != null && step.speakText.isNotBlank() -> step.speakText
            else -> script.fallback ?: script.extra
        }
    }

    /** 取某场景第 [stepIndex] 步的屏幕文字；缺失返回 null */
    fun displayFor(scene: SceneType, stepIndex: Int): String? {
        val script = scripts[scene] ?: return null
        return script.steps.firstOrNull { it.index == stepIndex }?.displayText
    }

    /** 兜底话术；无则 null */
    fun fallbackOf(scene: SceneType): String? = scripts[scene]?.fallback

    /** 追加话术（验证码、倒计时等）；无则 null */
    fun extraOf(scene: SceneType): String? = scripts[scene]?.extra

    /** 场景是否为只提示风险、不出点击引导 */
    fun isRiskOnly(scene: SceneType): Boolean = scripts[scene]?.riskOnly ?: false

    companion object {
        /** 内置话术表，与 `docs/话术库.md` 第三节对应；payment、unknown 标记 riskOnly。 */
        fun defaultScripts(): Map<SceneType, SceneScript> {
        val map = mutableMapOf<SceneType, SceneScript>()
        map[SceneType.AD] = SceneScript(
            steps = listOf(
                ScriptStep(1, "这是广告", "这是广告，先别动"),
                ScriptStep(2, "点右上角小叉", "看右上角，点小叉关掉"),
                ScriptStep(3, "点不到就按退出", "叉太小，可以按退出"),
                ScriptStep(4, "回到原来页面", "关掉就回到刚才页面")
            ),
            fallback = "广告关不掉，按下面退出就好"
        )
        map[SceneType.MINI_GAME] = SceneScript(
            steps = listOf(
                ScriptStep(1, "这是小游戏", "这是小游戏，不用管"),
                ScriptStep(2, "按左下角返回", "按左下角返回退出"),
                ScriptStep(3, "看广告就点跳过", "跳出广告，点跳过"),
                ScriptStep(4, "退出不会扣钱", "退出去就不会扣钱")
            ),
            fallback = "老弹回这页，按退出，我陪您回桌面"
        )
        map[SceneType.LIVE_SHOPPING] = SceneScript(
            steps = listOf(
                ScriptStep(1, "这是卖东西页面", "这是在卖东西，先别急"),
                ScriptStep(2, "不买就退出", "不想买，按下面退出"),
                ScriptStep(3, "先看清要付多少", "想买，先看清楚付多少"),
                ScriptStep(4, "付钱先问家人", "付钱前先问问家人")
            ),
            extra = "不用着急"
        )
        map[SceneType.LIVE_STREAM] = SceneScript(
            steps = listOf(
                ScriptStep(1, "这是直播间", "这是直播间，先别送礼物"),
                ScriptStep(2, "不想看就退出", "不想看，点退出直播"),
                ScriptStep(3, "回到原来页面", "退出直播，回到原来页面")
            ),
            fallback = "退不出去，按下面返回键就好"
        )
        map[SceneType.GAME] = SceneScript(
            steps = listOf(
                ScriptStep(1, "这是游戏页面", "这是游戏，不玩就退出"),
                ScriptStep(2, "找退出或返回", "找退出或返回，点一下"),
                ScriptStep(3, "回到原来页面", "退出去，不会扣钱")
            ),
            fallback = "退不出去，按下面返回键就好"
        )
        map[SceneType.CAMERA_SHOOTING] = SceneScript(
            steps = listOf(
                ScriptStep(1, "这是拍摄页面", "这是拍摄页面，不用慌"),
                ScriptStep(2, "不想拍就退出", "找左上角返回或关闭"),
                ScriptStep(3, "退出拍摄页面", "退出去，视频不会乱发")
            ),
            fallback = "退不出去，按下面返回键就好"
        )
        map[SceneType.PAYMENT] = SceneScript(
            steps = listOf(
                ScriptStep(1, "先停，会扣钱", "停一下，这页会扣钱"),
                ScriptStep(2, "别输密码别确认", "别输密码，也别按确认"),
                ScriptStep(3, "按下面退出", "按下面退出这一页"),
                ScriptStep(4, "找家人确认", "出去后问一下家人")
            ),
            fallback = "要验证码的地方，需要谨慎",
            riskOnly = true
        )
        map[SceneType.SETTINGS] = SceneScript(
            steps = listOf(
                ScriptStep(1, "这是手机设置", "这是设置，放心看"),
                ScriptStep(2, "调亮找显示/亮度", "想调亮，找显示或亮度"),
                ScriptStep(3, "连网找无线网络", "想连网，找无线网络"),
                ScriptStep(4, "不懂先别改", "看不明白，先退出来问")
            ),
            fallback = "这一项会清空手机，千万别点"
        )
        map[SceneType.UNKNOWN] = SceneScript(
            steps = listOf(
                ScriptStep(1, "这页没认出来", "这页我没认出来，先别急"),
                ScriptStep(2, "退出或找家人", "按退出，或叫家人来看")
            ),
            riskOnly = true
        )
        return map
        }
    }
}

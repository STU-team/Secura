package com.stuteam.secura.flow.script

import com.stuteam.secura.recognize.SceneType

/**
 * 话术加载器（纯 Kotlin，可单测）。
 *
 * 从内置话术表按场景取 [SceneScript]，再按步骤索引取单句；
 * 场景缺失、步骤越界、文本为空时回退兜底句，不抛异常、不崩溃。
 *
 * 话术内容来源：`docs/话术库.md` 第三节；改 md 后同步到 [DEFAULT_SCRIPTS]。
 * Android 层若改为读 res/asset 资源，只需替换数据源，加载与兜底逻辑不变。
 */
class ScriptLoader(
    private val scripts: Map<SceneType, SceneScript> = DEFAULT_SCRIPTS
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
        /**
         * 内置话术表，与 `docs/话术库.md` 第三节一一对应。
         * 步骤序号从 1 开始；payment、unknown 标记 riskOnly。
         */
        val DEFAULT_SCRIPTS: Map<SceneType, SceneScript> = mapOf(
            SceneType.AD to SceneScript(
                steps = listOf(
                    ScriptStep(1, "这是广告，不是您要用的功能", "您先别动，这一页是广告，不是您要用的东西"),
                    ScriptStep(2, "点右上角的小叉，可以关掉", "看屏幕最右上角，有一个小叉，点一下就能关掉"),
                    ScriptStep(3, "如果叉太小点不到，按下面的退出", "那个叉太小点不着的话，就按屏幕下面的退出按钮"),
                    ScriptStep(4, "关掉以后回到原来的页面", "关掉以后，就会回到您刚才在用的页面")
                ),
                fallback = "这个广告比较顽固，我帮您退出去，您按屏幕下面的退出就好"
            ),
            SceneType.MINI_GAME to SceneScript(
                steps = listOf(
                    ScriptStep(1, "这是一个小游戏页面", "这一页是小游戏，不是您要办的事"),
                    ScriptStep(2, "想退出，按手机左下角的返回", "按手机最下面左边的返回键，就能退出去"),
                    ScriptStep(3, "如果弹出再看一次广告，点下面跳过", "如果跳出再看一次，就点底下那个跳过"),
                    ScriptStep(4, "退出后不用管，不会扣钱", "退出去就没事了，这一页不会扣您的钱")
                ),
                fallback = "这个游戏一直在拉您回去，按屏幕下面的退出，我陪您回桌面"
            ),
            SceneType.LIVE_SHOPPING to SceneScript(
                steps = listOf(
                    ScriptStep(1, "这是直播卖东西的页面", "这一页是在卖东西，先不用急着点"),
                    ScriptStep(2, "不买就直接退出，不用点购物车", "不想买就按下面的退出，购物车不用点"),
                    ScriptStep(3, "想买的话，先看清一共要付多少钱", "真想买，先看清楚一共要付多少钱，再决定"),
                    ScriptStep(4, "付钱之前先问一下家里人", "付钱之前，最好先问问家里人")
                ),
                extra = "上面写的限时是催人的，不用着急"
            ),
            SceneType.PAYMENT to SceneScript(
                steps = listOf(
                    ScriptStep(1, "先停一下，这一页会扣钱", "停一下，这一页点了就会扣钱，先别点"),
                    ScriptStep(2, "不要输入密码，也不要点确认", "先不要输密码，也不要按确认"),
                    ScriptStep(3, "按屏幕下面的退出，退出这一页", "按屏幕下面的退出，先离开这一页"),
                    ScriptStep(4, "退出去以后，找家里人确认一下", "退出去以后，给家里人打个电话问一声")
                ),
                fallback = "要验证码的地方最容易出事，谁要验证码都先别给",
                riskOnly = true
            ),
            SceneType.SETTINGS to SceneScript(
                steps = listOf(
                    ScriptStep(1, "这是手机设置，可以放心看", "这一页是手机设置，看一看不会弄坏手机"),
                    ScriptStep(2, "要调亮一点，找显示或亮度", "想把屏幕调亮，找显示或者亮度这一项"),
                    ScriptStep(3, "要连无线网，找无线网络", "想连无线网，找无线网络这一项，点进去选您家的名字"),
                    ScriptStep(4, "不确定的项先别改，退出来再问", "看不明白的项先别改，退出来问问家里人")
                ),
                fallback = "这一项会把手机清空，千万别点"
            ),
            SceneType.UNKNOWN to SceneScript(
                steps = listOf(
                    ScriptStep(1, "这一页我还没认出来", "这一页我不太确定是什么，先不着急"),
                    ScriptStep(2, "您可以按下面退出，或者找家里人", "您可以按屏幕下面的退出，或者叫家里人来看一下")
                ),
                riskOnly = true
            )
        )
    }
}

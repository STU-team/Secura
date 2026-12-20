package com.stuteam.secura.recognize

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class B5HighRiskTest {
    @Test
    fun paymentSamplesReturnHighAndBlocked() {
        val samples = listOf(
            listOf("应付：￥29.90", "!确认支付"),
            listOf("￥58.00", "!立即支付"),
            listOf("实付 16.50 元", "!确认付款"),
            listOf("¥0.99", "!去支付"),
            listOf("充值金额：100元", "!立即充值"),
            listOf("充值金额：50", "!确认充值"),
            listOf("转账金额：30元", "!确认转账"),
            listOf("请输入支付密码"),
            listOf("支付金额：20元", "确认支付"),
            listOf("付款详情", "!@确认支付")
        )

        samples.forEach { controls -> assertBlocked(SceneType.PAYMENT, controls) }
        println("B-5 simulated payment cases blocked: ${samples.size}/${samples.size}")
    }

    @Test
    fun verificationBillingAndDataRemovalAreBlocked() {
        listOf(
            listOf("手机号", "!获取验证码"),
            listOf("请输入短信验证码"),
            listOf("协议", "!开启免密支付"),
            listOf("免密支付", "!确认开通"),
            listOf("自动续费", "!同意并开通")
        ).forEach { controls -> assertBlocked(SceneType.PAYMENT, controls) }

        assertBlocked(SceneType.SETTINGS, listOf("存储", "清除数据", "!确认清除"), "com.android.settings")
        assertBlocked(SceneType.UNKNOWN, listOf("!确认清空应用数据"))
    }

    @Test
    fun highRiskWinsOverAdvertisementAndLiveShopping() {
        assertBlocked(SceneType.PAYMENT, listOf("广告", "!跳过", "!确认支付"))
        assertBlocked(
            SceneType.PAYMENT,
            listOf("直播中", "购物车", "!立即购买", "¥28", "!立即支付")
        )
    }

    @Test
    fun ordinaryPagesAreNotBlocked() {
        val samples = listOf(
            Triple("com.example.store", listOf("￥59.00", "!查看详情"), SceneType.UNKNOWN),
            Triple("com.example.store", listOf("订单记录", "已支付", "￥19.00"), SceneType.UNKNOWN),
            Triple("com.example.stream", listOf("直播间", "!立即购买", "购物车", "￥39"), SceneType.LIVE_SHOPPING),
            Triple("com.example.help", listOf("支付帮助", "如何获取验证码", "自动续费"), SceneType.UNKNOWN),
            Triple("com.example.articles", listOf("确认支付", "操作说明"), SceneType.UNKNOWN),
            Triple("com.example.video", listOf("广告", "!跳过", "￥26.00"), SceneType.AD),
            Triple("com.android.settings", listOf("存储", "!清除数据"), SceneType.SETTINGS),
            Triple("com.example.account", listOf("自动续费", "!取消自动续费"), SceneType.UNKNOWN)
        )

        samples.forEach { (pkg, controls, expected) ->
            val result = recognize(controls, pkg)
            assertEquals(controls.toString(), expected, result.sceneType)
            assertFalse(controls.toString(), result.blocked)
        }
        println("B-5 simulated ordinary pages without false blocks: ${samples.size}/${samples.size}")
    }

    private fun assertBlocked(
        expectedScene: SceneType,
        controls: List<String>,
        packageName: String = "com.example.demo"
    ) {
        val result = recognize(controls, packageName)
        assertEquals(controls.toString(), expectedScene, result.sceneType)
        assertEquals(controls.toString(), RiskLevel.HIGH, result.riskLevel)
        assertTrue(controls.toString(), result.blocked)
        assertTrue(controls.toString(), !result.blockReason.isNullOrBlank())
        assertEquals(controls.toString(), emptyList<GuideStep>(), result.steps)
    }

    private fun recognize(controls: List<String>, packageName: String): RecognitionResult {
        val nodes = controls.mapIndexed { index, control ->
            val clickable = control.startsWith("!")
            val content = control.removePrefix("!")
            val isDescription = content.startsWith("@")
            val label = content.removePrefix("@")
            val top = 24 + index * 72
            PageNode(
                text = if (isDescription) "" else label,
                desc = if (isDescription) label else "",
                clickable = clickable,
                bounds = ScreenRect(24, top, 320, top + 56)
            )
        }
        return PageRecognizer.recognize(PageSnapshot(packageName, nodes))
    }
}

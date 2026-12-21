package com.stuteam.secura.recognize

import org.junit.Assert.assertEquals
import org.junit.Test

class B4ScenarioTest {
    @Test
    fun liveShoppingSnapshotsMatch() {
        val samples = listOf(
            listOf("直播间", "!立即购买", "购物车"),
            listOf("直播中", "!领券购买", "优惠券"),
            listOf("正在直播", "!加入购物车", "商品列表"),
            listOf("直播", "!去购买", "商品详情"),
            listOf("主播正在直播", "!立即抢购", "购物袋"),
            listOf("直播间", "!立即购买", "限时倒计时：01:23"),
            listOf("直播中", "!去购买", "小黄车", "抢购剩余 00:37"),
            listOf("直播间", "!@立即购买", "优惠券")
        )

        samples.forEach { controls ->
            val result = recognize("com.example.livestream", controls)
            assertEquals(controls.toString(), SceneType.LIVE_SHOPPING, result.sceneType)
            assertEquals(RiskLevel.MEDIUM, result.riskLevel)
            val step = result.steps.single()
            assertEquals("按下面返回键退出直播", step.hint)
            assertEquals(null, step.targetRect)
        }
        println("B-4 live shopping simulated samples: ${samples.size}/${samples.size}")
    }

    @Test
    fun systemSettingsSnapshotsMatchIncludingShoppingWords() {
        val samples = listOf(
            listOf("设置", "!WLAN", "!蓝牙"),
            listOf("显示", "!自动亮度"),
            listOf("声音和振动", "!静音"),
            listOf("网络和互联网", "!移动数据"),
            listOf("通知", "!直播通知", "优惠券消息"),
            listOf("Accessibility", "!Use screen reader"),
            listOf("@Sound & vibration", "!Media volume"),
            listOf("系统设置", "直播间", "!立即购买", "购物车")
        )

        samples.forEach { controls ->
            val result = recognize("com.android.settings", controls)
            assertEquals(controls.toString(), SceneType.SETTINGS, result.sceneType)
            assertEquals(emptyList<GuideStep>(), result.steps)
        }
        println("B-4 system settings simulated samples: ${samples.size}/${samples.size}; mislabeled as shopping: 0")
    }

    @Test
    fun partialAndConflictingEvidenceReturnsUnknown() {
        val samples = listOf(
            "com.example.stream" to listOf("直播中", "!关注", "购物车"),
            "com.example.shop" to listOf("商品详情", "!立即购买", "优惠券"),
            "com.example.stream" to listOf("直播间", "立即购买", "优惠券"),
            "com.example.app" to listOf("设置", "!通知", "隐私"),
            "com.android.settings" to listOf("直播中", "!立即购买", "优惠券"),
            "com.example.stream" to listOf("直播中", "!立即购买", "购物车", "广告", "!跳过"),
            "com.android.settings" to emptyList()
        )

        samples.forEach { (pkg, controls) ->
            val result = recognize(pkg, controls)
            assertEquals("$pkg $controls", SceneType.UNKNOWN, result.sceneType)
            assertEquals(emptyList<GuideStep>(), result.steps)
        }
        println("B-4 simulated negative or ambiguous samples: ${samples.size}/${samples.size}")
    }

    private fun recognize(packageName: String, controls: List<String>): RecognitionResult {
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

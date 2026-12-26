package com.stuteam.secura.recognize

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PageRecognizerTest {
    @Test
    fun simulatedSnapshotReturnsUnknown() {
        val snapshot = PageSnapshot(
            packageName = "com.example.demo",
            nodes = listOf(
                PageNode(
                    text = "查看详情",
                    desc = "打开详情页",
                    clickable = true,
                    bounds = ScreenRect(left = 24, top = 120, right = 280, bottom = 200)
                )
            )
        )

        assertUnknownResult(snapshot)
    }

    @Test
    fun emptySnapshotReturnsUnknown() {
        assertUnknownResult(PageSnapshot(packageName = "", nodes = emptyList()))
    }

    @Test
    fun adLabelAndClickableSkipReturnAd() {
        val snapshot = PageSnapshot(
            packageName = "com.example.demo",
            nodes = listOf(
                PageNode("广告", "", false, ScreenRect(24, 40, 84, 76)),
                PageNode("跳过", "", true, ScreenRect(800, 40, 960, 104))
            )
        )

        val result = PageRecognizer.recognize(snapshot)
        println("Input: $snapshot")
        println("Output: $result")
        assertEquals(SceneType.AD, result.sceneType)
        assertEquals(1, result.steps.size)
        assertArrayEquals(intArrayOf(800, 40, 960, 104), result.steps.single().targetRect)
    }

    @Test
    fun advertisementWithMultipleDifferentExitTargetsDoesNotGuess() {
        val snapshot = PageSnapshot(
            "com.example.demo",
            listOf(
                PageNode("广告", "", false, ScreenRect(24, 40, 84, 76)),
                PageNode("跳过", "", true, ScreenRect(64, 806, 208, 922)),
                PageNode("关闭广告", "", true, ScreenRect(600, 90, 680, 140))
            )
        )

        val result = PageRecognizer.recognize(snapshot)
        assertEquals(SceneType.AD, result.sceneType)
        assertEquals(emptyList<GuideStep>(), result.steps)
    }

    @Test
    fun visibleBaiduAdPopupReturnsCloseIconCoordinates() {
        val result = PageRecognizer.recognize(PageSnapshot("com.heytap.browser", listOf(
            PageNode("弹窗关闭图标", "", true, ScreenRect(592, 252, 648, 310)),
            PageNode("百度网盟推广", "", false, ScreenRect(72, 332, 648, 1332)),
            PageNode("查看详情", "", true, ScreenRect(110, 1208, 610, 1296)),
            PageNode("", "广告", true, ScreenRect(0, 292, 720, 292))
        )))
        assertEquals(SceneType.AD, result.sceneType)
        assertEquals("点这里关闭广告", result.steps.single().hint)
        assertArrayEquals(intArrayOf(592, 252, 648, 310), result.steps.single().targetRect)
    }

    @Test
    fun invisibleAdBehindOrdinaryPopupDoesNotIdentifyAd() {
        assertUnknownResult(PageSnapshot("com.heytap.browser", listOf(
            PageNode("弹窗关闭图标", "", true, ScreenRect(592, 252, 648, 310)),
            PageNode("百度网盟推广", "", false, ScreenRect(0, 0, 0, 0)),
            PageNode("广告", "", false, ScreenRect(0, 0, 0, 0))
        )))
    }

    @Test
    fun nativeBookWelfareImagePopupIdentifiesActualCloseIcon() {
        val dialog = "com.heytap.book:id/layoutUserWelfareDialog"
        val image = PageNode("", "", true, ScreenRect(80, 419, 640, 1129),
            resourceId = "com.heytap.book:id/dialogView", parentResourceId = dialog,
            className = "android.widget.ImageView")
        val close = PageNode("", "", true, ScreenRect(326, 1177, 394, 1245),
            resourceId = "com.heytap.book:id/imgClose", parentResourceId = dialog,
            className = "android.widget.ImageView")

        val result = PageRecognizer.recognize(PageSnapshot("com.heytap.book", listOf(image, close)))
        assertEquals(SceneType.AD, result.sceneType)
        assertArrayEquals(intArrayOf(326, 1177, 394, 1245), result.steps.single().targetRect)
        assertUnknownResult(PageSnapshot("com.heytap.book", listOf(close)))
        assertUnknownResult(PageSnapshot("com.heytap.book", listOf(image, close.copy(parentResourceId = "other"))))
        assertUnknownResult(PageSnapshot("com.example.other", listOf(image, close)))
    }

    @Test
    fun nativeCashRewardPopupReturnsOnlyVerifiedCloseControl() {
        val title = PageNode("恭喜！你收到新人现金红包", "", false, ScreenRect(144, 538, 576, 600))
        val withdrawal = PageNode("可提现至支付宝", "", false, ScreenRect(295, 1106, 463, 1142))
        val close = PageNode("", "", true, ScreenRect(543, 420, 633, 510),
            resourceId = "com.ss.android.article.video:id/chn",
            parentResourceId = "com.ss.android.article.video:id/dwz",
            className = "android.widget.ImageView")
        val open = PageNode("", "", true, ScreenRect(262, 880, 458, 1076),
            resourceId = "com.ss.android.article.video:id/chq",
            parentResourceId = "com.ss.android.article.video:id/dwz",
            className = "android.widget.ImageView")
        val snapshot = PageSnapshot("com.ss.android.article.video", listOf(title, withdrawal, close, open))
        val result = PageRecognizer.recognize(snapshot)

        assertEquals(SceneType.AD, result.sceneType)
        assertEquals(RiskLevel.MEDIUM, result.riskLevel)
        assertArrayEquals(intArrayOf(543, 420, 633, 510), result.steps.single().targetRect)
        assertUnknownResult(snapshot.copy(nodes = listOf(title, close, open)))
        assertUnknownResult(snapshot.copy(nodes = listOf(title, withdrawal, open)))
        assertUnknownResult(snapshot.copy(nodes = listOf(title, withdrawal, close)))
        val litePackage = "com.ss.android.ugc.aweme.lite"
        val liteParent = "$litePackage:id/in5"
        val liteClose = close.copy(resourceId = "$litePackage:id/dm2", parentResourceId = liteParent)
        val liteOpen = open.copy(resourceId = "$litePackage:id/dm5", parentResourceId = liteParent,
            bounds = ScreenRect(262, 883, 458, 1079))
        val lite = PageSnapshot(litePackage, listOf(title, withdrawal, liteClose, liteOpen))
        val liteResult = PageRecognizer.recognize(lite)
        assertEquals(SceneType.AD, liteResult.sceneType)
        assertArrayEquals(intArrayOf(543, 420, 633, 510), liteResult.steps.single().targetRect)
        assertUnknownResult(lite.copy(nodes = listOf(title, withdrawal, liteClose, liteOpen.copy(parentResourceId = "other"))))

    }

    @Test
    fun optionalLoginPromotionGuidesOnlySkip() {
        val skip = PageNode("跳过", "", true, ScreenRect(624, 118, 692, 167))
        val login = PageNode("微信登录", "", true, ScreenRect(328, 705, 462, 751))
        val consent = PageNode("登录即表示同意服务协议与隐私政策", "", false, ScreenRect(120, 608, 600, 640))
        val alternative = PageNode("其他方式登录", "", false, ScreenRect(282, 1278, 438, 1310))
        val snapshot = PageSnapshot("com.xunmeng.pinduoduo", listOf(skip, login, consent, alternative))
        val result = PageRecognizer.recognize(snapshot)
        assertEquals(SceneType.AD, result.sceneType)
        assertEquals(RiskLevel.MEDIUM, result.riskLevel)
        assertEquals("点这里跳过登录", result.steps.single().hint)
        assertArrayEquals(intArrayOf(624, 118, 692, 167), result.steps.single().targetRect)
        assertUnknownResult(snapshot.copy(nodes = listOf(skip, login)))
        assertUnknownResult(snapshot.copy(nodes = listOf(login, consent, alternative)))
    }

    @Test
    fun genericCashLoginPromotionUsesSemanticCloseIdAcrossApps() {
        val close = PageNode("", "", true, ScreenRect(600, 64, 700, 164),
            resourceId = "com.example.any:id/ivClose", className = "android.widget.ImageView")
        val claim = PageNode("微信登录领取32.5元", "", true, ScreenRect(261, 944, 530, 979))
        val alternateLogin = PageNode("手机验证码登录 >", "", true, ScreenRect(247, 1058, 474, 1131))
        val snapshot = PageSnapshot("com.example.any", listOf(close, claim, alternateLogin))
        val result = PageRecognizer.recognize(snapshot)
        assertEquals(SceneType.AD, result.sceneType)
        assertEquals(RiskLevel.MEDIUM, result.riskLevel)
        assertArrayEquals(intArrayOf(600, 64, 700, 164), result.steps.single().targetRect)
        assertUnknownResult(snapshot.copy(nodes = listOf(close, alternateLogin)))
    }

    @Test
    fun genericCommercialPopupWithSemanticCloseIdRecognizesAd() {
        val marker = PageNode("广告", "", false, ScreenRect(420, 360, 490, 396))
        val action = PageNode("立即下载", "", true, ScreenRect(120, 650, 600, 720))
        val close = PageNode("", "", true, ScreenRect(630, 120, 690, 180),
            resourceId = "org.example:id/btn_close")
        val result = PageRecognizer.recognize(PageSnapshot("org.example", listOf(marker, action, close)))
        assertEquals(SceneType.AD, result.sceneType)
        assertArrayEquals(intArrayOf(630, 120, 690, 180), result.steps.single().targetRect)
    }

    @Test
    fun closeOnlyDialogReturnsUnknown() {
        val snapshot = PageSnapshot(
            packageName = "com.example.demo",
            nodes = listOf(
                PageNode("提示", "", false, ScreenRect(96, 200, 280, 244)),
                PageNode("关闭", "", true, ScreenRect(360, 400, 500, 460))
            )
        )

        assertUnknownResult(snapshot)
    }


    @Test
    fun gameLabelsAndClickablePlayReturnMiniGame() {
        assertScene(SceneType.MINI_GAME, gameSnapshot())
    }

    @Test
    fun adWithPlayButtonStillReturnsAd() {
        val snapshot = PageSnapshot(
            packageName = "com.example.demo",
            nodes = listOf(
                PageNode("广告", "", false, ScreenRect(24, 40, 84, 76)),
                PageNode("跳过", "", true, ScreenRect(800, 40, 960, 104)),
                PageNode("开始游戏", "", true, ScreenRect(300, 480, 600, 572))
            )
        )

        val result = PageRecognizer.recognize(snapshot)
        assertEquals(SceneType.AD, result.sceneType)
        assertArrayEquals(intArrayOf(800, 40, 960, 104), result.steps.single().targetRect)
    }

    @Test
    fun gameWithAdLabelStillReturnsMiniGame() {
        val snapshot = gameSnapshot(
            PageNode("广告", "", false, ScreenRect(24, 600, 84, 636))
        )

        assertScene(SceneType.MINI_GAME, snapshot)
    }

    @Test
    fun conflictingAdAndGameEvidenceReturnsUnknown() {
        val snapshot = gameSnapshot(
            PageNode("广告", "", false, ScreenRect(24, 40, 84, 76)),
            PageNode("跳过广告", "", true, ScreenRect(800, 40, 960, 104))
        )

        assertUnknownResult(snapshot)
    }

    @Test
    fun adWithCountdownDescriptionReturnsAd() {
        assertScene(
            SceneType.AD,
            PageSnapshot(
                "com.example.demo",
                listOf(
                    PageNode("赞助广告", "", false, ScreenRect(24, 40, 120, 76)),
                    PageNode("", "跳过广告（8 秒）", true, ScreenRect(800, 40, 960, 104))
                )
            )
        )
    }

    @Test
    fun countdownWithoutAdLabelReturnsUnknown() {
        assertUnknownResult(
            PageSnapshot(
                "com.example.demo",
                listOf(
                    PageNode("新手引导", "", false, ScreenRect(32, 40, 220, 80)),
                    PageNode("跳过 8秒", "", true, ScreenRect(800, 40, 960, 104))
                )
            )
        )
    }

    @Test
    fun playInvitationWithoutGameEvidenceReturnsUnknown() {
        assertUnknownResult(
            PageSnapshot(
                "com.example.demo",
                listOf(
                    PageNode("推荐内容", "", false, ScreenRect(32, 40, 220, 80)),
                    PageNode("立即开玩", "", true, ScreenRect(300, 480, 600, 572))
                )
            )
        )
    }


    @Test
    fun englishGameControlsReturnMiniGame() {
        val snapshot = PageSnapshot(
            "com.example.demo",
            listOf(
                PageNode("", "Play Again", true, ScreenRect(500, 100, 700, 180)),
                PageNode("High Score", "", false, ScreenRect(50, 100, 380, 180)),
                PageNode("How to play: Match tiles on the board.", "", false, ScreenRect(50, 500, 700, 600))
            )
        )

        assertScene(SceneType.MINI_GAME, snapshot)
    }

    @Test
    fun namedGameWithStartAndHelpReturnsMiniGame() {
        val snapshot = PageSnapshot(
            "com.example.demo",
            listOf(
                PageNode("经典连连看", "", false, ScreenRect(50, 40, 300, 90)),
                PageNode("玩法说明", "", true, ScreenRect(50, 200, 300, 260)),
                PageNode("开始游戏", "", true, ScreenRect(50, 300, 300, 360))
            )
        )

        assertScene(SceneType.MINI_GAME, snapshot)
    }

    @Test
    fun newGameAndHelpWithoutScoreReturnUnknown() {
        val snapshot = PageSnapshot(
            "com.example.demo",
            listOf(
                PageNode("New Game", "", true, ScreenRect(500, 100, 700, 180)),
                PageNode("How to play: Read the guide.", "", false, ScreenRect(50, 500, 700, 600))
            )
        )

        assertUnknownResult(snapshot)
    }


    @Test
    fun englishAdCountdownAndLearnMoreReturnAd() {
        assertScene(SceneType.AD, englishVideoSnapshot("Ad: (0:12)", "Learn More"))
    }

    @Test
    fun ordinaryVideoTimerAndLearnMoreReturnUnknown() {
        assertUnknownResult(englishVideoSnapshot("0:12", "Learn More"))
    }

    @Test
    fun adCountdownWithoutClickableAdButtonReturnsUnknown() {
        assertUnknownResult(englishVideoSnapshot("Ad: (0:12)", "Play"))
    }

    private fun englishVideoSnapshot(timer: String, button: String) = PageSnapshot(
        packageName = "com.example.demo",
        nodes = listOf(
            PageNode(timer, "", false, ScreenRect(40, 120, 240, 160)),
            PageNode(button, "", true, ScreenRect(420, 300, 650, 364))
        )
    )


    private fun gameSnapshot(vararg additionalNodes: PageNode) = PageSnapshot(
        packageName = "com.example.demo",
        nodes = listOf(
            PageNode("游戏规则", "", false, ScreenRect(100, 160, 280, 208)),
            PageNode("开始游戏", "", true, ScreenRect(300, 480, 600, 572))
        ) + additionalNodes
    )

    private fun assertScene(expected: SceneType, snapshot: PageSnapshot) {
        val result = PageRecognizer.recognize(snapshot)
        println("Input: $snapshot")
        println("Output: $result")
        assertEquals(expected, result.sceneType)
        if (expected == SceneType.MINI_GAME) {
            val step = result.steps.single()
            assertEquals("按下面返回键退出游戏", step.hint)
            assertEquals(null, step.targetRect)
        } else {
            assertEquals(emptyList<GuideStep>(), result.steps)
        }
    }


    private fun assertUnknownResult(snapshot: PageSnapshot) {
        val result = PageRecognizer.recognize(snapshot)
        println("Input: $snapshot")
        println("Output: $result")
        assertEquals(
            RecognitionResult(
                sceneType = SceneType.UNKNOWN,
                riskLevel = RiskLevel.LOW,
                confidence = 0f,
                title = "未识别页面",
                speakText = ""
            ),
            result
        )
    }
}

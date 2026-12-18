package com.stuteam.secura.recognize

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
        assertEquals(emptyList<GuideStep>(), result.steps)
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

        assertScene(SceneType.AD, snapshot)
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
        assertEquals(emptyList<GuideStep>(), result.steps)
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

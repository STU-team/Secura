package com.stuteam.secura.recognize

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContentExitScenarioTest {

    @Test
    fun liveStreamWithCloseControlHighlightsExit() {
        val result = recognize(
            "com.example.live",
            listOf(
                node("直播中", false, 24, 120),
                node("说点什么...", true, 100, 2100, 700, 2180),
                node("礼物", true, 850, 2100, 950, 2180),
                node("关注", true, 700, 120, 800, 200),
                node("", true, 900, 120, 1000, 220, desc = "关闭")
            )
        )
        assertEquals(SceneType.LIVE_STREAM, result.sceneType)
        val step = result.steps.single()
        assertEquals("点这里退出直播", step.hint)
        assertArrayEquals(intArrayOf(900, 120, 1000, 220), step.targetRect)
    }

    @Test
    fun liveStreamWithoutExitControlFallsBackToBackKey() {
        val result = recognize(
            "com.example.live",
            listOf(
                node("直播中", false, 24, 120),
                node("说点什么...", true, 100, 2100, 700, 2180),
                node("关注", true, 700, 120, 800, 200)
            )
        )
        assertEquals(SceneType.LIVE_STREAM, result.sceneType)
        val step = result.steps.single()
        assertEquals("按下面返回键退出直播", step.hint)
        assertNull(step.targetRect)
    }

    @Test
    fun liveInteractionWithoutLiveHintStillRecognizedWhenStrongEnough() {
        val result = recognize(
            "com.example.live",
            listOf(
                node("说点什么", true, 100, 2100, 700, 2180),
                node("礼物", true, 850, 2100, 950, 2180),
                node("粉丝团", true, 900, 1900, 1000, 1980)
            )
        )
        assertEquals(SceneType.LIVE_STREAM, result.sceneType)
    }

    @Test
    fun liveTabPreviewRecognizedAsLiveStream() {
        val result = recognize(
            "com.ss.android.ugc.aweme",
            listOf(
                node("直播", false, 40, 90, 120, 150),
                node("直播中", false, 30, 1320, 160, 1380),
                node("点击进入直播间", true, 200, 1020, 520, 1120),
                node("说点什么...", true, 100, 1500, 500, 1560)
            )
        )
        assertEquals(SceneType.LIVE_STREAM, result.sceneType)
        assertEquals("按下面返回键退出直播", result.steps.single().hint)
    }

    @Test
    fun liveShoppingKeepsPrecedenceAndGuidesExit() {
        val result = recognize(
            "com.example.live",
            listOf(
                node("直播中", false, 24, 120),
                node("说点什么", true, 100, 2100, 700, 2180),
                node("立即购买", true, 800, 2200, 1000, 2300),
                node("购物车", true, 600, 2200, 760, 2300),
                node("返回", true, 24, 120, 120, 220)
            )
        )
        assertEquals(SceneType.LIVE_SHOPPING, result.sceneType)
        val step = result.steps.single()
        assertEquals("点这里退出直播", step.hint)
        assertArrayEquals(intArrayOf(24, 120, 120, 220), step.targetRect)
    }

    @Test
    fun gameCategoryWithSparseTreeStillRecognizesAndGuidesBack() {
        val result = PageRecognizer.recognize(
            PageSnapshot("com.example.game", emptyList(), isGameCategory = true)
        )
        assertEquals(SceneType.GAME, result.sceneType)
        val step = result.steps.single()
        assertEquals("按下面返回键退出游戏", step.hint)
        assertNull(step.targetRect)
    }

    @Test
    fun gameUiLabelsHighlightExitGameControl() {
        val result = recognize(
            "com.example.game",
            listOf(
                node("开始游戏", true, 300, 1200, 700, 1320),
                node("每日任务", false, 100, 300, 400, 360),
                node("退出游戏", true, 700, 150, 860, 230)
            )
        )
        assertEquals(SceneType.GAME, result.sceneType)
        val step = result.steps.single()
        assertEquals("点这里退出游戏", step.hint)
        assertArrayEquals(intArrayOf(700, 150, 860, 230), step.targetRect)
    }

    @Test
    fun gameCategoryPromotionUsesAdCloseInsteadOfGameGuide() {
        val result = recognize(
            "com.example.game",
            listOf(
                node("广告", false, 24, 120),
                node("跳过", true, 900, 120, 1000, 220)
            ),
            isGameCategory = true
        )
        assertEquals(SceneType.AD, result.sceneType)
        assertArrayEquals(intArrayOf(900, 120, 1000, 220), result.steps.single().targetRect)
    }

    @Test
    fun effectShootingPageHighlightsCloseControl() {
        val result = recognize(
            "com.example.shortvideo",
            listOf(
                node("特效", true, 100, 2200, 240, 2300),
                node("拍摄", true, 450, 2200, 630, 2300),
                node("美颜", true, 800, 2200, 950, 2300),
                node("", true, 30, 110, 130, 210, resourceId = "com.example.shortvideo:id/ivClose")
            )
        )
        assertEquals(SceneType.CAMERA_SHOOTING, result.sceneType)
        val step = result.steps.single()
        assertEquals("点这里退出拍摄", step.hint)
        assertArrayEquals(intArrayOf(30, 110, 130, 210), step.targetRect)
    }

    @Test
    fun instantMiniGamePackageRecognizesGamePage() {
        val result = recognize(
            "com.nearme.instant.platform",
            listOf(
                node("五子棋", false, 280, 360, 440, 440),
                node("开始游戏", true, 160, 840, 560, 940)
            )
        )
        assertEquals(SceneType.MINI_GAME, result.sceneType)
        assertEquals("按下面返回键退出游戏", result.steps.single().hint)
        assertNull(result.steps.single().targetRect)
    }

    @Test
    fun effectShootingPagePrefersBackOverCloseControl() {
        val result = recognize(
            "com.example.shortvideo",
            listOf(
                node("特效", true, 100, 2200, 240, 2300),
                node("拍摄", true, 450, 2200, 630, 2300),
                node("关闭", true, 900, 120, 1000, 220),
                node("返回", true, 24, 120, 120, 220)
            )
        )
        assertEquals(SceneType.CAMERA_SHOOTING, result.sceneType)
        assertArrayEquals(intArrayOf(24, 120, 120, 220), result.steps.single().targetRect)
    }

    @Test
    fun gameSurfaceWithSingleGameLabelRecognizesGame() {
        val result = PageRecognizer.recognize(
            PageSnapshot(
                "com.example.game",
                listOf(
                    PageNode("", "", false, ScreenRect(0, 0, 1080, 2400), className = "android.view.SurfaceView"),
                    node("每日任务", false, 100, 300, 400, 360)
                )
            )
        )
        assertEquals(SceneType.GAME, result.sceneType)
    }

    @Test
    fun cameraPackageWithSparseTreeFallsBackToBackKey() {
        val result = PageRecognizer.recognize(
            PageSnapshot("com.oplus.camera", listOf(node("拍摄", true, 450, 2200, 630, 2300)))
        )
        assertEquals(SceneType.CAMERA_SHOOTING, result.sceneType)
        val step = result.steps.single()
        assertEquals("按下面返回键退出拍摄", step.hint)
        assertNull(step.targetRect)
    }

    @Test
    fun exitTargetPrefersCloseOverNonExitControls() {
        val result = recognize(
            "com.example.game",
            listOf(
                node("每日任务", false, 100, 300, 400, 360),
                node("开始游戏", true, 300, 1200, 700, 1320),
                node("分享", true, 30, 120, 130, 220),
                node("返回", true, 900, 120, 1000, 220)
            )
        )
        assertEquals(SceneType.GAME, result.sceneType)
        assertArrayEquals(intArrayOf(900, 120, 1000, 220), result.steps.single().targetRect)
    }

    private fun recognize(
        packageName: String,
        nodes: List<PageNode>,
        isGameCategory: Boolean = false
    ) = PageRecognizer.recognize(PageSnapshot(packageName, nodes, isGameCategory))

    private fun node(
        text: String,
        clickable: Boolean,
        left: Int,
        top: Int,
        right: Int = left + 120,
        bottom: Int = top + 80,
        desc: String = "",
        resourceId: String = ""
    ) = PageNode(
        text = text,
        desc = desc,
        clickable = clickable,
        bounds = ScreenRect(left, top, right, bottom),
        resourceId = resourceId
    )
}
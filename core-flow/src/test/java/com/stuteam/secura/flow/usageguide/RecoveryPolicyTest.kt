package com.stuteam.secura.flow.usageguide

import com.stuteam.secura.recognize.ScreenRect
import com.stuteam.secura.recognize.usageguide.model.RegionHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryPolicyTest {

    private val rect = ScreenRect(100, 200, 300, 400)

    private fun guideHistory() = listOf(
        PathEntry("com.tencent.mm", onGuidePath = false),
        PathEntry("com.android.settings", onGuidePath = true, label = "系统设置"),
        PathEntry("com.tencent.mm", onGuidePath = false)
    )

    private fun lostSnapshot(
        history: List<PathEntry> = guideHistory(),
        pkg: String? = "com.tencent.mm",
        unknown: Boolean = false,
        stepIndex: Int = 2
    ) = RecoverySnapshot(
        currentPackage = pkg,
        onGuidePage = false,
        pageUnknown = unknown,
        history = history,
        stepIndex = stepIndex
    )

    // ------------------------------------------------------------------
    // 在正确页面
    // ------------------------------------------------------------------

    @Test
    fun `on track with valid rect returns highlight and zero failures`() {
        val d = RecoveryPolicy.evaluate(
            RecoverySnapshot(onGuidePage = true, targetFound = true, targetRect = rect)
        )
        assertEquals(RecoveryAction.ON_TRACK, d.action)
        assertEquals(rect, d.targetRect)
        assertEquals(0, d.consecutiveBackFailures)
        assertFalse(d.autoClick)
    }

    @Test
    fun `found target with invalid rect never draws misleading highlight`() {
        val bad = ScreenRect(300, 400, 100, 200) // right<=left
        val d = RecoveryPolicy.evaluate(
            RecoverySnapshot(onGuidePage = true, targetFound = true, targetRect = bad)
        )
        assertEquals(RecoveryAction.ON_TRACK, d.action)
        assertNull(d.targetRect)
    }

    @Test
    fun `missing target exhausted with bottom hint suggests scroll up`() {
        val d = RecoveryPolicy.evaluate(
            RecoverySnapshot(
                onGuidePage = true,
                targetFound = false,
                targetSearchExhausted = true,
                regionHint = RegionHint.BOTTOM
            )
        )
        assertEquals(RecoveryAction.SCROLL_TO_FIND, d.action)
        assertEquals(ScrollDirection.UP, d.scrollDirection)
        assertTrue(d.message.contains("向上滑"))
        assertNull(d.targetRect)
        assertFalse(d.autoClick)
    }

    @Test
    fun `missing target before search exhausted does not disturb`() {
        val d = RecoveryPolicy.evaluate(
            RecoverySnapshot(onGuidePage = true, targetFound = false, targetSearchExhausted = false)
        )
        assertEquals(RecoveryAction.ON_TRACK, d.action)
        assertNull(d.targetRect)
    }

    @Test
    fun `step without targets is on track even when target not found`() {
        val d = RecoveryPolicy.evaluate(
            RecoverySnapshot(
                onGuidePage = true,
                targetFound = false,
                targetSearchExhausted = true,
                stepHasNoTarget = true
            )
        )
        assertEquals(RecoveryAction.ON_TRACK, d.action)
    }

    // ------------------------------------------------------------------
    // 走丢与返回
    // ------------------------------------------------------------------

    @Test
    fun `first two lost pages suggest self back with destination`() {
        val first = RecoveryPolicy.evaluate(lostSnapshot(), consecutiveBackFailures = 0)
        assertEquals(RecoveryAction.GO_BACK_HINT, first.action)
        assertEquals(1, first.consecutiveBackFailures)
        assertTrue(first.message.contains("系统设置"))
        assertNull(first.targetRect)
        assertFalse(first.autoClick)

        val second = RecoveryPolicy.evaluate(lostSnapshot(), consecutiveBackFailures = 1)
        assertEquals(RecoveryAction.GO_BACK_HINT, second.action)
        assertEquals(2, second.consecutiveBackFailures)
    }

    @Test
    fun `third consecutive lost page stops loop and suggests restart from step`() {
        val d = RecoveryPolicy.evaluate(
            lostSnapshot(stepIndex = 2),
            consecutiveBackFailures = 2
        )
        assertEquals(RecoveryAction.RESTART_FROM_STEP, d.action)
        assertEquals(2, d.restartStepIndex)
        assertTrue(d.message.contains("第 3 步"))
        assertNull(d.targetRect)
        assertFalse(d.autoClick)
    }

    @Test
    fun `completely unknown without history gives safe exit`() {
        val d = RecoveryPolicy.evaluate(
            lostSnapshot(pkg = null, unknown = true, history = emptyList())
        )
        assertEquals(RecoveryAction.SAFE_EXIT_HINT, d.action)
        assertTrue(d.message.contains("退出练习") || d.message.contains("Home"))
        assertNull(d.targetRect)
        assertFalse(d.autoClick)
    }

    @Test
    fun `unknown package but with guide history still tries back first`() {
        val d = RecoveryPolicy.evaluate(
            lostSnapshot(pkg = "com.unknown.app", unknown = true, history = guideHistory())
        )
        assertEquals(RecoveryAction.GO_BACK_HINT, d.action)
    }

    @Test
    fun `back destination uses nearest guide history entry ignoring later off-path pages`() {
        val d = RecoveryPolicy.evaluate(lostSnapshot())
        assertTrue(d.message.contains("系统设置"))
    }

    @Test
    fun `known package shows chinese name and unknown package is not read aloud`() {
        val wechat = RecoveryPolicy.evaluate(
            lostSnapshot(history = listOf(PathEntry("com.tencent.mm", true)))
        )
        assertTrue(wechat.message.contains("微信"))

        val unknown = RecoveryPolicy.evaluate(
            lostSnapshot(history = listOf(PathEntry("com.foo.bar", true)))
        )
        assertFalse(unknown.message.contains("com.foo.bar"))
        assertTrue(unknown.message.contains("上一页"))
    }

    // ------------------------------------------------------------------
    // 滚动方向
    // ------------------------------------------------------------------

    @Test
    fun `scroll direction mapping follows target position`() {
        assertEquals(ScrollDirection.UP, RecoveryPolicy.inferScrollDirection(RegionHint.BOTTOM))
        assertEquals(ScrollDirection.UP, RecoveryPolicy.inferScrollDirection(RegionHint.BOTTOM_LEFT))
        assertEquals(ScrollDirection.DOWN, RecoveryPolicy.inferScrollDirection(RegionHint.TOP))
        assertEquals(ScrollDirection.DOWN, RecoveryPolicy.inferScrollDirection(RegionHint.TOP_RIGHT))
        assertEquals(ScrollDirection.LEFT, RecoveryPolicy.inferScrollDirection(RegionHint.RIGHT))
        assertEquals(ScrollDirection.RIGHT, RecoveryPolicy.inferScrollDirection(RegionHint.LEFT))
        assertEquals(ScrollDirection.VERTICAL_ANY, RecoveryPolicy.inferScrollDirection(RegionHint.CENTER))
        assertEquals(ScrollDirection.VERTICAL_ANY, RecoveryPolicy.inferScrollDirection(null))
    }

    @Test
    fun `explicit scroll direction overrides region hint`() {
        val d = RecoveryPolicy.evaluate(
            RecoverySnapshot(
                onGuidePage = true,
                targetFound = false,
                targetSearchExhausted = true,
                regionHint = RegionHint.BOTTOM,
                suggestedScroll = ScrollDirection.HORIZONTAL_ANY
            )
        )
        assertEquals(ScrollDirection.HORIZONTAL_ANY, d.scrollDirection)
        assertTrue(d.message.contains("左右滑动"))
    }

    // ------------------------------------------------------------------
    // 会话计数
    // ------------------------------------------------------------------

    @Test
    fun `session counts back failures and resets when back on track`() {
        val session = RecoverySession()
        val lost = lostSnapshot()

        assertEquals(RecoveryAction.GO_BACK_HINT, session.evaluate(lost).action)
        assertEquals(RecoveryAction.GO_BACK_HINT, session.evaluate(lost).action)
        assertEquals(RecoveryAction.RESTART_FROM_STEP, session.evaluate(lost).action)

        val onTrack = RecoverySnapshot(onGuidePage = true, targetFound = true, targetRect = rect)
        assertEquals(RecoveryAction.ON_TRACK, session.evaluate(onTrack).action)

        // 清零后重新走丢，前两次仍是返回提示，不会直接重启。
        assertEquals(RecoveryAction.GO_BACK_HINT, session.evaluate(lost).action)
    }

    @Test
    fun `scroll finding does not count as back failure`() {
        val session = RecoverySession()
        val scroll = RecoverySnapshot(
            onGuidePage = true,
            targetFound = false,
            targetSearchExhausted = true,
            regionHint = RegionHint.BOTTOM
        )
        repeat(3) { assertEquals(RecoveryAction.SCROLL_TO_FIND, session.evaluate(scroll).action) }

        val lost = lostSnapshot()
        val first = session.evaluate(lost)
        assertEquals(RecoveryAction.GO_BACK_HINT, first.action)
        assertEquals(1, first.consecutiveBackFailures)
    }

    @Test
    fun `restart suggestion stays sticky until back on track or step change`() {
        val session = RecoverySession()
        val lost = lostSnapshot()
        repeat(3) { session.evaluate(lost) }
        assertEquals(RecoveryAction.RESTART_FROM_STEP, session.evaluate(lost).action)
        assertEquals(RecoveryAction.RESTART_FROM_STEP, session.evaluate(lost).action)

        session.evaluate(lost, stepId = "s2") // 换步清零
        assertEquals(RecoveryAction.GO_BACK_HINT, session.evaluate(lost, stepId = "s2").action)
    }

    @Test
    fun `reset clears session`() {
        val session = RecoverySession()
        val lost = lostSnapshot()
        repeat(3) { session.evaluate(lost) }
        session.reset()
        assertEquals(RecoveryAction.GO_BACK_HINT, session.evaluate(lost).action)
    }
}

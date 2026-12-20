package com.stuteam.secura.flow

import com.stuteam.secura.recognize.GuideStep
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionHitDetectorTest {

    private val detector = ActionHitDetector(tolerancePx = 12)

    /** 目标矩形 [100, 200, 200, 300] */
    private val step = GuideStep(1, "点小叉", intArrayOf(100, 200, 200, 300))

    @Test
    fun `tap inside target is on target`() {
        val r = detector.hit(step, TapPoint(150, 250))
        assertEquals(HitResult.OnTarget, r)
    }

    @Test
    fun `tap within tolerance still counts as on target`() {
        // 左边缘外 5 像素，在容差内
        val r = detector.hit(step, TapPoint(96, 250))
        assertEquals(HitResult.OnTarget, r)
    }

    @Test
    fun `tap near but outside is missed target`() {
        // 目标右侧约 40 像素，在两倍容差周边内
        val r = detector.hit(step, TapPoint(240, 250))
        assertEquals(HitResult.MissedTarget, r)
    }

    @Test
    fun `tap far away is outside area`() {
        val r = detector.hit(step, TapPoint(800, 900))
        assertEquals(HitResult.OutsideArea, r)
    }

    @Test
    fun `null rect is no target rect`() {
        val noRect = GuideStep(1, "只给文字", null)
        assertEquals(HitResult.NoTargetRect, detector.hit(noRect, TapPoint(10, 10)))
        assertEquals(HitResult.NoTargetRect, detector.hit(null, TapPoint(10, 10)))
    }

    @Test
    fun `degenerate rect is no target rect`() {
        val bad = GuideStep(1, "坏矩形", intArrayOf(200, 300, 100, 200))
        assertEquals(HitResult.NoTargetRect, detector.hit(bad, TapPoint(150, 250)))
    }
}

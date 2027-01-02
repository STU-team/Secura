package com.stuteam.secura.usageguide

import com.stuteam.secura.capture.WechatFontTrack
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class WechatFontTrackTest {
    private fun read(index: Int, shift: Int = 0, ticks: Boolean = true, dark: Boolean = false,
                     thumb: Boolean = true): WechatFontTrack.Reading? {
        val px = IntArray(720 * 220) { i ->
            val x = i % 720
            val y = i / 720 - 110
            val dx = x - (60 + index * 100 + shift)
            val shade = when {
                thumb && dx * dx + y * y <= 26 * 26 -> 255
                x in 60..660 && abs(y) <= 1 -> 128
                ticks && x in 60..660 && (x - 60) % 100 == 0 && abs(y) <= 8 -> 128
                else -> 235
            }
            if (dark) 255 - shade else shade
        }
        return WechatFontTrack.detect(720, 220, 1300, px)
    }

    @Test fun wechatWhiteThumbUsesTickSpacingAndSymmetricShadow() {
        for (index in 0..7) {
            val center = 54 + 87 * index
            val pixels = IntArray(720 * 320) { i ->
                val x = i % 720
                val y = i / 720 - 248
                when {
                    abs(x - center) < 19 -> 255
                    abs(x - center) in 19..23 && abs(y) < 15 -> 243
                    x in 53..664 && abs(y) <= 1 -> 182
                    x in 53..664 && (x - 53) % 87 <= 1 && abs(y) <= 8 -> 183
                    else -> 255
                }
            }
            val found = checkNotNull(WechatFontTrack.detect(720, 320, 1280, pixels))
            assertEquals(index, found.index)
            assertEquals(7, found.maximum)
        }
    }

    @Test fun endpointsDirectionAndJitter() {
        for (i in listOf(0, 3, 4, 3, 6)) {
            val result = checkNotNull(read(i, shift = 1, dark = i == 4))
            assertEquals(i, result.index)
            assertEquals(6, result.maximum)
            assertTrue(result.bounds.top < 1410 && result.bounds.bottom > 1410)
        }
    }

    @Test fun noGuessFromSeparatorOrMissingThumb() {
        assertNull(read(2, ticks = false))
        assertNull(read(2, thumb = false))
        assertNull(read(2, shift = 40))
        assertNull(WechatFontTrack.detect(720, 220, 1300, intArrayOf()))
    }
}

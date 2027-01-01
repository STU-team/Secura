package com.stuteam.secura.capture

import com.stuteam.secura.recognize.ScreenRect
import kotlin.math.abs

/** 仅接收已核验通讯录页的右上角图标带，不做文字识别。 */
internal object ContactSearchIcon {
    fun find(px: IntArray, width: Int, height: Int, left: Int, top: Int, screen: Int): ScreenRect? {
        if (screen !in 320..4096 || width !in 1..screen || height !in 1..screen ||
            px.size != width * height) return null
        val seen = BooleanArray(px.size)
        val queue = IntArray(px.size)
        val targets = mutableListOf<ScreenRect>()
        fun ink(i: Int): Boolean {
            val c = px[i]
            val ref = px[i / width * width]
            return abs((c and 255) - (ref and 255)) >= 55 &&
                abs(((c ushr 16) and 255) - ((ref ushr 16) and 255)) >= 55
        }
        for (seed in px.indices) {
            if (seen[seed] || !ink(seed)) continue
            var n = 1
            var cursor = 0
            queue[0] = seed
            seen[seed] = true
            var l = width
            var r = 0
            var t = height
            var b = 0
            while (cursor < n) {
                val i = queue[cursor++]
                val x = i % width
                val y = i / width
                l = minOf(x,l); r = maxOf(x,r); t = minOf(y,t); b = maxOf(y,b)
                for (v in maxOf(0,y-1)..minOf(height-1,y+1)) {
                    for (u in maxOf(0,x-1)..minOf(width-1,x+1)) {
                        val j = v * width + u
                        if (!seen[j] && ink(j)) { seen[j] = true; queue[n++] = j }
                    }
                }
            }
            val size = r - l + 1
            if (size !in screen / 30..screen / 13 || abs(b - t + 1 - size) > size / 6 ||
                n !in size * size / 10..size * size / 2) continue
            fun mark(x: Int, y: Int): Boolean {
                val midX = l + x * size / 100
                val midY = t + y * size / 100
                val d = size / 12
                return (maxOf(l,midX-d)..minOf(r,midX+d)).any { u ->
                    (maxOf(t,midY-d)..minOf(b,midY+d)).any { v -> ink(v * width + u) }
                }
            }
            if (!mark(40,4) || !mark(4,40) || !mark(79,40) || !mark(40,79) ||
                !mark(92,92) || mark(40,40) || mark(92,8) || mark(8,92)) continue
            val cx = left + (l+r)/2
            val cy = top + (t+b)/2
            val pad = screen / 20
            if (cx in screen * 2 / 3..screen-pad && cy in screen / 10..screen / 4)
                targets += ScreenRect(cx-pad,cy-pad,cx+pad,cy+pad)
        }
        return targets.singleOrNull()
    }
}

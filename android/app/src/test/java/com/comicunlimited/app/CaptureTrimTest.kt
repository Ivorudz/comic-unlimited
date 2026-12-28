package com.comicunlimited.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** Recortar las capturas del lector de Marvel: solo el dibujo, sin las franjas de alrededor. */
class CaptureTrimTest {
    private val w = 400
    private val h = 860
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun screen(color: Int) = IntArray(w * h) { color }

    private fun IntArray.fill(l: Int, t: Int, r: Int, b: Int, paint: (Int, Int) -> Int): IntArray {
        for (y in t until b) for (x in l until r) this[y * w + x] = paint(x, y)
        return this
    }
    private val art = { x: Int, y: Int -> rgb((x * 7 + y * 3) % 256, (x * y) % 256, (y * 5) % 256) }

    private fun near(box: CaptureTrim.Box, l: Int, t: Int, r: Int, b: Int) {
        assertTrue("$box", abs(box.left - l) <= 3 && abs(box.top - t) <= 3 && abs(box.right - r) <= 3 && abs(box.bottom - b) <= 3)
    }
    private fun find(px: IntArray, tolerance: Int = CaptureTrim.EXACT) = CaptureTrim.find(px, w, h, tolerance)

    @Test fun pageWithBlackBars() = near(find(screen(rgb(0, 0, 0)).fill(0, 130, 400, 730, art)), 0, 130, 400, 730)

    @Test fun panelWithColoredMask() = near(find(screen(rgb(230, 220, 200)).fill(20, 300, 380, 520, art)), 20, 300, 380, 520)

    @Test fun barsAndWhiteMargin() =
        near(find(screen(rgb(0, 0, 0)).fill(0, 130, 400, 730) { _, _ -> rgb(255, 255, 255) }.fill(14, 150, 386, 710, art)), 14, 150, 386, 710)

    @Test fun differentBars() =
        near(find(screen(rgb(0, 0, 0)).fill(0, 430, 400, 860) { _, _ -> rgb(255, 255, 255) }.fill(0, 200, 400, 640, art)), 0, 200, 400, 640)

    @Test fun savedAsJpg() {
        val random = Random(4)
        val px = screen(rgb(10, 10, 10)).fill(0, 130, 400, 730, art)
        for (i in px.indices) if (i / w !in 130 until 730) { val v = 10 + random.nextInt(-8, 9); px[i] = rgb(v, v, v) }
        near(find(px, CaptureTrim.SAVED), 0, 130, 400, 730)
    }

    @Test fun nothingToTrim() = assertEquals(CaptureTrim.Box(0, 0, w, h), find(screen(0).fill(0, 0, w, h, art)))

    @Test fun allBlackStaysWhole() = assertEquals(CaptureTrim.Box(0, 0, w, h), find(screen(rgb(0, 0, 0))))

    @Test fun tinyLeftoverStaysWhole() =
        assertEquals(CaptureTrim.Box(0, 0, w, h), find(screen(rgb(0, 0, 0)).fill(190, 400, 210, 420, art)))
}

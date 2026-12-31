package com.tetherlut.edit.inpaint

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InpaintRegionTest {
    @Test
    fun expandsByMax32OrHalfLongSide() {
        // 20x20 box: margin = max(32, 10) = 32
        assertEquals(IntRect(68, 68, 152, 152), InpaintRegion.workRect(IntRect(100, 100, 120, 120), 1000, 1000))
        // 200x100 box: margin = max(32, 100) = 100
        assertEquals(IntRect(200, 400, 600, 700), InpaintRegion.workRect(IntRect(300, 500, 500, 600), 1000, 1000))
    }

    @Test
    fun clampsToImage() {
        assertEquals(IntRect(0, 0, 52, 52), InpaintRegion.workRect(IntRect(5, 5, 20, 20), 400, 400))
        assertEquals(IntRect(0, 0, 400, 400), InpaintRegion.workRect(IntRect(0, 0, 400, 400), 400, 400))
    }

    @Test
    fun featheredAlphaIsFullInHoleTouchingBorders() {
        val w = 30
        val h = 30
        val mask = ByteArray(w * h)
        for (y in 0 until 10) for (x in 0 until 10) mask[y * w + x] = 255.toByte()
        for (y in 20 until 30) for (x in 20 until 30) mask[y * w + x] = 255.toByte()
        val p = InpaintRegion.toPatch(IntArray(w * h), mask, w, h)
        for (i in mask.indices) if (mask[i].toInt() != 0) assertEquals(255, p[i] ushr 24, "px $i")
    }

    @Test
    fun scaleFor2048() {
        assertEquals(1f, InpaintRegion.workScale(IntRect(0, 0, 2048, 100)))
        assertEquals(0.5f, InpaintRegion.workScale(IntRect(0, 0, 4096, 100)))
        assertEquals(0.5f, InpaintRegion.workScale(IntRect(0, 0, 100, 4096)))
    }

    @Test
    fun featheredPatchAlphaIsOneInsideMaskAndFadesOutside() {
        val w = 40
        val h = 40
        val mask = ByteArray(w * h)
        for (y in 15 until 25) for (x in 15 until 25) mask[y * w + x] = 255.toByte()
        val img = IntArray(w * h) { 0xFF102030.toInt() }
        val p = InpaintRegion.toPatch(img, mask, w, h)
        fun a(x: Int, y: Int) = p[y * w + x] ushr 24
        assertEquals(255, a(15, 15))
        assertEquals(255, a(20, 20))
        assertTrue(a(13, 20) in 1..254)
        assertEquals(0, a(2, 2))
        assertEquals(0x102030, p[20 * w + 20] and 0xFFFFFF)
    }

    @Test
    fun growWidensTheMaskSoTheHaloIsFilledToo() {
        val w = 40
        val h = 20
        val m = ByteArray(w * h)
        m[10 * w + 20] = -1
        val g = InpaintRegion.grow(m, w, h, 2)
        assertEquals(25, g.count { it.toInt() != 0 })
        assertTrue(g[8 * w + 18].toInt() != 0 && g[12 * w + 22].toInt() != 0)
        assertEquals(0, g[10 * w + 23].toInt())
        assertEquals(2, InpaintRegion.growPx(100, 50))
        assertEquals(8, InpaintRegion.growPx(2048, 1000))
    }
}

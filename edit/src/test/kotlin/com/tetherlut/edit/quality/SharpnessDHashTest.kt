package com.tetherlut.edit.quality

import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.inpaint.IntRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SharpnessDHashTest {
    private fun checker(w: Int, h: Int) =
        ByteArray(w * h) { i -> if (((i % w) + (i / w)) % 2 == 0) 0 else 255.toByte() }

    private fun boxBlur(src: ByteArray, w: Int, h: Int, r: Int): ByteArray {
        val out = ByteArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0
            var n = 0
            for (dy in -r..r) for (dx in -r..r) {
                val xx = x + dx
                val yy = y + dy
                if (xx in 0 until w && yy in 0 until h) {
                    s += src[yy * w + xx].toInt() and 0xFF
                    n++
                }
            }
            out[y * w + x] = (s / n).toByte()
        }
        return out
    }

    @Test
    fun flatIsZero() {
        val g = ByteArray(64 * 64) { 100 }
        assertEquals(0f, Sharpness.laplacianVariance(g, 64, 64, IntRect(0, 0, 64, 64)), 1e-6f)
    }

    @Test
    fun checkerboardIsSharp() {
        val g = checker(64, 64)
        assertTrue(Sharpness.laplacianVariance(g, 64, 64, IntRect(0, 0, 64, 64)) > 10000f)
    }

    @Test
    fun blurReducesVariance() {
        val g = checker(64, 64)
        val sharp = Sharpness.laplacianVariance(g, 64, 64, IntRect(0, 0, 64, 64))
        val soft = Sharpness.laplacianVariance(boxBlur(g, 64, 64, 2), 64, 64, IntRect(0, 0, 64, 64))
        assertTrue(soft < 0.2f * sharp, "soft=$soft sharp=$sharp")
    }

    @Test
    fun regionWithoutFacesIsCentral60() {
        val r = Sharpness.region(null, 100, 200)
        assertEquals(IntRect(20, 40, 80, 160), r)
        val a = PhotoAnalysis(imageW = 100, imageH = 200, faces = emptyList(), maskW = 1, maskH = 1)
        assertEquals(IntRect(20, 40, 80, 160), Sharpness.region(a, 100, 200))
    }

    @Test
    fun regionAroundFaceExpandedAndClamped() {
        // mặt tổng hợp: mọi điểm ở 0.5 trừ vài điểm; khung bao là min/max của 478 điểm
        val face = syntheticFace(1000, 1000, 0.3f)
        val a = PhotoAnalysis(imageW = 1000, imageH = 1000, faces = listOf(face), maskW = 1, maskH = 1)
        val r = Sharpness.region(a, 500, 500)
        // x: 0.5 -> (mx-200)/1000=0.3 .. 0.7; y: 0.5 ± 0.0.. ; nới 20%
        assertEquals(500 * 0.3f - 0.2f * 500 * 0.4f, r.left.toFloat(), 2f)
        assertEquals(500 * 0.7f + 0.2f * 500 * 0.4f, r.right.toFloat(), 2f)
        assertTrue(r.top >= 0 && r.bottom <= 500 && r.height > 0)
        val edge = Sharpness.region(a, 10, 10)
        assertTrue(edge.left >= 0 && edge.right <= 10)
    }

    @Test
    fun dHashSameAndBrighter() {
        val w = 90
        val h = 80
        val g = ByteArray(w * h) { i -> (((i % w) * 2 + (i / w) * (if ((i / w) % 3 == 0) 3 else 1)) % 200).toByte() }
        val brighter = ByteArray(w * h) { i -> (((g[i].toInt() and 0xFF) * 1.1f).toInt().coerceAtMost(255)).toByte() }
        assertEquals(0, DHash.distance(DHash.of(g, w, h), DHash.of(g, w, h)))
        assertTrue(DHash.distance(DHash.of(g, w, h), DHash.of(brighter, w, h)) <= 4)
    }

    @Test
    fun dHashDifferentImages() {
        val w = 90
        val h = 80
        val horiz = ByteArray(w * h) { i -> ((i % w) * 255 / (w - 1)).toByte() }
        val vert = ByteArray(w * h) { i -> ((i / w) * 255 / (h - 1)).toByte() }
        assertTrue(DHash.distance(DHash.of(horiz, w, h), DHash.of(vert, w, h)) >= 20)
    }
}

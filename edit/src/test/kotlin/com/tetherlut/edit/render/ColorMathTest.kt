package com.tetherlut.edit.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.lut.BuiltInLuts
import com.tetherlut.edit.lut.CubeLut
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ColorMathTest {
    private fun argb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b
    private fun ch(p: Int, i: Int) = (p shr (16 - 8 * i)) and 0xFF
    private fun solid(r: Int, g: Int, b: Int, n: Int = 16) = IntArray(n) { argb(r, g, b) }
    private fun params(vararg v: Pair<Adjust, Float>) = EditParams(null, mapOf(*v))
    private fun run(src: IntArray, p: EditParams, lut: CubeLut? = null, w: Int = 4, h: Int = src.size / w) =
        ColorMath.render(src, w, h, p, lut)

    private fun identityLut(n: Int): CubeLut {
        val d = FloatArray(n * n * n * 3)
        var i = 0
        for (b in 0 until n) for (g in 0 until n) for (r in 0 until n) {
            d[i++] = r / (n - 1f)
            d[i++] = g / (n - 1f)
            d[i++] = b / (n - 1f)
        }
        return CubeLut(n, d, floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f), null)
    }

    private fun assertClose(a: IntArray, b: IntArray, tol: Int) {
        for (i in a.indices) for (c in 0 until 3) {
            assertTrue(abs(ch(a[i], c) - ch(b[i], c)) <= tol, "px $i ch $c: ${ch(a[i], c)} vs ${ch(b[i], c)}")
        }
    }

    @Test
    fun defaultIsIdentity() {
        val rnd = Random(42)
        val src = IntArray(64) { argb(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)) }
        assertTrue(src.contentEquals(run(src, EditParams.DEFAULT, null, 8, 8)))
    }

    @Test
    fun exposurePlusOneEv() {
        val out = run(solid(128, 128, 128), params(Adjust.EXPOSURE to 50f))
        for (c in 0 until 3) assertTrue(abs(ch(out[0], c) - 176) <= 1, "got ${ch(out[0], c)}")
    }

    @Test
    fun contrastClamps() {
        assertEquals(255, ch(run(solid(200, 200, 200), params(Adjust.CONTRAST to 100f))[0], 0))
        assertEquals(0, ch(run(solid(50, 50, 50), params(Adjust.CONTRAST to 100f))[0], 0))
    }

    @Test
    fun desaturateGivesLuma() {
        val o = run(solid(200, 100, 50), params(Adjust.SATURATION to -100f))[0]
        val luma = (0.2126f * 200 + 0.7152f * 100 + 0.0722f * 50).roundToInt()
        assertEquals(ch(o, 0), ch(o, 1))
        assertEquals(ch(o, 1), ch(o, 2))
        assertTrue(abs(ch(o, 0) - luma) <= 1)
    }

    @Test
    fun warmTemperature() {
        val o = run(solid(128, 128, 128), params(Adjust.TEMPERATURE to 100f))[0]
        assertTrue(ch(o, 0) > ch(o, 1) && ch(o, 1) > ch(o, 2))
    }

    @Test
    fun lutBehaviour() {
        val rnd = Random(7)
        val src = IntArray(16) { argb(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256)) }
        val plain = run(src, EditParams.DEFAULT)
        assertClose(plain, run(src, params(Adjust.LUT_STRENGTH to 100f), identityLut(17)), 1)
        val bw = BuiltInLuts.all.first { it.first == "Đen trắng" }.second
        assertClose(plain, run(src, params(Adjust.LUT_STRENGTH to 0f), bw), 0)
        val full = run(src, params(Adjust.LUT_STRENGTH to 100f), bw)
        var differs = false
        for (i in src.indices) if (abs(ch(full[i], 0) - ch(plain[i], 0)) > 2) differs = true
        assertTrue(differs)
    }

    private fun edgeImage(lo: Int, hi: Int): IntArray =
        IntArray(64) { if (it % 8 < 4) argb(lo, lo, lo) else argb(hi, hi, hi) }

    @Test
    fun sharpness() {
        val flat = solid(90, 120, 200, 64)
        assertTrue(flat.contentEquals(run(flat, params(Adjust.SHARPNESS to 100f), null, 8, 8)))
        val out = run(edgeImage(64, 192), params(Adjust.SHARPNESS to 100f), null, 8, 8)
        assertTrue(ch(out[3], 0) < 64 && ch(out[4], 0) > 192)
    }

    @Test
    fun noiseReduction() {
        val rnd = Random(3)
        val src = IntArray(256) {
            val v = 128 + rnd.nextInt(-2, 3)
            argb(v, v, v)
        }
        val out = run(src, params(Adjust.NOISE_REDUCTION to 100f), null, 16, 16)
        fun sd(a: IntArray): Double {
            val m = a.map { ch(it, 0) }.average()
            return sqrt(a.map { (ch(it, 0) - m) * (ch(it, 0) - m) }.average())
        }
        assertTrue(sd(out) < sd(src))
        val edge = edgeImage(0, 255)
        assertClose(edge, run(edge, params(Adjust.NOISE_REDUCTION to 100f), null, 8, 8), 2)
    }
}

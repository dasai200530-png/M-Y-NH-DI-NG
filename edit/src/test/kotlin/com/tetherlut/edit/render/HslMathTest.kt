package com.tetherlut.edit.render

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditParams
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HslMathTest {
    private fun params(vararg v: Pair<Adjust, Float>) = EditParams(null, v.toMap())

    private fun rgb(r: Int, g: Int, b: Int) = (255 shl 24) or (r shl 16) or (g shl 8) or b

    private fun render(px: Int, p: EditParams): Int = ColorMath.render(intArrayOf(px), 1, 1, p, null)[0]

    private fun ch(px: Int, shift: Int) = (px shr shift) and 0xFF

    @Test
    fun `khong chinh HSL thi anh giu nguyen`() {
        val v = HslMath.values(params())
        assertFalse(v.active)
        val px = rgb(200, 80, 40)
        assertEquals(px, render(px, params()))
    }

    @Test
    fun `trong so hai dai ke nhau cong lai bang 1 va dung tam`() {
        for (b in HslBand.entries) {
            val (i, w) = HslMath.segment(b.centerDeg)
            assertEquals(b.ordinal, i)
            assertTrue(abs(w - 1f) < 1e-5f)
        }
        val (i, w) = HslMath.segment(15f)
        assertEquals(HslBand.RED.ordinal, i)
        assertTrue(abs(w - 0.5f) < 1e-5f)
        val (k, _) = HslMath.segment(330f)
        assertEquals(HslBand.MAGENTA.ordinal, k)
    }

    @Test
    fun `hue va hsv chroma la nghich dao`() {
        val out = FloatArray(3)
        for (h in listOf(0f, 25f, 75f, 140f, 200f, 250f, 290f, 350f)) {
            HslMath.hsvChroma(h, 0.6f, 0.8f, out)
            val mx = maxOf(out[0], out[1], out[2])
            val mn = minOf(out[0], out[1], out[2])
            val back = HslMath.hueDeg(out[0], out[1], out[2], mx, mx - mn)
            assertTrue(abs(back - h) < 0.01f, "h=$h back=$back")
        }
    }

    @Test
    fun `giam bao hoa xanh duong chi doi mau xanh khong doi mau da`() {
        val p = params(Adjust.HSL_BLUE_SAT to -100f)
        val sky = rgb(40, 90, 220)
        val skin = rgb(220, 170, 140)
        val outSky = render(sky, p)
        assertTrue(ch(outSky, 0) - ch(outSky, 16) < 60, "trời gần xám")
        assertEquals(skin, render(skin, p))
    }

    @Test
    fun `do sang xanh duong am lam toi bau troi`() {
        val sky = rgb(60, 120, 230)
        val out = render(sky, params(Adjust.HSL_BLUE_LUM to -100f))
        assertTrue(ch(out, 0) < 160)
    }

    @Test
    fun `doi sac do cam sang vang`() {
        val orange = rgb(240, 120, 0)
        val out = render(orange, params(Adjust.HSL_ORANGE_HUE to 100f))
        assertTrue(ch(out, 8) > 150, "xanh lá tăng: ${ch(out, 8)}")
        assertEquals(240, ch(out, 16))
    }

    @Test
    fun `mau xam khong bi anh huong`() {
        val p = params(Adjust.HSL_RED_HUE to 100f, Adjust.HSL_RED_SAT to 100f, Adjust.HSL_RED_LUM to 100f)
        val grey = rgb(128, 128, 128)
        assertEquals(grey, render(grey, p))
    }

    @Test
    fun `danh sach HSL du 24 thanh`() {
        assertEquals(24, Adjust.hsl.size)
        assertEquals(11, Adjust.basicColor.size)
        assertEquals(HslBand.entries.flatMap { it.adjusts }.toSet(), Adjust.hsl.toSet())
    }
}

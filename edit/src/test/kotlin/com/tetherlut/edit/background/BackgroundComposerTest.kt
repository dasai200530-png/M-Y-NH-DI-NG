package com.tetherlut.edit.background

import com.tetherlut.edit.beauty.PersonMask
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackgroundComposerTest {
    private fun ch(p: Int, shift: Int) = (p ushr shift) and 255

    @Test
    fun patchSizeCapsLongEdgeAndPixels() {
        assertEquals(4096 to 2731, BackgroundComposer.patchSize(6000, 4000))
        assertEquals(1000 to 800, BackgroundComposer.patchSize(1000, 800))
        val (w, h) = BackgroundComposer.patchSize(20000, 20000)
        assertTrue(w <= 4096 && h <= 4096 && w.toLong() * h <= 16_777_216L)
    }

    @Test
    fun builtInsAreTheSixSpecified() {
        assertEquals(listOf("trang", "xam", "kem", "xanh", "hong", "den"), Backgrounds.builtIn.map { it.id })
        assertEquals("Xám studio", Backgrounds.builtIn[1].nameVi)
        assertEquals(0xFFB8B8B8.toInt(), Backgrounds.builtIn[1].top)
        assertEquals(0xFF050505.toInt(), Backgrounds.builtIn[5].bottom)
    }

    @Test
    fun whiteGradientIsFlat() {
        val bg = Backgrounds.builtIn.first { it.id == "trang" }
        val px = BackgroundComposer.gradient(bg, 10, 20)
        assertEquals(200, px.size)
        assertTrue(px.all { it == 0xFFF5F5F5.toInt() })
    }

    @Test
    fun grayGradientGoesTopToBottom() {
        val bg = Backgrounds.builtIn.first { it.id == "xam" }
        val px = BackgroundComposer.gradient(bg, 4, 50)
        assertTrue(abs(ch(px[0], 16) - 0xB8) <= 1)
        assertTrue(abs(ch(px[49 * 4], 16) - 0x6E) <= 1)
        assertEquals(px[0], px[3]) // một hàng cùng màu
    }

    @Test
    fun coverFitCropsCentreWithoutDistortion() {
        // 200x100: nửa trái đỏ (x<75), giữa xanh lá (75..124), phải xanh dương; vào 100x100 chỉ lấy x 50..149.
        val src = IntArray(200 * 100) { i ->
            val x = i % 200
            when {
                x < 75 -> 0xFFFF0000.toInt()
                x < 125 -> 0xFF00FF00.toInt()
                else -> 0xFF0000FF.toInt()
            }
        }
        val out = BackgroundComposer.coverFit(src, 200, 100, 100, 100)
        assertEquals(10_000, out.size)
        assertEquals(0xFFFF0000.toInt(), out[50 * 100 + 5]) // x nguồn ≈ 55
        assertEquals(0xFF00FF00.toInt(), out[50 * 100 + 50]) // x nguồn ≈ 100
        assertEquals(0xFF0000FF.toInt(), out[50 * 100 + 95]) // x nguồn ≈ 145
    }

    private fun centreMask(w: Int, h: Int): PersonMask {
        val v = ByteArray(w * h)
        for (y in h / 4 until 3 * h / 4) for (x in w / 4 until 3 * w / 4) v[y * w + x] = -1
        return PersonMask(w, h, v)
    }

    @Test
    fun toPatchMakesAlphaFromInvertedPerson() {
        val pw = 200
        val ph = 100
        val bg = IntArray(pw * ph) { 0xFF123456.toInt() }
        val patch = assertNotNull(BackgroundComposer.toPatch(bg, pw, ph, centreMask(64, 32)))
        assertEquals(pw * ph, patch.size)
        assertTrue(ch(patch[50 * pw + 100], 24) <= 2, "giữa người trong suốt")
        assertTrue(ch(patch[2 * pw + 2], 24) >= 253, "góc nền đục")
        assertEquals(0x123456, patch[2 * pw + 2] and 0xFFFFFF) // màu nền giữ nguyên
        // rìa mềm: có điểm alpha trung gian
        assertTrue((0 until pw).any { ch(patch[50 * pw + it], 24) in 20..235 })
    }

    @Test
    fun emptyPersonMaskGivesNull() {
        val bg = IntArray(100 * 50)
        assertNull(BackgroundComposer.toPatch(bg, 100, 50, PersonMask(32, 16, ByteArray(32 * 16))))
        // dưới 0,5% diện tích (2 ô trên 512) cũng coi là rỗng
        val v = ByteArray(32 * 16)
        v[0] = -1
        assertNull(BackgroundComposer.toPatch(bg, 100, 50, PersonMask(32, 16, v)))
    }
}

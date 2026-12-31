package com.tetherlut.edit.colormatch

import com.tetherlut.edit.lut.CubeParser
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ColorTransferTest {
    private fun lab(r: Float, g: Float, b: Float) = FloatArray(3).also { ColorTransfer.srgbToLab(r, g, b, it) }

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `trang cho L 100 a b bang 0`() {
        val l = lab(1f, 1f, 1f)
        assertEquals(100f, l[0], 0.1f)
        assertEquals(0f, l[1], 0.1f)
        assertEquals(0f, l[2], 0.1f)
    }

    @Test
    fun `do cho Lab chuan`() {
        val l = lab(1f, 0f, 0f)
        assertEquals(53.24f, l[0], 0.1f)
        assertEquals(80.09f, l[1], 0.2f)
        assertEquals(67.20f, l[2], 0.2f)
    }

    @Test
    fun `khu hoi 1000 mau ngau nhien`() {
        val rnd = Random(7)
        val lab = FloatArray(3)
        val out = FloatArray(3)
        repeat(1000) {
            val r = rnd.nextFloat()
            val g = rnd.nextFloat()
            val b = rnd.nextFloat()
            ColorTransfer.srgbToLab(r, g, b, lab)
            ColorTransfer.labToSrgb(lab[0], lab[1], lab[2], out)
            assertTrue(abs(out[0] - r) <= 1e-3f && abs(out[1] - g) <= 1e-3f && abs(out[2] - b) <= 1e-3f, "($r,$g,$b) -> ${out.toList()}")
        }
    }

    @Test
    fun `stats bo diem qua toi va qua sang`() {
        val s = ColorTransfer.stats(intArrayOf(argb(0, 0, 0), argb(255, 255, 255), argb(128, 128, 128)))
        assertEquals(lab(128 / 255f, 128 / 255f, 128 / 255f)[0], s.mean[0], 0.01f)
        assertEquals(0f, s.std[0], 0.01f)
    }

    @Test
    fun `stats khong con diem nao tra mac dinh`() {
        val s = ColorTransfer.stats(intArrayOf(argb(0, 0, 0), argb(255, 255, 255)))
        assertEquals(listOf(50f, 0f, 0f), s.mean.toList())
        assertEquals(listOf(1f, 1f, 1f), s.std.toList())
    }

    @Test
    fun `nguon bang dich cho LUT dong nhat`() {
        val st = ColorTransfer.stats(IntArray(100) { argb(40 + it, 90, 200 - it) })
        val lut = ColorTransfer.bake(st, st, "Mẫu")
        assertEquals("Mẫu", lut.title)
        assertEquals(33, lut.size)
        val out = FloatArray(3)
        val rnd = Random(3)
        repeat(200) {
            val r = rnd.nextFloat()
            val g = rnd.nextFloat()
            val b = rnd.nextFloat()
            lut.sample(r, g, b, out)
            assertTrue(abs(out[0] - r) <= 2f / 255 && abs(out[1] - g) <= 2f / 255 && abs(out[2] - b) <= 2f / 255)
        }
    }

    @Test
    fun `dich ngau xanh keo xam ve phia xanh`() {
        val source = ColorTransfer.stats(IntArray(50) { argb(128, 128, 128) })
        val target = LabStats(floatArrayOf(50f, 0f, -30f), floatArrayOf(1f, 1f, 1f))
        val lut = ColorTransfer.bake(source, target, "Xanh")
        val out = FloatArray(3)
        lut.sample(0.5f, 0.5f, 0.5f, out)
        assertTrue(out[2] > out[0], "b=${out[2]} r=${out[0]}")
    }

    @Test
    fun `he so k bi kep trong 0,5 den 2`() {
        val source = LabStats(floatArrayOf(50f, 0f, 0f), floatArrayOf(10f, 10f, 10f))
        val target = LabStats(floatArrayOf(50f, 0f, 0f), floatArrayOf(100f, 100f, 100f))
        val lut = ColorTransfer.bake(source, target, "k")
        // Cùng mean: L'-50 = (L-50)*2 (kẹp), nên trắng lên không thấp hơn trắng gốc và xám 0.5 (L~53.4) lệch đúng ~2x.
        val out = FloatArray(3)
        lut.sample(0.5f, 0.5f, 0.5f, out)
        val l0 = lab(0.5f, 0.5f, 0.5f)[0]
        val l1 = lab(out[0], out[1], out[2])[0]
        assertEquals(50f + (l0 - 50f) * 2f, l1, 0.5f)
    }

    @Test
    fun `cube text khu hoi bang nhau`() {
        val source = ColorTransfer.stats(IntArray(60) { argb(30 + it * 3, 100, 60 + it) })
        val target = ColorTransfer.stats(IntArray(60) { argb(200 - it, 150, 90 + it) })
        val lut = ColorTransfer.bake(source, target, "Khứ hồi", size = 9)
        val back = CubeParser.parse(lut.toCubeText())
        assertEquals(lut.size, back.size)
        assertEquals("Khứ hồi", back.title)
        for (i in lut.data.indices) assertTrue(abs(lut.data[i] - back.data[i]) <= 1e-4f, "i=$i")
    }
}

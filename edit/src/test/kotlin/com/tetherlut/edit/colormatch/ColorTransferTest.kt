package com.tetherlut.edit.colormatch

import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ColorTransferTest {
    private fun lab(r: Float, g: Float, b: Float) = FloatArray(3).also { ColorTransfer.srgbToLab(r, g, b, it) }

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
}

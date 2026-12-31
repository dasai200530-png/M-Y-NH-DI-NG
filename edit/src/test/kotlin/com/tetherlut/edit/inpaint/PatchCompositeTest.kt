package com.tetherlut.edit.inpaint

import com.tetherlut.edit.PatchRef
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PatchCompositeTest {
    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun opaquePatchReplacesRectOnly() {
        val dst = IntArray(20 * 20) { argb(255, 10, 10, 10) }
        val patch = IntArray(4 * 4) { argb(255, 200, 100, 50) }
        PatchComposite.apply(dst, 20, 20, patch, 4, 4, PatchRef("p", 0.25f, 0.25f, 0.5f, 0.5f))
        assertEquals(argb(255, 200, 100, 50), dst[10 * 20 + 10])
        assertEquals(argb(255, 10, 10, 10), dst[2 * 20 + 2])
        assertEquals(argb(255, 10, 10, 10), dst[16 * 20 + 16])
    }

    @Test
    fun blendsByPatchAlpha() {
        val dst = IntArray(8 * 8) { argb(255, 0, 0, 0) }
        val patch = IntArray(2 * 2) { argb(128, 200, 200, 200) }
        PatchComposite.apply(dst, 8, 8, patch, 2, 2, PatchRef("p", 0f, 0f, 1f, 1f))
        val r = dst[4 * 8 + 4] shr 16 and 255
        assertTrue(abs(r - 100) <= 2, "r=$r")
    }

    @Test
    fun consistentAcrossTwoResolutions() {
        val patch = IntArray(16 * 16) { i -> argb(255, (i % 16) * 16, (i / 16) * 16, 90) }
        val ref = PatchRef("p", 0.25f, 0.25f, 0.5f, 0.5f)
        val lo = IntArray(32 * 32) { argb(255, 0, 0, 0) }
        val hi = IntArray(64 * 64) { argb(255, 0, 0, 0) }
        PatchComposite.apply(lo, 32, 32, patch, 16, 16, ref)
        PatchComposite.apply(hi, 64, 64, patch, 16, 16, ref)
        for (y in 10 until 22) for (x in 10 until 22) {
            val a = lo[y * 32 + x]
            val b = hi[(y * 2) * 64 + x * 2]
            for (sh in intArrayOf(16, 8, 0)) {
                assertTrue(abs((a shr sh and 255) - (b shr sh and 255)) <= 12, "($x,$y) sh=$sh")
            }
        }
    }
}

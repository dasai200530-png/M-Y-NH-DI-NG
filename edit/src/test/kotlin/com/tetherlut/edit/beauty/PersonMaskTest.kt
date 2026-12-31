package com.tetherlut.edit.beauty

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertSame

class PersonMaskTest {
    private fun cat(w: Int, h: Int) = CategoryMask(w, h, ByteArray(w * h) { if ((it % w) * 3 < w * 2 && (it / w) * 4 > h) (1 + it % 5).toByte() else 0 })

    @Test
    fun fromMatchesSkinMaskPersonPlaneForLandscapeAndPortrait() {
        for ((iw, ih) in listOf(4000 to 3000, 600 to 1200, 512 to 512, 90 to 40)) {
            val c = cat(37, 29)
            val p = PersonMask.from(c, iw, ih)
            val skin = SkinMask.build(c, emptyList(), iw, ih)
            assertEquals(skin.w, p.w)
            assertEquals(skin.h, p.h)
            assertContentEquals(skin.person, p.values, "$iw x $ih")
        }
    }

    @Test
    fun ofWrapsTheSkinMasksPlane() {
        val skin = SkinMask.build(cat(16, 16), emptyList(), 200, 100)
        val p = PersonMask.of(skin)
        assertSame(skin.person, p.values)
        assertEquals(skin.w, p.w)
    }
}

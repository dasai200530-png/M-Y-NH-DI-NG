package com.tetherlut.app.video

import com.tetherlut.edit.video.NormRect
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class GlQuadTest {
    @Test
    fun fullDestWithCrop() {
        val v = GlQuad.vertices(NormRect(0f, 0f, 1f, 1f), NormRect(.1f, .2f, .9f, .8f))
        val expected = floatArrayOf(-1f, 1f, .1f, .2f, -1f, -1f, .1f, .8f, 1f, 1f, .9f, .2f, 1f, -1f, .9f, .8f)
        assertArrayEquals(expected, v, 1e-6f)
    }

    @Test
    fun offsetDestGivesTopAndBottomY() {
        val v = GlQuad.vertices(NormRect(0f, -0.5f, 1f, 0.5f), NormRect(0f, 0f, 1f, 1f))
        assertEquals(2.0f, v[1], 1e-6f)
        assertEquals(0.0f, v[5], 1e-6f)
    }
}

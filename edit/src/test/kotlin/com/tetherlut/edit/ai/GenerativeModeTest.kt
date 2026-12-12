package com.tetherlut.edit.ai

import com.tetherlut.edit.inpaint.ImageResize
import com.tetherlut.edit.inpaint.InpaintRegion
import com.tetherlut.edit.inpaint.IntRect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GenerativeModeTest {
    private val closing = "Only change the area that is white in the second image (the mask). " +
        "Keep every other pixel, and especially faces, skin, hair and the person's identity, exactly the same. " +
        "Return a single image with the same framing and size as the first image."

    @Test
    fun everyPromptEndsWithTheSharedClosingSentence() {
        GenerativeMode.entries.forEach { assertTrue(it.prompt.endsWith(closing), it.name) }
    }

    @Test
    fun labelsAreVietnameseAndDistinct() {
        assertEquals("Xóa vật lớn", GenerativeMode.REMOVE.labelVi)
        assertEquals("Là phẳng quần áo", GenerativeMode.CLOTHES.labelVi)
        assertEquals("Trời xanh", GenerativeMode.SKY.labelVi)
        assertEquals("Hòa ánh sáng nền", GenerativeMode.BACKGROUND.labelVi)
        assertEquals(4, GenerativeMode.entries.map { it.prompt }.toSet().size)
    }

    @Test
    fun workScaleHonoursACustomMaxSide() {
        assertEquals(1f, InpaintRegion.workScale(IntRect(0, 0, 1536, 100), 1536))
        assertEquals(0.5f, InpaintRegion.workScale(IntRect(0, 0, 3072, 100), 1536))
    }

    @Test
    fun bilinearResizeKeepsConstantAndInterpolates() {
        val flat = IntArray(4) { 0xFF336699.toInt() }
        assertEquals(List(36) { 0xFF336699.toInt() }, ImageResize.bilinear(flat, 2, 2, 6, 6).toList())
        // 2x1 black->white scaled to 4x1: monotonic, ends are the source ends.
        val out = ImageResize.bilinear(intArrayOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 2, 1, 4, 1)
        val reds = out.map { (it shr 16) and 255 }
        assertEquals(0, reds.first())
        assertEquals(255, reds.last())
        assertEquals(reds.sorted(), reds)
        assertTrue(out.all { (it ushr 24) == 255 })
    }
}

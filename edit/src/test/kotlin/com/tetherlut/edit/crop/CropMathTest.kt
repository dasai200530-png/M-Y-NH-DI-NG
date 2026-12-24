package com.tetherlut.edit.crop

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.render.RenderKey
import com.tetherlut.edit.resolve
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CropMathTest {
    private val w = 3000
    private val h = 2000

    @Test
    fun `khong cat thi diem anh giu nguyen`() {
        val (x, y) = CropMath.sourcePoint(PhotoCrop(), w, h, 120f, 340f)
        assertEquals(120f, x, 1e-3f)
        assertEquals(340f, y, 1e-3f)
        assertEquals(1f, CropMath.fillScale(0f, w, h))
    }

    @Test
    fun `xoay thang thi bon goc khung van nam trong anh goc`() {
        for (angle in listOf(-15f, -4.5f, 3f, 15f)) {
            val c = PhotoCrop(angle = angle)
            for ((u, v) in listOf(0f to 0f, w.toFloat() to 0f, 0f to h.toFloat(), w.toFloat() to h.toFloat())) {
                val (x, y) = CropMath.sourcePoint(c, w, h, u, v)
                assertTrue(x >= -0.5f && x <= w + 0.5f && y >= -0.5f && y <= h + 0.5f, "góc $angle ($u,$v) -> ($x,$y)")
            }
        }
    }

    @Test
    fun `chon ti le thi khung lon nhat dung ti le va nam trong anh`() {
        val c = CropMath.withAspect(PhotoCrop(), 1f, w, h)
        assertEquals(1f, CropMath.ratioOf(c, w, h), 1e-3f)
        assertEquals(1f, c.h, 1e-4f)
        assertEquals(0.5f, c.x + c.w / 2f, 1e-4f)
        val tall = CropMath.withAspect(PhotoCrop(), 9f / 16f, w, h)
        assertEquals(9f / 16f, CropMath.ratioOf(tall, w, h), 1e-3f)
        assertTrue(tall.x >= 0f && tall.x + tall.w <= 1f)
    }

    @Test
    fun `keo goc giu goc doi dien va ti le`() {
        val start = CropMath.withAspect(PhotoCrop(), 1f, w, h)
        val c = CropMath.dragCorner(start, CropCorner.BR, 0.6f, 0.6f, 1f, w, h)
        assertEquals(start.x, c.x, 1e-5f)
        assertEquals(start.y, c.y, 1e-5f)
        assertEquals(1f, CropMath.ratioOf(c, w, h), 1e-3f)
        val tiny = CropMath.dragCorner(PhotoCrop(), CropCorner.TL, 0.99f, 0.99f, null, w, h)
        assertEquals(PhotoCrop.MIN_SIZE, tiny.w, 1e-5f)
        assertEquals(1f, tiny.x + tiny.w, 1e-5f)
    }

    @Test
    fun `doi khung khong ra ngoai anh`() {
        val c = CropMath.move(PhotoCrop(x = 0.2f, y = 0.2f, w = 0.5f, h = 0.5f), 0.9f, -0.9f)
        assertEquals(0.5f, c.x, 1e-5f)
        assertEquals(0f, c.y, 1e-5f)
        assertEquals(15f, CropMath.withAngle(c, 40f).angle)
        assertEquals(-2.3f, CropMath.withAngle(c, -2.34f).angle)
    }

    @Test
    fun `cat chi lay o bac anh va vao khoa render`() {
        val crop = PhotoCrop(x = 0.1f, w = 0.8f)
        val p = resolve(EditLayer(crop = PhotoCrop(angle = 3f)), EditLayer(values = mapOf(Adjust.EXPOSURE to 0.2f)))
        assertNull(p.crop)
        val q = resolve(EditLayer(), EditLayer(crop = crop))
        assertEquals(crop, q.activeCrop)
        assertNotEquals(RenderKey.of(p, null), RenderKey.of(q, null))
        assertNull(resolve(EditLayer(crop = PhotoCrop())).activeCrop)
        assertEquals(RenderKey.of(resolve(EditLayer()), null), RenderKey.of(resolve(EditLayer(crop = PhotoCrop())), null))
    }
}

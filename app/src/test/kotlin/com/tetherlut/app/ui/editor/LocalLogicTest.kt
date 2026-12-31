package com.tetherlut.app.ui.editor

import com.tetherlut.edit.beauty.Vec2
import com.tetherlut.edit.effects.LocalKind
import com.tetherlut.edit.effects.LocalMask
import com.tetherlut.edit.effects.StrokeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalLogicTest {
    // Khung 1000x500 vừa khít ảnh 2000x1000: tỉ lệ 0.5, ảnh phủ kín khung.
    private val t = ViewTransform(1000, 500, 2000, 1000)

    @Test
    fun `cham cham giua vung chon thi doi va cham vien thi doi co`() {
        val m = LocalMask(LocalKind.RADIAL, 0.5f, 0.5f, 0.1f, 0.2f)
        assertEquals(LocalHit(0, LocalHandle.MOVE), LocalLogic.hit(t, listOf(m), 0, 500f, 250f, 20f))
        assertEquals(LocalHit(0, LocalHandle.RADIUS_X), LocalLogic.hit(t, listOf(m), 0, 600f, 250f, 20f))
        assertEquals(LocalHit(0, LocalHandle.RADIUS_Y), LocalLogic.hit(t, listOf(m), 0, 500f, 150f, 20f))
        assertNull(LocalLogic.hit(t, listOf(m), 0, 900f, 450f, 20f))
        // Vùng chưa chọn chỉ có chấm giữa.
        assertNull(LocalLogic.hit(t, listOf(m), null, 600f, 250f, 20f))
        assertEquals(LocalHit(0, LocalHandle.MOVE), LocalLogic.hit(t, listOf(m), null, 505f, 250f, 20f))
    }

    @Test
    fun `keo doi va keo vien doi dung toa do chuan hoa`() {
        val m = LocalMask(LocalKind.RADIAL, 0.5f, 0.5f, 0.1f, 0.2f)
        val moved = LocalLogic.drag(t, m, LocalHandle.MOVE, 500f, 250f, 600f, 300f)
        assertEquals(0.6f, moved.ax, 1e-5f)
        assertEquals(0.6f, moved.ay, 1e-5f)
        val wider = LocalLogic.drag(t, m, LocalHandle.RADIUS_X, 600f, 250f, 750f, 260f)
        assertEquals(0.25f, wider.bx, 1e-5f)
        assertEquals(0.2f, wider.by, 1e-5f)
        val lin = LocalMask.newLinear()
        val b = LocalLogic.drag(t, lin, LocalHandle.POINT_B, 0f, 0f, 0f, 50f)
        assertEquals(lin.by + 0.1f, b.by, 1e-5f)
        assertEquals(lin.ay, b.ay, 1e-5f)
    }

    @Test
    fun `vung xoay thi tay cam xoay theo va keo doc truc cua vung`() {
        // Ảnh trên màn hình 1000x500: bán trục ngang 0.1 = 100 px, dọc 0.1 = 50 px.
        val m = LocalMask(LocalKind.RECT, 0.5f, 0.5f, 0.1f, 0.1f, angle = 90f)
        val h = LocalLogic.handles(t, m, true).toMap()
        assertEquals(500f, h.getValue(LocalHandle.RADIUS_X).x, 0.01f)
        assertEquals(350f, h.getValue(LocalHandle.RADIUS_X).y, 0.01f)
        assertEquals(550f, h.getValue(LocalHandle.RADIUS_Y).x, 0.01f)
        val longer = LocalLogic.drag(t, m, LocalHandle.RADIUS_X, 500f, 350f, 510f, 450f)
        assertEquals(0.2f, longer.bx, 1e-4f)
        assertEquals(0.1f, longer.by, 1e-4f)
        assertEquals(0.2f, LocalLogic.drag(t, m, LocalHandle.RADIUS_Y, 550f, 250f, 600f, 250f).by, 1e-4f)
    }

    @Test
    fun `vung tu ve doi duoc, ve tiep sau khi doi van dung cho`() {
        val empty = LocalMask.newDrawn()
        assertEquals(emptyList<Any>(), LocalLogic.handles(t, empty, true))
        val s = LocalLogic.stroke(empty, StrokeMode.PAINT, listOf(Vec2(400f, 200f), Vec2(800f, 400f)), 40f, 2000, 1000)!!
        assertEquals(0.02f, s.r, 1e-6f)
        val m = empty.copy(strokes = listOf(s))
        val move = LocalLogic.handles(t, m, true).single()
        assertEquals(300f, move.second.x, 0.5f)
        assertEquals(150f, move.second.y, 0.5f)
        val moved = LocalLogic.drag(t, m, LocalHandle.MOVE, 300f, 150f, 400f, 150f)
        assertEquals(0.1f, moved.ax, 1e-5f)
        val more = LocalLogic.stroke(moved, StrokeMode.ERASE, listOf(Vec2(1000f, 500f)), 40f, 2000, 1000)!!
        assertEquals(0.4f, more.points()[0], 1e-3f)
        assertNull(LocalLogic.stroke(empty, StrokeMode.FILL, listOf(Vec2(1f, 1f)), 4f, 2000, 1000))
        val band = LocalMask.newBand()
        assertEquals(listOf(LocalHandle.MOVE, LocalHandle.POINT_B), LocalLogic.handles(t, band, true).map { it.first })
    }

    @Test
    fun `nhan vung`() {
        assertEquals("Tròn 1", LocalLogic.label(LocalMask.newRadial(1f), 0))
        assertEquals("Dải 3", LocalLogic.label(LocalMask.newLinear(), 2))
    }
}

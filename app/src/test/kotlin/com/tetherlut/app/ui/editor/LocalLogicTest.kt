package com.tetherlut.app.ui.editor

import com.tetherlut.edit.effects.LocalKind
import com.tetherlut.edit.effects.LocalMask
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
    fun `nhan vung`() {
        assertEquals("Tròn 1", LocalLogic.label(LocalMask.newRadial(1f), 0))
        assertEquals("Dải 3", LocalLogic.label(LocalMask.newLinear(), 2))
    }
}

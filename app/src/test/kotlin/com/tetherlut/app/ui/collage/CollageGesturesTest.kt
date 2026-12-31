package com.tetherlut.app.ui.collage

import com.tetherlut.edit.session.CollageSlot
import com.tetherlut.edit.template.CollageLayout
import com.tetherlut.edit.template.Template
import com.tetherlut.edit.template.TemplateCell
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class CollageGesturesTest {
    private fun template(vararg cells: TemplateCell) = Template(id = "t", name = "T", width = 1000, height = 1000, cells = cells.toList())

    @Test
    fun hitCellInsideAndOutside() {
        val t = template(TemplateCell(0.1f, 0.1f, 0.3f, 0.3f, 0), TemplateCell(0.6f, 0.6f, 0.3f, 0.3f, 1))
        assertEquals(0, CollageGestures.hitCell(t, 500f, 500f, 100f, 100f))
        assertEquals(1, CollageGestures.hitCell(t, 500f, 500f, 400f, 400f))
        assertNull(CollageGestures.hitCell(t, 500f, 500f, 250f, 50f))
    }

    @Test
    fun hitCellRespectsRotation() {
        // Ô 200x50 px (tâm 250,225) quay 90 độ thành dải dọc 50x200.
        val t = template(TemplateCell(0.3f, 0.4f, 0.4f, 0.1f, 0, rotation = 90f))
        assertEquals(0, CollageGestures.hitCell(t, 500f, 500f, 250f, 160f))
        assertNull(CollageGestures.hitCell(t, 500f, 500f, 160f, 250f))
        // Quay 10 độ quanh tâm (250,225): tâm vẫn trong ô; góc trên trái của ô chưa quay (150,200) thì nay nằm ngoài.
        val r = template(TemplateCell(0.3f, 0.4f, 0.4f, 0.1f, 0, rotation = 10f))
        assertEquals(0, CollageGestures.hitCell(r, 500f, 500f, 250f, 225f))
        assertEquals(0, CollageGestures.hitCell(template(TemplateCell(0.3f, 0.4f, 0.4f, 0.1f, 0)), 500f, 500f, 150f, 200f))
        assertNull(CollageGestures.hitCell(r, 500f, 500f, 150f, 200f))
    }

    @Test
    fun overlappingCellsReturnLaterDrawn() {
        val t = template(TemplateCell(0.1f, 0.1f, 0.5f, 0.5f, 0), TemplateCell(0.3f, 0.3f, 0.5f, 0.5f, 1))
        assertEquals(1, CollageGestures.hitCell(t, 1000f, 1000f, 500f, 500f))
        assertEquals(0, CollageGestures.hitCell(t, 1000f, 1000f, 150f, 150f))
    }

    @Test
    fun dragRightDecreasesPanXByTwoDOverFree() {
        // Ảnh 400x200 vào ô 100x100: scale 0.5, ảnh 200x100, free = 100.
        val s = CollageGestures.applyDrag(CollageSlot("p", 1f, 0f, 0f), 50f, 0f, 100f, 100f, 400f, 200f)
        assertEquals(-1f, s.panX, 1e-5f)
        val s2 = CollageGestures.applyDrag(CollageSlot("p", 1f, 0.5f, 0.2f), 10f, 0f, 100f, 100f, 400f, 200f)
        assertEquals(0.5f - 2f * 10f / 100f, s2.panX, 1e-5f)
        assertEquals(0.2f, s2.panY, 1e-5f)
    }

    @Test
    fun dragIsClampedAndIgnoredWithoutFreeSpace() {
        val s = CollageGestures.applyDrag(CollageSlot("p", 1f, 0f, 0f), 1000f, 0f, 100f, 100f, 400f, 200f)
        assertEquals(-1f, s.panX, 0f)
        // Ảnh vuông vào ô vuông, zoom 1: không có chỗ dịch.
        val n = CollageGestures.applyDrag(CollageSlot("p", 1f, 0.3f, 0.3f), 40f, 40f, 100f, 100f, 200f, 200f)
        assertEquals(0.3f, n.panX, 0f)
        assertEquals(0.3f, n.panY, 0f)
    }

    @Test
    fun dragResultKeepsPlacementInvariant() {
        val s = CollageGestures.applyDrag(CollageSlot("p", 2f, 0f, 0f), -37f, 12f, 100f, 80f, 300f, 200f)
        val p = CollageLayout.placement(100f, 80f, 300f, 200f, s.zoom, s.panX, s.panY)
        assertTrue(p.dx <= 0f && p.dx + 300f * p.scale >= 100f)
        assertTrue(p.dy <= 0f && p.dy + 200f * p.scale >= 80f)
    }

    @Test
    fun zoomClampsToRange() {
        assertEquals(5f, CollageGestures.applyZoom(CollageSlot("p", 4f), 3f).zoom)
        assertEquals(1f, CollageGestures.applyZoom(CollageSlot("p", 1.5f), 0.1f).zoom)
        assertEquals(3f, CollageGestures.applyZoom(CollageSlot("p", 2f), 1.5f).zoom, 1e-5f)
        assertEquals("p", CollageGestures.applyZoom(CollageSlot("p", 2f, 0.4f, -0.2f), 1.2f).photoId)
    }

    @Test
    fun toCellFrameUndoesRotation() {
        val (x, y) = CollageGestures.toCellFrame(10f, 0f, 90f)
        assertEquals(0f, x, 1e-4f)
        assertEquals(-10f, y, 1e-4f)
    }
}

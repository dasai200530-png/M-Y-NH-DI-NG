package com.tetherlut.app.template

import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.CollageSlot
import com.tetherlut.edit.template.Template
import com.tetherlut.edit.template.TemplateCell
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CollageRendererLogicTest {
    private fun template(width: Int, height: Int, vararg cells: TemplateCell) = Template(
        id = "t", name = "T", width = width, height = height,
        cells = cells.toList().ifEmpty { listOf(TemplateCell(0f, 0f, 1f, 1f, 0)) },
    )

    private fun collage(vararg slots: Pair<Int, CollageSlot>) =
        Collage(id = "c", templateId = "t", slots = slots.toMap(), createdAtMs = 0)

    @Test
    fun outHeightFollowsTemplateRatio() {
        assertEquals(1500, CollageRendererLogic.outHeight(template(1000, 1500), 1000))
        assertEquals(750, CollageRendererLogic.outHeight(template(1000, 1500), 500))
        assertEquals(333, CollageRendererLogic.outHeight(template(300, 200), 500)) // 333.3
        assertEquals(667, CollageRendererLogic.outHeight(template(300, 400), 500)) // 666.7
    }

    @Test
    fun longEdgeIsCeilOfLargerCellSideTimesZoom() {
        val cell = TemplateCell(0f, 0f, 0.5f, 0.5f, 0) // 500 x 750 at 1000 x 1500
        assertEquals(750, CollageRendererLogic.cellLongEdge(cell, 1000, 1500, 1f))
        assertEquals(1125, CollageRendererLogic.cellLongEdge(cell, 1000, 1500, 1.5f))
        assertEquals(3750, CollageRendererLogic.cellLongEdge(cell, 1000, 1500, 9f)) // zoom kẹp ở 5
        assertEquals(750, CollageRendererLogic.cellLongEdge(cell, 1000, 1500, 0.2f)) // zoom kẹp ở 1
        // 0.3333 * 1000 = 333.3 ; 0.2 * 1127 = 225.4 ; 333.3 * 1.1 = 366.6 -> 367
        assertEquals(367, CollageRendererLogic.cellLongEdge(TemplateCell(0f, 0f, 0.3333f, 0.2f, 0), 1000, 1127, 1.1f))
    }

    @Test
    fun slotLongEdgesTakesLargestCellAndZoomOfThatSlot() {
        val t = template(
            1000, 1000,
            TemplateCell(0f, 0f, 0.5f, 0.5f, 0), // 500
            TemplateCell(0.5f, 0f, 0.8f, 0.4f, 0), // 800, cùng ô số 0
            TemplateCell(0f, 0.5f, 0.4f, 0.4f, 1), // 400
        )
        val c = collage(0 to CollageSlot("a", zoom = 2f), 1 to CollageSlot("b"))
        assertEquals(mapOf(0 to 1600, 1 to 400), CollageRendererLogic.slotLongEdges(t, c, 1000))
    }

    @Test
    fun missingSlotsAreListed() {
        val t = template(1000, 1000, TemplateCell(0f, 0f, 0.5f, 1f, 0), TemplateCell(0.5f, 0f, 0.5f, 1f, 1))
        assertEquals(listOf(1), CollageRendererLogic.missingSlots(t, setOf(0)))
        assertEquals(emptyList<Int>(), CollageRendererLogic.missingSlots(t, setOf(0, 1)))
    }

    @Test
    fun requireFilledThrowsExactMessage() {
        val t = template(1000, 1000, TemplateCell(0f, 0f, 0.5f, 1f, 0), TemplateCell(0.5f, 0f, 0.5f, 1f, 1))
        val e = assertThrows(IllegalStateException::class.java) { CollageRendererLogic.requireFilled(t, setOf(0)) }
        assertEquals("Còn ô chưa có ảnh", e.message)
        CollageRendererLogic.requireFilled(t, setOf(0, 1))
    }

    @Test
    fun keyChangesWithSlotPhotoKeyTemplateFingerprintAndOtherInputs() {
        val c = collage(0 to CollageSlot("a"), 1 to CollageSlot("b", zoom = 2f)).copy(texts = mapOf("x" to "Xin chào"))
        val base = CollageRendererLogic.key(c, "fp1", mapOf(0 to "ka", 1 to "kb"), null)
        // ổn định
        assertEquals(base, CollageRendererLogic.key(c, "fp1", mapOf(0 to "ka", 1 to "kb"), null))
        // khóa render của một ảnh trong ô đổi (đã sửa ảnh)
        assertNotEquals(base, CollageRendererLogic.key(c, "fp1", mapOf(0 to "ka", 1 to "kb2"), null))
        // ảnh trong ô bị xóa
        assertNotEquals(base, CollageRendererLogic.key(c, "fp1", mapOf(0 to "ka", 1 to null), null))
        // mẫu nhập lại cùng mã nhưng nội dung khác
        assertNotEquals(base, CollageRendererLogic.key(c, "fp2", mapOf(0 to "ka", 1 to "kb"), null))
        // chữ, zoom, logo
        assertNotEquals(base, CollageRendererLogic.key(c.copy(texts = mapOf("x" to "Khác")), "fp1", mapOf(0 to "ka", 1 to "kb"), null))
        assertNotEquals(base, CollageRendererLogic.key(c.copy(slots = c.slots + (0 to CollageSlot("a", zoom = 1.5f))), "fp1", mapOf(0 to "ka", 1 to "kb"), null))
        assertNotEquals(base, CollageRendererLogic.key(c, "fp1", mapOf(0 to "ka", 1 to "kb"), "logo1"))
    }

    @Test
    fun fileNameUsesSessionNameAndLocalTimestamp() {
        val ms = java.time.Instant.parse("2026-12-12T08:05:09Z").toEpochMilli()
        assertEquals("Tiệc cưới_ghep_20261212_080509.jpg", CollageRendererLogic.fileName("Tiệc cưới", ms, ZoneId.of("UTC")))
        assertEquals("ab_ghep_20261212_150509.jpg", CollageRendererLogic.fileName("a/b:", ms, ZoneId.of("Asia/Ho_Chi_Minh")))
        assertEquals("TetherLUT_ghep_20261212_080509.jpg", CollageRendererLogic.fileName("  ", ms, ZoneId.of("UTC")))
    }
}

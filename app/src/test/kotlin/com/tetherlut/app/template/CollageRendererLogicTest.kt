package com.tetherlut.app.template

import com.tetherlut.edit.session.Collage
import com.tetherlut.edit.session.CollageSlot
import com.tetherlut.edit.template.Template
import com.tetherlut.edit.template.TemplateCell
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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
    fun neededLongEdgeCoversCellFromRealImageBounds() {
        // 3:2 trong ô vuông 500: phải phủ chiều cao => cạnh dài 750 chứ không phải 500.
        assertEquals(750, CollageRendererLogic.neededLongEdge(500.0, 500.0, 3000, 2000, 1f))
        // ảnh dọc 2:3 trong ô vuông: cạnh rộng 500 => cạnh dài 750.
        assertEquals(750, CollageRendererLogic.neededLongEdge(500.0, 500.0, 2000, 3000, 1f))
        // zoom nhân lên, kẹp 1..5
        assertEquals(1125, CollageRendererLogic.neededLongEdge(500.0, 500.0, 3000, 2000, 1.5f))
        assertEquals(3750, CollageRendererLogic.neededLongEdge(500.0, 500.0, 6000, 4000, 9f))
        assertEquals(750, CollageRendererLogic.neededLongEdge(500.0, 500.0, 3000, 2000, 0.2f))
        // không bao giờ quá ảnh gốc
        assertEquals(3000, CollageRendererLogic.neededLongEdge(2000.0, 2000.0, 3000, 2000, 5f))
    }

    @Test
    fun slotLongEdgesUsesRealPhotoSizeAndBudget() {
        val t = template(1000, 1000, TemplateCell(0f, 0f, 0.5f, 0.5f, 0), TemplateCell(0.5f, 0f, 0.8f, 0.4f, 0))
        val c = collage(0 to CollageSlot("a", zoom = 2f))
        val size = { id: String -> if (id == "a") 3000 to 2000 else null }
        // ô lớn nhất 800x400, ảnh 3000x2000: cover = max(800/3000, 400/2000) = 0.2667 => 0.2667 * 2 * 3000 = 1600
        assertEquals(mapOf(0 to 1600), CollageRendererLogic.slotLongEdges(t, c, 1000, size))
        // ngân sách 1 triệu điểm ảnh, ảnh 3:2: edge^2 * (6e6 / 9e6) <= 1e6 => edge <= 1224
        assertEquals(mapOf(0 to 1224), CollageRendererLogic.slotLongEdges(t, c, 1000, size, 1_000_000L))
        // ngân sách rộng thì giữ nguyên
        assertEquals(mapOf(0 to 1600), CollageRendererLogic.slotLongEdges(t, c, 1000, size, 100_000_000L))
    }

    @Test
    fun fitOutWidthKeepsAspectAndLeavesHalfBudgetForSlots() {
        val t = template(6000, 6000)
        assertEquals(6000, CollageRendererLogic.fitOutWidth(t, 6000, Long.MAX_VALUE))
        assertEquals(6000, CollageRendererLogic.fitOutWidth(t, 6000, 72_000_000L)) // 36 MP <= 36 MP
        val w = CollageRendererLogic.fitOutWidth(t, 6000, 20_000_000L)
        assertEquals(3162, w) // sqrt(10e6)
        assertTrue(w.toLong() * CollageRendererLogic.outHeight(t, w) <= 10_000_000L)
        val tall = template(2000, 3000)
        val w2 = CollageRendererLogic.fitOutWidth(tall, 2000, 2_000_000L)
        assertTrue(w2.toLong() * CollageRendererLogic.outHeight(tall, w2) <= 1_000_000L)
        assertTrue(w2 < 2000)
    }

    @Test
    fun clampEdgeToPixelsUsesPhotoAspect() {
        assertEquals(1000, CollageRendererLogic.clampEdgeToPixels(5000, null, 1_000_000L))
        assertEquals(1224, CollageRendererLogic.clampEdgeToPixels(5000, 3000 to 2000, 1_000_000L))
        assertEquals(800, CollageRendererLogic.clampEdgeToPixels(800, 3000 to 2000, 1_000_000L))
        assertEquals(1, CollageRendererLogic.clampEdgeToPixels(800, 3000 to 2000, 0L))
    }

    @Test
    fun drawPlanFollowsCellOrderAndOpensClosesSlots() {
        val t = template(
            1000, 1000,
            TemplateCell(0f, 0f, 0.6f, 0.6f, 0),
            TemplateCell(0.3f, 0.3f, 0.6f, 0.6f, 1),
            TemplateCell(0.5f, 0f, 0.5f, 0.5f, 0),
        )
        val plan = CollageRendererLogic.drawPlan(t)
        assertEquals(listOf(0, 1, 2), plan.map { it.cellIndex })
        assertEquals(listOf(0, 1, 0), plan.map { it.slot })
        assertEquals(listOf(true, true, false), plan.map { it.openSlot })
        assertEquals(listOf(false, true, true), plan.map { it.releaseSlot })
        assertEquals(2, CollageRendererLogic.maxOpenSlots(t))
    }

    @Test
    fun drawPlanKeepsOrderAndOneOpenSlotForConsecutiveSlots() {
        val t = template(
            1000, 1000,
            TemplateCell(0f, 0f, 0.5f, 0.3f, 0), TemplateCell(0.5f, 0f, 0.5f, 0.3f, 0),
            TemplateCell(0f, 0.3f, 0.5f, 0.3f, 1), TemplateCell(0.5f, 0.3f, 0.5f, 0.3f, 1),
            TemplateCell(0f, 0.6f, 0.5f, 0.3f, 2), TemplateCell(0.5f, 0.6f, 0.5f, 0.3f, 2),
        )
        val plan = CollageRendererLogic.drawPlan(t)
        assertEquals(listOf(0, 1, 2, 3, 4, 5), plan.map { it.cellIndex })
        assertEquals(listOf(true, false, true, false, true, false), plan.map { it.openSlot })
        assertEquals(listOf(false, true, false, true, false, true), plan.map { it.releaseSlot })
        assertEquals(1, CollageRendererLogic.maxOpenSlots(t))
    }

    @Test
    fun openSlotsShareTheSlotBudget() {
        val t = template(
            1000, 1000,
            TemplateCell(0f, 0f, 1f, 1f, 0), TemplateCell(0f, 0f, 1f, 1f, 1), TemplateCell(0f, 0f, 1f, 1f, 0),
        )
        val c = collage(0 to CollageSlot("a"), 1 to CollageSlot("b"))
        val size = { _: String -> 3000 to 2000 }
        val budget = 2_000_000L
        val open = CollageRendererLogic.maxOpenSlots(t)
        val edges = CollageRendererLogic.slotLongEdges(t, c, 1000, size, budget / open)
        // mỗi ảnh 3:2 trong phần ngân sách chia đều: edge^2 * (6e6/9e6) <= 1e6
        assertEquals(mapOf(0 to 1224, 1 to 1224), edges)
        val total = edges.values.sumOf { e -> e.toLong() * (e * 2L / 3) }
        assertTrue(total <= budget)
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

package com.tetherlut.app.beauty

import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.inpaint.IntRect
import com.tetherlut.edit.inpaint.StoredPatch
import com.tetherlut.edit.session.EditHistory
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PatchLayersTest {
    private val red = 0xFFFF0000.toInt()
    private val grey = 0xFF808080.toInt()

    private fun solid(w: Int, h: Int, c: Int) = StoredPatch(IntArray(w * h) { c }, w, h)

    @Test
    fun `regionOf lay khung diem anh cua manh va kep trong anh`() {
        assertEquals(IntRect(20, 10, 60, 50), PatchLayers.regionOf(PatchRef("a", 0.2f, 0.1f, 0.4f, 0.4f), 100, 100))
        assertEquals(IntRect(0, 0, 30, 100), PatchLayers.regionOf(PatchRef("a", -0.1f, 0f, 0.4f, 1.5f), 100, 100))
        assertNull(PatchLayers.regionOf(PatchRef("a", 1.2f, 0f, 0.1f, 0.1f), 100, 100))
        assertNull(PatchLayers.regionOf(PatchRef("a", 0.1f, 0.1f, 0f, 0.1f), 100, 100))
    }

    @Test
    fun `applyToRegion dan manh vao dung cho tren mot vung con cua anh`() {
        // Ảnh 100x100, vùng đọc (40,40)-(80,80); mảnh phủ (50,50)-(60,60).
        val region = IntRect(40, 40, 80, 80)
        val px = IntArray(40 * 40) { grey }
        val ref = PatchRef("a", 0.5f, 0.5f, 0.1f, 0.1f)
        PatchLayers.applyToRegion(px, region, 100, 100, listOf(ref), { solid(10, 10, red) })
        fun at(x: Int, y: Int) = px[(y - 40) * 40 + (x - 40)]
        assertEquals(red, at(50, 50))
        assertEquals(red, at(59, 59))
        assertEquals(grey, at(49, 50))
        assertEquals(grey, at(60, 60))
        assertEquals(grey, at(70, 70))
    }

    @Test
    fun `applyToRegion theo thu tu danh sach va bo qua manh thieu, khong nem loi`() {
        val region = IntRect(0, 0, 10, 10)
        val px = IntArray(100) { grey }
        val blue = 0xFF0000FF.toInt()
        val all = { PatchRef("x", 0f, 0f, 1f, 1f) }
        val logs = mutableListOf<String>()
        PatchLayers.applyToRegion(
            px, region, 10, 10,
            listOf(all().copy(id = "red"), all().copy(id = "missing"), all().copy(id = "blue")),
            { when (it.id) { "red" -> solid(2, 2, red); "blue" -> solid(2, 2, blue); else -> null } },
            { logs += it },
        )
        assertTrue(px.all { it == blue })
        assertTrue(logs.any { it.contains("missing") })
    }

    @Test
    fun `applyToRegion tra id manh bi bo qua va chinh sach xuat bat Luu that bai`() {
        val px = IntArray(100) { grey }
        val all = PatchRef("x", 0f, 0f, 1f, 1f)
        val skipped = PatchLayers.applyToRegion(
            px, IntRect(0, 0, 10, 10), 10, 10,
            listOf(all.copy(id = "ok"), all.copy(id = "missing"), all.copy(id = "boom")),
            { when (it.id) { "ok" -> solid(2, 2, red); "boom" -> error("hỏng"); else -> null } },
        )
        assertEquals(listOf("missing", "boom"), skipped)
        PatchLayers.requireAllApplied(emptyList())
        val e = org.junit.Assert.assertThrows(IllegalStateException::class.java) { PatchLayers.requireAllApplied(skipped) }
        assertEquals("Không áp được vùng xóa vật thể, ảnh chưa được lưu", e.message)
        // Câu này được hiện nguyên văn cho người dùng.
        assertEquals(e.message, com.tetherlut.app.ui.editor.EditorLogic.saveErrorMessage(e))
    }

    @Test
    fun `applyToRegion bo qua manh ngoai vung va manh load nem loi`() {
        val px = IntArray(100) { grey }
        PatchLayers.applyToRegion(px, IntRect(0, 0, 10, 10), 100, 100, listOf(PatchRef("far", 0.5f, 0.5f, 0.1f, 0.1f)), { error("không được gọi") })
        assertTrue(px.all { it == grey })
        val logs = mutableListOf<String>()
        PatchLayers.applyToRegion(px, IntRect(0, 0, 10, 10), 10, 10, listOf(PatchRef("bad", 0f, 0f, 1f, 1f)), { throw IllegalStateException("hỏng") }) { logs += it }
        assertTrue(px.all { it == grey })
        assertTrue(logs.any { it.contains("bad") })
    }

    private fun layer(vararg ids: String) =
        EditLayer(patches = ids.map { PatchRef(it, 0f, 0f, 0.1f, 0.1f) })

    @Test
    fun `keepIds gom lop hien tai, moi lop trong lich su (hoan tac va lam lai) va id dang chay`() {
        val photo = Photo(
            "p1", "p1.jpg", "p1.jpg", PhotoSource.LIBRARY, 1, 1,
            layer = layer("a", "b"),
            history = EditHistory(listOf(layer(), layer("a"), layer("a", "b"), layer("a", "b", "c")), index = 2),
        )
        assertEquals(setOf("a", "b", "c", "run"), PatchLayers.keepIds(photo, setOf("run")))
        assertEquals(setOf("a", "b"), PatchLayers.keepIds(photo.copy(history = EditHistory())))
    }
}

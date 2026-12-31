package com.tetherlut.app.ui.editor

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.EditParams
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorLogicTest {
    private fun photo(id: String, t: Long) = Photo(id, "$id.jpg", "$id.jpg", PhotoSource.LIBRARY, t, t)

    private val session = Session(
        id = "s",
        name = "Buổi",
        createdAtMs = 0,
        recipeLayer = EditLayer().with(Adjust.EXPOSURE, 20f),
        scenes = listOf(
            Scene("c1", "Hồ Tây", photoIds = listOf("p1", "p2")),
            Scene("c2", "Cảnh 2", photoIds = listOf("p3")),
        ),
        photos = mapOf("p1" to photo("p1", 1), "p2" to photo("p2", 2), "p3" to photo("p3", 3)),
    )

    private val entry = LutEntry("a", "Ấm áp", "builtin", contentHash = "h")

    @Test
    fun `cong thuc dat, canh va anh khong dat thi hien gia tri cong thuc`() {
        assertEquals(20f, EditorLogic.sliderValue(session, EditTarget.PHOTO, "p1", Adjust.EXPOSURE), 0f)
        assertFalse(EditorLogic.isOverridden(session, EditTarget.PHOTO, "p1", Adjust.EXPOSURE))
        assertTrue(EditorLogic.isOverridden(session, EditTarget.SESSION, "p1", Adjust.EXPOSURE))
    }

    @Test
    fun `sua anh thi hien gia tri cua anh va danh dau dang de`() {
        val s = SessionOps.edit(session, EditTarget.PHOTO, "p1") { it.with(Adjust.EXPOSURE, 5f) }
        assertEquals(5f, EditorLogic.sliderValue(s, EditTarget.PHOTO, "p1", Adjust.EXPOSURE), 0f)
        assertTrue(EditorLogic.isOverridden(s, EditTarget.PHOTO, "p1", Adjust.EXPOSURE))
        // Bậc cảnh không thấy chỉnh riêng của ảnh.
        assertEquals(20f, EditorLogic.sliderValue(s, EditTarget.SCENE, "p1", Adjust.EXPOSURE), 0f)
        assertFalse(EditorLogic.isOverridden(s, EditTarget.SCENE, "p1", Adjust.EXPOSURE))
    }

    @Test
    fun `lop tam khi keo thay lop cua bac dang sua`() {
        val drag = EditLayer().with(Adjust.CONTRAST, 30f)
        val p = EditorLogic.params(session, EditTarget.PHOTO, "p1", drag)
        assertEquals(30f, p[Adjust.CONTRAST], 0f)
        assertEquals(20f, p[Adjust.EXPOSURE], 0f)
    }

    @Test
    fun `trang thai LUT`() {
        val lib = { id: String -> if (id == "a") entry else null }
        assertEquals(LutStatus.None, EditorLogic.lutStatus(EditParams.DEFAULT, lib))
        assertEquals(LutStatus.Ok(entry), EditorLogic.lutStatus(EditParams("a", emptyMap()), lib))
        assertEquals(LutStatus.Missing, EditorLogic.lutStatus(EditParams("da-xoa", emptyMap()), lib))
    }

    @Test
    fun `LutRef None o anh thi khong co LUT`() {
        val withLut = session.copy(recipeLayer = session.recipeLayer.withLut(LutRef.Use("a")))
        val s = SessionOps.edit(withLut, EditTarget.PHOTO, "p1") { it.withLut(LutRef.None) }
        val lib = { id: String -> if (id == "a") entry else null }
        assertEquals(LutStatus.None, EditorLogic.lutStatus(EditorLogic.params(s, EditTarget.PHOTO, "p1"), lib))
        assertEquals(LutStatus.Ok(entry), EditorLogic.lutStatus(EditorLogic.params(s, EditTarget.PHOTO, "p2"), lib))
    }

    @Test
    fun `theo bac tren bo LUT cua bac nay va lay LUT cua bac tren`() {
        val withLut = session.copy(recipeLayer = session.recipeLayer.withLut(LutRef.Use("a")))
        val s = SessionOps.edit(withLut, EditTarget.SCENE, "p1") { it.withLut(LutRef.Use("b")) }
        assertEquals("b", EditorLogic.params(s, EditTarget.SCENE, "p1").lutId)
        assertEquals("a", EditorLogic.inheritedLutId(s, EditTarget.SCENE, "p1"))
        assertEquals("b", EditorLogic.inheritedLutId(s, EditTarget.PHOTO, "p1"))
        assertNull(EditorLogic.inheritedLutId(s, EditTarget.SESSION, "p1"))
        val inherit = SessionOps.edit(s, EditTarget.SCENE, "p1") { it.withLut(null) }
        assertNull(EditorLogic.layerOf(inherit, EditTarget.SCENE, "p1").lutId)
        assertEquals("a", EditorLogic.params(inherit, EditTarget.PHOTO, "p1").lutId)
    }

    @Test
    fun `tieu de theo bac`() {
        assertEquals("Ảnh 3/3 · Cảnh 2", EditorLogic.title(session, EditTarget.PHOTO, "p3"))
        assertEquals("Sửa cảnh: Hồ Tây", EditorLogic.title(session, EditTarget.SCENE, "p2"))
        assertEquals("Sửa công thức buổi", EditorLogic.title(session, EditTarget.SESSION, "p2"))
    }

    @Test
    fun `vuot chuyen anh truoc sau, sua canh chi trong canh`() {
        assertEquals("p3", EditorLogic.neighbor(session, EditTarget.PHOTO, "p2", +1))
        assertEquals("p1", EditorLogic.neighbor(session, EditTarget.PHOTO, "p2", -1))
        assertNull(EditorLogic.neighbor(session, EditTarget.PHOTO, "p3", +1))
        assertNull(EditorLogic.neighbor(session, EditTarget.SCENE, "p2", +1))
    }

    @Test
    fun `dai LUT yeu thich truoc, loc nhom va tim khong dau`() {
        val list = listOf(
            LutEntry("1", "Lạnh", "g1", contentHash = "h"),
            LutEntry("2", "Da sáng", "g2", contentHash = "h"),
            LutEntry("3", "Ấm áp", "g1", favorite = true, contentHash = "h"),
        )
        assertEquals(listOf("3", "2", "1"), EditorLogic.stripEntries(list, null, "").map { it.id })
        assertEquals(listOf("3", "1"), EditorLogic.stripEntries(list, "g1", "").map { it.id })
        assertEquals(listOf("2"), EditorLogic.stripEntries(list, null, "da sang").map { it.id })
    }

    @Test
    fun `ap cho ca canh chi xet gia tri va LUT, chinh theo mat o lai anh`() {
        val p = session.photos.getValue("p1")
        assertFalse(EditorLogic.hasSceneEdit(p))
        assertTrue(EditorLogic.hasSceneEdit(p.copy(layer = EditLayer().with(Adjust.CONTRAST, 3f))))
        assertTrue(EditorLogic.hasSceneEdit(p.copy(layer = EditLayer().withLut(LutRef.None))))
        val facesOnly = p.copy(layer = EditLayer().withFace(0, Adjust.FACE_SLIM, 40f))
        assertFalse(EditorLogic.hasSceneEdit(facesOnly))
        assertTrue(SessionOps.isEdited(facesOnly)) // chấm "đã sửa" ở lưới vẫn hiện
        // Sau "Áp cho cả cảnh", ảnh chỉ còn chỉnh theo mặt: không còn gì để áp.
        val s = SessionOps.edit(session, EditTarget.PHOTO, "p1") {
            it.with(Adjust.CONTRAST, 3f).withFace(0, Adjust.FACE_SLIM, 40f)
        }
        val applied = SessionOps.applyPhotoToScene(s, "p1").photos.getValue("p1")
        assertFalse(EditorLogic.hasSceneEdit(applied))
        assertTrue(SessionOps.isEdited(applied))
    }

    @Test
    fun `thong bao sau luu tach loi phan tich va loi GPU lam dep`() {
        assertEquals(SaveNotice.SAVED, EditorLogic.saveNotice(wantedBeauty = false, hadPlan = false, beautyDropped = false, downscaledMp = null))
        assertEquals(SaveNotice.SAVED, EditorLogic.saveNotice(wantedBeauty = true, hadPlan = true, beautyDropped = false, downscaledMp = null))
        assertEquals(SaveNotice.DOWNSCALED, EditorLogic.saveNotice(wantedBeauty = false, hadPlan = false, beautyDropped = false, downscaledMp = 50))
        // Không phân tích được ảnh: không có kế hoạch làm đẹp.
        assertEquals(SaveNotice.NO_BEAUTY_ANALYSIS, EditorLogic.saveNotice(wantedBeauty = true, hadPlan = false, beautyDropped = false, downscaledMp = null))
        // Có kế hoạch nhưng GPU làm đẹp lỗi, Lưu lại không làm đẹp.
        assertEquals(SaveNotice.NO_BEAUTY_GPU, EditorLogic.saveNotice(wantedBeauty = true, hadPlan = true, beautyDropped = true, downscaledMp = 50))
    }

    @Test
    fun `thong bao loi luu`() {
        val vi = IllegalStateException("Không đủ bộ nhớ để xoay ảnh")
        assertEquals("Không đủ bộ nhớ để xoay ảnh", EditorLogic.saveErrorMessage(vi))
        assertEquals("Lưu thất bại – xem log", EditorLogic.saveErrorMessage(IllegalStateException("Bad state")))
        assertEquals("Lưu thất bại – xem log", EditorLogic.saveErrorMessage(OutOfMemoryError()))
        assertEquals("Lưu thất bại – xem log", EditorLogic.saveErrorMessage(SecurityException("Không quyền")))
    }
}

package com.tetherlut.app.ui.editor

import com.tetherlut.app.beauty.AnalysisStatus
import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.beauty.CategoryMask
import com.tetherlut.edit.beauty.FaceData
import com.tetherlut.edit.beauty.FaceMesh
import com.tetherlut.edit.beauty.PhotoAnalysis
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BeautyLogicTest {
    private val smooth = Adjust.SKIN_SMOOTH

    // Cảnh: Mịn da 40 cho cả cảnh; ảnh p1: mặt 1 (chỉ số 0-based) Mịn da 70.
    private val session = Session(
        id = "s",
        name = "Buổi",
        createdAtMs = 0,
        scenes = listOf(Scene("c1", "Cảnh 1", layer = EditLayer().with(smooth, 40f), photoIds = listOf("p1", "p2"))),
        photos = mapOf(
            "p1" to Photo("p1", "p1.jpg", "p1.jpg", PhotoSource.LIBRARY, 1, 1, layer = EditLayer().withFace(1, smooth, 70f)),
            "p2" to Photo("p2", "p2.jpg", "p2.jpg", PhotoSource.LIBRARY, 2, 2),
        ),
    )

    @Test
    fun `tat ca thi hien gia tri chung, chon mat thi hien gia tri rieng cua mat`() {
        assertEquals(40f, BeautyLogic.sliderValue(session, EditTarget.PHOTO, "p1", null, smooth), 0f)
        assertEquals(70f, BeautyLogic.sliderValue(session, EditTarget.PHOTO, "p1", 1, smooth), 0f)
        // Mặt không đè thì theo giá trị chung.
        assertEquals(40f, BeautyLogic.sliderValue(session, EditTarget.PHOTO, "p1", 0, smooth), 0f)
    }

    @Test
    fun `nhan dam khi mat dang chon de muc do`() {
        assertTrue(BeautyLogic.isOverridden(session, EditTarget.PHOTO, "p1", 1, smooth))
        assertFalse(BeautyLogic.isOverridden(session, EditTarget.PHOTO, "p1", 0, smooth))
        // "Tất cả" ở bậc ảnh: ảnh không tự đặt Mịn da (cảnh đặt).
        assertFalse(BeautyLogic.isOverridden(session, EditTarget.PHOTO, "p1", null, smooth))
        assertTrue(BeautyLogic.isOverridden(session, EditTarget.SCENE, "p1", null, smooth))
    }

    @Test
    fun `change voi gia tri null bo de cua mat, voi mat null sua gia tri chung`() {
        val layer = EditLayer().withFace(1, Adjust.FACE_SLIM, 30f).withFace(1, smooth, 70f)
        val cleared = BeautyLogic.change(layer, 1, Adjust.FACE_SLIM, null)
        assertEquals(mapOf(1 to mapOf(smooth to 70f)), cleared.faces)
        assertEquals(EditLayer(), BeautyLogic.change(cleared, 1, smooth, null))

        val set = BeautyLogic.change(EditLayer(), 2, Adjust.EYE_ENLARGE, 55f)
        assertEquals(mapOf(2 to mapOf(Adjust.EYE_ENLARGE to 55f)), set.faces)
        assertTrue(set.values.isEmpty())

        val all = BeautyLogic.change(EditLayer(), null, Adjust.CHIN_V, 25f)
        assertEquals(mapOf(Adjust.CHIN_V to 25f), all.values)
        assertEquals(EditLayer(), BeautyLogic.change(all, null, Adjust.CHIN_V, null))
    }

    @Test
    fun `thanh mat khoa khi khong co mat, min va trang da luon mo`() {
        assertFalse(BeautyLogic.faceEnabled(Adjust.FACE_SLIM, 0))
        assertFalse(BeautyLogic.faceEnabled(Adjust.CHIN_V, 0))
        assertFalse(BeautyLogic.faceEnabled(Adjust.EYE_ENLARGE, 0))
        assertFalse(BeautyLogic.faceEnabled(Adjust.NOSE_SLIM, 0))
        assertTrue(BeautyLogic.faceEnabled(Adjust.SKIN_SMOOTH, 0))
        assertTrue(BeautyLogic.faceEnabled(Adjust.SKIN_WHITEN, 0))
        assertTrue(BeautyLogic.faceEnabled(Adjust.SKIN_EVEN, 0))
        assertTrue(BeautyLogic.faceEnabled(Adjust.FACE_SLIM, 2))
    }

    @Test
    fun `thao tac theo mat ghi vao faces va reset chi bo de cua mat do`() {
        val committed = EditorLogic.applyAction(
            session, EditTarget.PHOTO, "p2", SliderEdits.Action.Commit(Adjust.NOSE_SLIM, 20f, subject = 0),
        )
        assertEquals(mapOf(0 to mapOf(Adjust.NOSE_SLIM to 20f)), committed.photos.getValue("p2").layer.faces)
        assertEquals(20f, BeautyLogic.sliderValue(committed, EditTarget.PHOTO, "p2", 0, Adjust.NOSE_SLIM), 0f)
        assertEquals(0f, BeautyLogic.sliderValue(committed, EditTarget.PHOTO, "p2", null, Adjust.NOSE_SLIM), 0f)

        val reset = EditorLogic.applyAction(committed, EditTarget.PHOTO, "p2", SliderEdits.Action.Reset(Adjust.NOSE_SLIM, subject = 0))
        assertTrue(reset.photos.getValue("p2").layer.isEmpty)
        // Reset "Tất cả" khi chỉ mặt đè: không sửa, không thêm lịch sử.
        assertEquals(committed, EditorLogic.applyAction(committed, EditTarget.PHOTO, "p2", SliderEdits.Action.Reset(Adjust.NOSE_SLIM)))
    }

    @Test
    fun `json buoi cua ke hoach 2 mo ra moi gia tri lam dep bang 0`() {
        val json = """
            {"id":"s","name":"Buổi cũ","createdAtMs":0,
             "recipeLayer":{"lutId":{"type":"use","id":"warm"},"values":{"EXPOSURE":10.0}},
             "scenes":[{"id":"c1","name":"Cảnh 1","layer":{"values":{"CONTRAST":5.0}},"photoIds":["p1"]}],
             "photos":{"p1":{"id":"p1","file":"originals/p1.jpg","displayName":"DSC1.JPG","source":"CAMERA",
               "captureTimeMs":1,"addedAtMs":2,"layer":{"values":{"SATURATION":-20.0}},
               "history":{"states":[{"values":{"SATURATION":-20.0}}],"index":0},
               "saved":{"uri":"content://x","renderKey":"lut=h;SATURATION=-20.0","savedAtMs":3}}}}
        """.trimIndent()
        val s = EditJson.decodeFromString(Session.serializer(), json)
        for (target in EditTarget.entries) {
            for (a in Adjust.beauty) {
                assertEquals(0f, BeautyLogic.sliderValue(s, target, "p1", null, a), 0f)
                assertEquals(0f, BeautyLogic.sliderValue(s, target, "p1", 0, a), 0f)
                assertFalse(BeautyLogic.isOverridden(s, target, "p1", null, a))
            }
        }
        val p = SessionOps.resolvedParams(s, "p1")
        assertTrue(p.faces.isEmpty())
        assertFalse(BeautyLogic.hasBeauty(p))
        assertEquals(-20f, p[Adjust.SATURATION], 0f)
    }

    @Test
    fun `hasBeauty tinh ca gia tri chung lan gia tri theo mat`() {
        assertFalse(BeautyLogic.hasBeauty(SessionOps.resolvedParams(session, "p2").copy(values = emptyMap())))
        assertTrue(BeautyLogic.hasBeauty(SessionOps.resolvedParams(session, "p2")))
        val onlyFace = SessionOps.resolvedParams(session.copy(scenes = listOf(session.scenes[0].copy(layer = EditLayer()))), "p1")
        assertTrue(BeautyLogic.hasBeauty(onlyFace))
    }

    @Test
    fun `huy hieu dat o goc tren trai vien mat, doi sang khung xem giu ty le`() {
        // Viền mặt nằm trong hộp x 0.4..0.6, y 0.2..0.5 của ảnh 2000x1000.
        val lm = FloatArray(FaceMesh.COUNT * 2) { 0.5f }
        FaceMesh.OVAL.forEachIndexed { i, id ->
            lm[2 * id] = 0.4f + 0.2f * (i % 2)
            lm[2 * id + 1] = 0.2f + 0.3f * ((i / 2) % 2)
        }
        val anchor = FaceMarkerLayout.anchor(FaceData(lm))
        assertEquals(0.4f, anchor.x, 1e-6f)
        assertEquals(0.2f, anchor.y, 1e-6f)
        // Ảnh 2:1 trong khung 1000x1000: rộng hết khung, cao 500, cách trên 250.
        val view = FaceMarkerLayout.toView(anchor, imageW = 2000, imageH = 1000, viewW = 1000f, viewH = 1000f)
        assertEquals(400f, view.x, 1e-3f)
        assertEquals(350f, view.y, 1e-3f)
    }

    /** Mặt có mũi (4) cách hai mép (234, 454) theo tỉ lệ [left] : [right] (chuẩn hóa, ảnh vuông). */
    private fun faceWithNose(left: Float, right: Float): FaceData {
        val lm = FloatArray(FaceMesh.COUNT * 2) { 0.5f }
        lm[2 * FaceMesh.FACE_EDGE_R] = 0.5f - left
        lm[2 * FaceMesh.FACE_EDGE_L] = 0.5f + right
        return FaceData(lm)
    }

    @Test
    fun `mat nghieng - bao khi mat dang chon nghieng hoac moi mat deu nghieng`() {
        val frontal = faceWithNose(0.2f, 0.2f)
        val turned = faceWithNose(0.05f, 0.2f)
        val scan = FaceScan(
            "p1", AnalysisStatus.DONE,
            PhotoAnalysis(imageW = 100, imageH = 100, faces = listOf(frontal, turned), maskW = 4, maskH = 4) to
                CategoryMask(4, 4, ByteArray(16)),
        )
        assertEquals(listOf(false, true), scan.turnedFaces)
        assertTrue(BeautyLogic.showTurnedNotice(scan.turnedFaces, 1))
        assertFalse(BeautyLogic.showTurnedNotice(scan.turnedFaces, 0))
        // "Tất cả": chỉ báo khi mọi mặt đều nghiêng.
        assertFalse(BeautyLogic.showTurnedNotice(scan.turnedFaces, null))
        assertTrue(BeautyLogic.showTurnedNotice(listOf(true, true), null))
        assertFalse(BeautyLogic.showTurnedNotice(emptyList(), null))
        assertEquals(emptyList<Boolean>(), FaceScan("p1", AnalysisStatus.RUNNING).turnedFaces)
    }

    @Test
    fun `muc PERSON ghi theo nguoi, doc gia tri va nhan dam theo nguoi`() {
        val arm = Adjust.ARM_SLIM
        val l = BeautyLogic.change(EditLayer(), 1, arm, 40f)
        assertEquals(mapOf(1 to mapOf(arm to 40f)), l.people)
        assertTrue(l.faces.isEmpty())
        assertEquals(mapOf(arm to 25f), BeautyLogic.change(EditLayer(), null, arm, 25f).values)
        assertTrue(BeautyLogic.change(l, 1, arm, null).people.isEmpty())

        val own = EditLayer().with(arm, 10f).withPerson(0, arm, 60f)
        val s = session.copy(photos = session.photos + ("p2" to session.photos.getValue("p2").copy(layer = own)))
        assertEquals(60f, BeautyLogic.sliderValue(s, EditTarget.PHOTO, "p2", 0, arm), 0f)
        assertEquals(10f, BeautyLogic.sliderValue(s, EditTarget.PHOTO, "p2", 1, arm), 0f)
        assertEquals(10f, BeautyLogic.sliderValue(s, EditTarget.PHOTO, "p2", null, arm), 0f)
        assertTrue(BeautyLogic.isOverridden(s, EditTarget.PHOTO, "p2", 0, arm))
        assertFalse(BeautyLogic.isOverridden(s, EditTarget.PHOTO, "p2", 1, arm))
        assertTrue(BeautyLogic.isOverridden(s, EditTarget.PHOTO, "p2", null, arm))
    }

    @Test
    fun `chi so doi tuong chon theo pham vi cua muc`() {
        assertEquals(2, BeautyLogic.subject(Adjust.EYE_ENLARGE, face = 2, person = 1))
        assertEquals(1, BeautyLogic.subject(Adjust.BODY_SLIM, face = 2, person = 1))
        assertEquals(null, BeautyLogic.subject(Adjust.LEG_LENGTHEN, face = 2, person = 1))
        assertEquals(null, BeautyLogic.subject(Adjust.EXPOSURE, face = 2, person = 1))
    }
}

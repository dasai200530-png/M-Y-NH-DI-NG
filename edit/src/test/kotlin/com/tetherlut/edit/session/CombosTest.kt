package com.tetherlut.edit.session

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.crop.PhotoCrop
import com.tetherlut.edit.effects.LocalMask
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CombosTest {
    private fun p(id: String, layer: EditLayer = EditLayer()) = Photo(id, "$id.jpg", id, PhotoSource.CAMERA, 0, 0, layer = layer)

    private val base = Session(
        "s", "K", 0,
        recipeLayer = EditLayer(lutId = LutRef.Use("buoi"), values = mapOf(Adjust.CONTRAST to 10f)),
        scenes = listOf(Scene("c1", "Cảnh 1", EditLayer(values = mapOf(Adjust.SATURATION to -20f)), listOf("a", "b"))),
        photos = listOf(
            p("a", EditLayer(lutId = LutRef.Use("am"), values = mapOf(Adjust.EXPOSURE to 0.3f), faces = mapOf(0 to mapOf(Adjust.SKIN_SMOOTH to 40f)))),
            p("b"),
        ).associateBy { it.id },
    )

    private val region = LocalMask.newRadial(1.5f).copy(exposure = 40f)

    @Test
    fun `luu combo giu ca vung, tung nguoi, diem chan, khung cat, bo net gan voi mot tam`() {
        val full = EditLayer(
            values = mapOf(Adjust.EXPOSURE to 10f, Adjust.LEG_LENGTHEN to 20f),
            faces = mapOf(0 to mapOf(Adjust.SKIN_SMOOTH to 40f)), people = mapOf(1 to mapOf(Adjust.BODY_SLIM to 30f)),
            legStart = 0.6f, crop = PhotoCrop(angle = 2f), locals = listOf(region),
            pushes = listOf(PushStroke(0.5f, 0.5f, 0.6f, 0.5f, 0.1f)), patches = listOf(PatchRef("v", 0f, 0f, 0.1f, 0.1f)),
        )
        val s = base.copy(photos = base.photos + ("a" to p("a", full)))
        val c = Combos.capture(s, "a")
        assertEquals(full.faces, c.faces)
        assertEquals(full.people, c.people)
        assertEquals(0.6f, c.legStart)
        assertEquals(full.crop, c.crop)
        assertEquals(listOf(region), c.locals)
        assertTrue(c.pushes.isEmpty() && c.patches.isEmpty())
        assertEquals(ComboPart.entries, Combos.partsOf(s, "a"))
        assertEquals(listOf("cọ đẩy", "chấm mụn, xóa vật"), Combos.leftOut(s, "a"))
        assertEquals(listOf("1 vùng", "từng người", "khung cắt"), Combos.extras(c))
        val colour = Combos.capture(s, "a", emptySet())
        assertTrue(colour.locals.isEmpty() && colour.faces.isEmpty() && colour.people.isEmpty() && colour.crop == null)
        assertEquals(0.6f, colour.legStart) // đang kéo chân thì điểm chân phải đi theo
        // Áp sang ảnh khác: thấy đúng như ảnh gốc, trừ phần không mang được.
        val r = SessionOps.resolvedParams(Combos.apply(s, "b", c), "b")
        val want = SessionOps.resolvedParams(s, "a")
        assertEquals(want.copy(pushes = emptyList(), patches = emptyList(), locals = emptyList()), r.copy(locals = emptyList()))
        assertEquals(listOf(region), r.locals.map { it.copy(fromCombo = false) })
    }

    @Test
    fun `doi combo thi vung cua combo cu di, vung tu them o lai`() {
        val own = LocalMask.newBand().copy(warmth = 10f)
        val s0 = base.copy(photos = base.photos + ("b" to p("b", EditLayer(locals = listOf(own)))))
        val withRegion = EditLayer(lutId = LutRef.None, locals = List(4) { region }, faces = mapOf(0 to mapOf(Adjust.EYE_ENLARGE to 20f)), legStart = 0.5f)
        val one = Combos.apply(s0, "b", withRegion.copy(locals = listOf(region)))
        assertEquals(listOf(own, region.copy(fromCombo = true)), SessionOps.resolvedParams(one, "b").locals)
        val again = Combos.apply(one, "b", withRegion.copy(locals = listOf(region)))
        assertEquals(2, SessionOps.resolvedParams(again, "b").locals.size)
        val plain = SessionOps.resolvedParams(Combos.apply(one, "b", EditLayer(lutId = LutRef.None)), "b")
        assertEquals(listOf(own), plain.locals)
        assertTrue(plain.faces.isEmpty() && plain.legStart == null)
        assertEquals(4, SessionOps.resolvedParams(Combos.apply(s0, "b", withRegion), "b").locals.size)
    }

    @Test
    fun `combo ca buoi co vung thi anh nao cung co, sua hay xoa rieng tung anh duoc`() {
        val s = SessionOps.applyRecipe(base, "x", EditLayer(locals = listOf(region)))
        assertEquals(listOf(region), SessionOps.resolvedParams(s, "b").locals)
        val off = SessionOps.editLocals(s, "b") { emptyList() }
        assertTrue(SessionOps.resolvedParams(off, "b").locals.isEmpty())
        assertEquals(listOf(region), SessionOps.resolvedParams(off, "a").locals)
        val more = SessionOps.editLocals(s, "b") { it + region }
        assertEquals(2, SessionOps.resolvedParams(more, "b").locals.size)
        assertTrue(SessionOps.resolvedParams(Combos.apply(s, "b", EditLayer(lutId = LutRef.None)), "b").locals.isEmpty())
        // Không có gì để bỏ thì không ghi dấu "đã sửa".
        val none = SessionOps.editLocals(SessionOps.editLocals(base, "b") { listOf(region) }, "b") { emptyList() }
        assertTrue(none.photos.getValue("b").layer.isEmpty)
    }

    @Test
    fun `chon combo cho anh sau thi anh moi ve mang du`() {
        val combo = EditLayer(lutId = LutRef.Use("am"), values = mapOf(Adjust.EXPOSURE to 5f), locals = listOf(region), faces = mapOf(0 to mapOf(Adjust.EYE_ENLARGE to 20f)))
        val s = NextPhoto.combo(base, "x", combo)
        val shot = NextPhoto.incoming(SceneRules.addPhoto(s, p("c"), 60_000) { "n" }, "c")
        val r = SessionOps.resolvedParams(shot, "c")
        assertEquals("am", r.lutId)
        assertEquals(1, r.locals.size)
        assertEquals(20f, r.forFace(0, Adjust.EYE_ENLARGE))
        // Kiểu "như ảnh trước" thì không tự mang vùng sang.
        val like = NextPhoto.incoming(SceneRules.addPhoto(NextPhoto.like(Combos.apply(base, "a", combo), "a"), p("c"), 60_000) { "n" }, "c")
        assertTrue(SessionOps.resolvedParams(like, "c").locals.isEmpty())
    }

    @Test
    fun `luu combo lay dung mau dang thay`() {
        val c = Combos.look(base, "a")
        assertEquals(LutRef.Use("am"), c.lutId)
        assertEquals(mapOf(Adjust.CONTRAST to 10f, Adjust.SATURATION to -20f, Adjust.EXPOSURE to 0.3f), c.values)
        assertTrue(c.faces.isEmpty())
        assertTrue(c.pushes.isEmpty())
    }

    @Test
    fun `ap combo cho anh khac thi anh trong y het va van giu net day`() {
        val combo = EditLayer(lutId = LutRef.Use("am"), values = mapOf(Adjust.EXPOSURE to 0.5f))
        val stroke = PushStroke(0.5f, 0.5f, 0.6f, 0.5f, 0.1f)
        val s0 = base.copy(photos = base.photos + ("b" to p("b", EditLayer(pushes = listOf(stroke)))))
        val s = Combos.apply(s0, "b", combo)
        val r = SessionOps.resolvedParams(s, "b")
        assertEquals("am", r.lutId)
        assertEquals(0.5f, r[Adjust.EXPOSURE])
        assertEquals(Adjust.CONTRAST.default, r[Adjust.CONTRAST])
        assertEquals(Adjust.SATURATION.default, r[Adjust.SATURATION])
        assertEquals(listOf(stroke), s.photos.getValue("b").layer.pushes)
        assertTrue(s.photos.getValue("b").history.canUndo)
    }
}

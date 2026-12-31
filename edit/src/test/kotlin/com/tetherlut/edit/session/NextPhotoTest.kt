package com.tetherlut.edit.session

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.PatchRef
import com.tetherlut.edit.PushStroke
import com.tetherlut.edit.crop.PhotoCrop
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NextPhotoTest {
    private fun p(id: String, added: Long, layer: EditLayer = EditLayer()) =
        Photo(id, "$id.jpg", id, PhotoSource.CAMERA, added, added, layer = layer)

    /** Ảnh mới về như SessionRepository.addPhotos làm. */
    private fun Session.shoot(id: String, added: Long, gapMs: Long = 60_000): Session =
        NextPhoto.incoming(SceneRules.addPhoto(this, p(id, added), gapMs) { "canh-$id" }, id)

    private fun Session.set(id: String, a: Adjust, v: Float) = SessionOps.edit(this, EditTarget.PHOTO, id) { it.with(a, v) }

    private fun Session.look(id: String) = SessionOps.resolvedParams(this, id)

    private val empty = Session("s", "K", 0)

    @Test
    fun `mac dinh anh sau nhu anh truoc`() {
        val s = empty.shoot("a", 1).set("a", Adjust.EXPOSURE, 20f).set("a", Adjust.SKIN_SMOOTH, 35f)
        val s2 = NextPhoto.chooseLut(s, "a", LutRef.Use("am")).shoot("b", 2).shoot("c", 3)
        for (id in listOf("b", "c")) {
            assertEquals("am", s2.look(id).lutId)
            assertEquals(20f, s2.look(id)[Adjust.EXPOSURE])
            assertEquals(35f, s2.look(id)[Adjust.SKIN_SMOOTH])
            assertFalse(s2.photos.getValue(id).history.canUndo)
        }
        assertEquals("c", NextPhoto.sourceId(s2))
    }

    @Test
    fun `chup lien tiep roi moi sua mot tam cu thi anh sau theo tam vua sua`() {
        val s = empty.shoot("a", 1).shoot("b", 2).shoot("c", 3).set("a", Adjust.CONTRAST, 15f)
        assertEquals("a", NextPhoto.sourceId(s))
        val after = s.shoot("d", 4)
        assertEquals(15f, after.look("d")[Adjust.CONTRAST])
        assertEquals(0f, after.look("b")[Adjust.CONTRAST])
        assertEquals(0f, after.look("c")[Adjust.CONTRAST])
    }

    @Test
    fun `khong mang khung cat net day vung xoa va chinh rieng tung mat`() {
        val s = empty.shoot("a", 1).let { s0 ->
            SessionOps.edit(s0, EditTarget.PHOTO, "a") {
                EditLayer(
                    values = mapOf(Adjust.EXPOSURE to 10f),
                    faces = mapOf(0 to mapOf(Adjust.EYE_ENLARGE to 50f)),
                    people = mapOf(0 to mapOf(Adjust.BODY_SLIM to 50f)),
                    legStart = 0.5f,
                    pushes = listOf(PushStroke(0.5f, 0.5f, 0.1f, 0.01f, 0f)),
                    patches = listOf(PatchRef("v", 0f, 0f, 0.1f, 0.1f)),
                    crop = PhotoCrop(angle = 2f, x = 0.1f, w = 0.8f),
                )
            }
        }.shoot("b", 2)
        assertEquals(EditLayer(values = mapOf(Adjust.EXPOSURE to 10f)), s.photos.getValue("b").layer)
    }

    @Test
    fun `chi cat hay xoa vat o anh cu thi anh mau khong doi`() {
        val s = empty.shoot("a", 1).shoot("b", 2).set("b", Adjust.EXPOSURE, 10f)
        val cropped = SessionOps.edit(s, EditTarget.PHOTO, "a") { it.copy(crop = PhotoCrop(angle = 3f)) }
        assertEquals("b", NextPhoto.sourceId(cropped))
    }

    @Test
    fun `hoan tac cung la doi chinh`() {
        val s = empty.shoot("a", 1).set("a", Adjust.EXPOSURE, 40f)
        val undone = SessionOps.undo(s, "a").shoot("b", 2)
        assertEquals(0f, undone.look("b")[Adjust.EXPOSURE])
        assertEquals(40f, SessionOps.redo(undone, "a").shoot("c", 3).look("c")[Adjust.EXPOSURE])
    }

    @Test
    fun `anh chua chinh gi thi anh sau khong bi danh dau da sua`() {
        val base = empty.copy(recipeLayer = EditLayer(lutId = LutRef.Use("buoi"), values = mapOf(Adjust.CONTRAST to 5f)))
        val s = base.shoot("a", 1).shoot("b", 2)
        assertTrue(s.photos.getValue("b").layer.isEmpty)
        assertEquals("buoi", s.look("b").lutId)
    }

    @Test
    fun `sang canh moi van giong anh truoc`() {
        val s0 = empty.shoot("a", 1)
        val s = SessionOps.edit(s0, EditTarget.SCENE, "a") { it.with(Adjust.SATURATION, -20f).withLut(LutRef.Use("canh")) }
            .shoot("b", 10_000_000)
        assertEquals(2, s.scenes.size)
        assertEquals(-20f, s.look("b")[Adjust.SATURATION])
        assertEquals("canh", s.look("b").lutId)
    }

    @Test
    fun `anh truoc bo mau thi anh sau cung khong mau`() {
        val base = empty.copy(recipeLayer = EditLayer(lutId = LutRef.Use("buoi")))
        val s = NextPhoto.chooseLut(base.shoot("a", 1), "a", LutRef.None).shoot("b", 2)
        assertNull(s.look("b").lutId)
    }

    @Test
    fun `combo thi chinh tay tung anh khong lam doi anh sau`() {
        val combo = EditLayer(lutId = LutRef.Use("am"), values = mapOf(Adjust.EXPOSURE to 12f))
        val s = NextPhoto.combo(empty.shoot("a", 1), "Phố chiều", combo)
        assertEquals(NextMode.COMBO, NextPhoto.mode(s))
        assertTrue(s.photos.getValue("a").layer.isEmpty)
        val after = NextPhoto.chooseLut(s.shoot("b", 2), "b", LutRef.Use("lanh")).set("b", Adjust.EXPOSURE, 60f).shoot("c", 3)
        assertEquals("am", after.look("c").lutId)
        assertEquals(12f, after.look("c")[Adjust.EXPOSURE])
    }

    @Test
    fun `combo thay ca chinh cua buoi`() {
        val base = empty.copy(recipeLayer = EditLayer(values = mapOf(Adjust.CONTRAST to 30f)))
        val s = NextPhoto.combo(base, "x", EditLayer(lutId = LutRef.None, values = mapOf(Adjust.EXPOSURE to 5f))).shoot("a", 1)
        assertEquals(0f, s.look("a")[Adjust.CONTRAST])
        assertEquals(5f, s.look("a")[Adjust.EXPOSURE])
    }

    @Test
    fun `goc thi anh sau khong chinh gi`() {
        val base = empty.copy(recipeLayer = EditLayer(lutId = LutRef.Use("buoi"), values = mapOf(Adjust.CONTRAST to 30f)))
        val s = NextPhoto.original(base.shoot("a", 1)).shoot("b", 2)
        assertNull(s.look("b").lutId)
        assertEquals(0f, s.look("b")[Adjust.CONTRAST])
        assertEquals("buoi", s.look("a").lutId)
        assertEquals("buoi", NextPhoto.like(s, "a").shoot("c", 3).look("c").lutId)
    }

    @Test
    fun `khoa thi sua anh nao cung khong doi anh sau`() {
        val s = NextPhoto.toggleLock(empty.shoot("a", 1).set("a", Adjust.EXPOSURE, 10f))
        assertTrue(s.lutLocked)
        assertSame(s, NextPhoto.original(s))
        assertSame(s, NextPhoto.combo(s, "x", EditLayer()))
        assertSame(s, NextPhoto.like(s, "a"))
        assertSame(s, NextPhoto.lutForAll(s, "a"))
        val after = s.shoot("b", 2).set("b", Adjust.EXPOSURE, 90f).set("a", Adjust.EXPOSURE, 80f).shoot("c", 3)
        assertEquals(10f, after.look("c")[Adjust.EXPOSURE])
        val open = NextPhoto.toggleLock(after)
        assertFalse(open.lutLocked)
        assertEquals(NextMode.LIKE_PHOTO, NextPhoto.mode(open))
        assertNull(open.nextCombo)
        assertEquals(33f, open.set("b", Adjust.EXPOSURE, 33f).shoot("d", 4).look("d")[Adjust.EXPOSURE])
    }

    @Test
    fun `khoa combo hay goc roi mo thi giu che do`() {
        val c = NextPhoto.combo(empty, "x", EditLayer(values = mapOf(Adjust.EXPOSURE to 5f)))
        assertEquals(c, NextPhoto.toggleLock(NextPhoto.toggleLock(c)))
        val o = NextPhoto.original(empty)
        assertEquals(o, NextPhoto.toggleLock(NextPhoto.toggleLock(o)))
    }

    @Test
    fun `chon mau chi doi anh dang xem va hoan tac duoc`() {
        val s = empty.shoot("a", 1).shoot("b", 2)
        val c = NextPhoto.chooseLut(s, "b", LutRef.Use("mono"))
        assertEquals("mono", c.look("b").lutId)
        assertNull(c.look("a").lutId)
        assertSame(c, NextPhoto.chooseLut(c, "b", LutRef.Use("mono")))
        assertNull(SessionOps.undo(c, "b").look("b").lutId)
    }

    @Test
    fun `mau cua anh cho ca buoi`() {
        val s = NextPhoto.chooseLut(empty.shoot("a", 1).shoot("b", 2).copy(recipeName = "Cưới"), "b", LutRef.Use("mono"))
        val all = NextPhoto.lutForAll(s, "b")
        assertEquals(LutRef.Use("mono"), all.recipeLayer.lutId)
        assertNull(all.recipeName)
        assertEquals("mono", all.look("a").lutId)
        assertTrue(all.photos.values.all { it.layer.lutId == null })
        assertNull(NextPhoto.lutForAll(empty.shoot("a", 1), "a").recipeLayer.lutId)
    }

    @Test
    fun `anh mau bi xoa thi ve anh moi nhat, buoi trong thi khong co`() {
        val s = empty.shoot("a", 1).shoot("b", 2).set("a", Adjust.EXPOSURE, 10f)
        assertEquals("b", NextPhoto.sourceId(SessionOps.removePhotos(s, setOf("a"))))
        assertNull(NextPhoto.sourceId(empty))
        val locked = NextPhoto.toggleLock(empty).shoot("a", 1)
        assertTrue(locked.photos.getValue("a").layer.isEmpty)
    }

    @Test
    fun `xoa LUT thi anh sau thoi dung LUT do`() {
        val s = NextPhoto.combo(empty, "x", EditLayer(lutId = LutRef.Use("mat"), values = mapOf(Adjust.EXPOSURE to 5f)))
        val after = SessionOps.clearLutEverywhere(s, "mat").shoot("a", 1)
        assertNull(after.look("a").lutId)
        assertEquals(5f, after.look("a")[Adjust.EXPOSURE])
    }

    @Test
    fun `anh da co chinh rieng thi giu nguyen`() {
        val s = empty.shoot("a", 1).set("a", Adjust.EXPOSURE, 10f)
        val own = SceneRules.addPhoto(s, p("b", 2, EditLayer(lutId = LutRef.Use("rieng"))), 60_000) { "x" }
        assertEquals(EditLayer(lutId = LutRef.Use("rieng")), NextPhoto.incoming(own, "b").photos.getValue("b").layer)
        assertSame(s, NextPhoto.incoming(s, "khong-co"))
    }

    @Test
    fun `buoi cu doc len van dung che do cu`() {
        val withCombo = EditJson.decodeFromString<Session>(
            """{"id":"s","name":"K","createdAtMs":0,"nextCombo":{"values":{"EXPOSURE":5.0}},"nextComboName":"Phố"}""",
        )
        assertEquals(NextMode.COMBO, NextPhoto.mode(withCombo))
        assertEquals(5f, withCombo.shoot("a", 1).look("a")[Adjust.EXPOSURE])
        val plain = EditJson.decodeFromString<Session>("""{"id":"s","name":"K","createdAtMs":0}""")
        assertEquals(NextMode.LIKE_PHOTO, NextPhoto.mode(plain))
        val s = NextPhoto.original(plain)
        assertEquals(s, EditJson.decodeFromString<Session>(EditJson.encodeToString(Session.serializer(), s)))
    }
}

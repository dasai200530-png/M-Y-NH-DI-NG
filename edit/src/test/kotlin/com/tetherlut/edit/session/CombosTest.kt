package com.tetherlut.edit.session

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.PushStroke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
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

    @Test
    fun `luu combo lay dung mau dang thay nhung bo chinh rieng tung mat`() {
        val c = Combos.capture(base, "a")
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

    @Test
    fun `combo cho anh chup tiep khong doi anh cu va gan vao anh moi`() {
        val combo = Combos.capture(base, "a")
        val s = Combos.useForNext(base, "Phố cổ", combo)
        assertEquals(LutRef.Use("am"), s.nextLut)
        assertEquals("Phố cổ", s.nextComboName)
        assertEquals(base.photos, s.photos)
        val added = SceneRules.addPhoto(s, NextLut.forIncoming(s, p("c")), 60_000L) { "c2" }
        val after = Combos.forIncoming(added, "c")
        val r = SessionOps.resolvedParams(after, "c")
        assertEquals("am", r.lutId)
        assertEquals(0.3f, r[Adjust.EXPOSURE])
        assertEquals(-20f, r[Adjust.SATURATION])
    }

    @Test
    fun `khoa mau thi combo khong doi LUT anh tiep theo`() {
        val s = Combos.useForNext(base.copy(lutLocked = true), null, EditLayer(lutId = LutRef.Use("x"), values = mapOf(Adjust.EXPOSURE to 1f)))
        assertNull(s.nextLut)
        assertEquals(mapOf(Adjust.EXPOSURE to 1f), s.nextCombo?.values)
    }

    @Test
    fun `anh moi da co chinh rieng thi giu nguyen va bo combo thi thoi`() {
        val s = Combos.useForNext(base, null, EditLayer(values = mapOf(Adjust.EXPOSURE to 1f)))
        val own = base.copy(photos = base.photos).let { s.copy(photos = it.photos) }
        assertSame(own, Combos.forIncoming(own, "a"))
        val cleared = Combos.clearNext(s)
        assertNull(cleared.nextCombo)
        assertSame(cleared, Combos.forIncoming(cleared, "b"))
    }
}

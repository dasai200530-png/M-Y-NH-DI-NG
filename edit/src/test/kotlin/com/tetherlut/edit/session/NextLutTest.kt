package com.tetherlut.edit.session

import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NextLutTest {
    private fun p(id: String) = Photo(id, "$id.jpg", id, PhotoSource.CAMERA, 0, 0)

    private val base = Session(
        "s", "K", 0,
        recipeName = "Cưới",
        recipeLayer = EditLayer(lutId = LutRef.Use("buoi")),
        scenes = listOf(Scene("c1", "Cảnh 1", EditLayer(lutId = LutRef.Use("canh")), listOf("a", "b"))),
        photos = listOf(p("a"), p("b")).associateBy { it.id },
    )

    @Test
    fun `chua chon thi anh moi theo buoi`() {
        val photo = p("c")
        assertSame(photo, NextLut.forIncoming(base, photo))
        assertEquals(LutRef.Use("buoi"), NextLut.shown(base))
    }

    @Test
    fun `chon mau cho anh tiep theo khong doi anh cu tru anh dang xem`() {
        val s = NextLut.choose(base, LutRef.Use("mono"), currentPhotoId = "b")
        assertEquals(LutRef.Use("mono"), s.nextLut)
        assertNull(s.photos.getValue("a").layer.lutId)
        assertEquals(LutRef.Use("mono"), s.photos.getValue("b").layer.lutId)
        assertEquals(LutRef.Use("mono"), NextLut.forIncoming(s, p("c")).layer.lutId)
        assertEquals(LutRef.Use("buoi"), s.recipeLayer.lutId)
    }

    @Test
    fun `chon goc la khong mau`() {
        val s = NextLut.choose(base, LutRef.None, null)
        assertEquals(LutRef.None, NextLut.forIncoming(s, p("c")).layer.lutId)
    }

    @Test
    fun `anh co lut rieng thi giu`() {
        val s = NextLut.choose(base, LutRef.Use("mono"), null)
        val own = p("c").copy(layer = EditLayer(lutId = LutRef.Use("rieng")))
        assertEquals(LutRef.Use("rieng"), NextLut.forIncoming(s, own).layer.lutId)
    }

    @Test
    fun `khoa thi khong doi duoc`() {
        val locked = NextLut.toggleLock(base)
        assertTrue(locked.lutLocked)
        assertSame(locked, NextLut.choose(locked, LutRef.Use("mono"), "a"))
        assertSame(locked, NextLut.applyToAll(locked))
        assertFalse(NextLut.toggleLock(locked).lutLocked)
    }

    @Test
    fun `ap ca buoi`() {
        val chosen = NextLut.choose(base, LutRef.Use("mono"), "a")
        val all = NextLut.applyToAll(chosen)
        assertEquals(LutRef.Use("mono"), all.recipeLayer.lutId)
        assertNull(all.recipeName)
        assertNull(all.nextLut)
        assertTrue(all.photos.values.all { it.layer.lutId == null })
        assertTrue(all.scenes.all { it.layer.lutId == null })
    }

    @Test
    fun `ap goc ca buoi`() {
        val all = NextLut.applyToAll(NextLut.choose(base, LutRef.None, null))
        assertNull(all.recipeLayer.lutId)
    }
}

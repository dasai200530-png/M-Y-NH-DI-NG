package com.tetherlut.app.ui

import com.tetherlut.app.ui.session.ShootLogic
import com.tetherlut.app.ui.session.ShootLogic.SaveLabel
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.lut.LutEntry
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShootLogicTest {
    private fun p(id: String, added: Long, capture: Long, saved: Boolean = false) = Photo(
        id, "$id.jpg", id, PhotoSource.CAMERA, capture, added,
        saved = if (saved) SavedInfo("u", "k", 0) else null,
    )

    // Giờ trong máy ảnh sai (ảnh c chụp "trước" nhưng về máy sau cùng): vẫn hiện c đầu tiên.
    private val s = Session(
        "s", "K", 0,
        photos = listOf(p("a", 10, 500), p("b", 20, 600, saved = true), p("c", 30, 100)).associateBy { it.id },
    )

    @Test
    fun `anh ve may sau cung len dau`() {
        assertEquals(listOf("c", "b", "a"), ShootLogic.newestFirst(s))
    }

    @Test
    fun `lut cua buoi`() {
        assertNull(ShootLogic.sessionLut(s))
        val withLut = s.copy(recipeLayer = EditLayer(lutId = LutRef.Use("x")))
        assertEquals("x", ShootLogic.sessionLut(withLut))
        assertNull(ShootLogic.sessionLut(s.copy(recipeLayer = EditLayer(lutId = LutRef.None))))
    }

    @Test
    fun `dai lut yeu thich truoc`() {
        val e = listOf(
            LutEntry("1", "Zeta", "g", false, "h"),
            LutEntry("2", "alpha", "g", false, "h"),
            LutEntry("3", "Mono", "g", true, "h"),
        )
        assertEquals(listOf("3", "2", "1"), ShootLogic.lutStrip(e).map { it.id })
    }

    @Test
    fun `nhan nut luu`() {
        assertEquals(SaveLabel.SAVE, ShootLogic.saveLabel(s, "a", emptySet(), emptySet()))
        assertEquals(SaveLabel.SAVING, ShootLogic.saveLabel(s, "a", setOf("a"), emptySet()))
        assertEquals(SaveLabel.SAVED, ShootLogic.saveLabel(s, "b", emptySet(), emptySet()))
        assertEquals(SaveLabel.RESAVE, ShootLogic.saveLabel(s, "b", emptySet(), setOf("b")))
    }
}

package com.tetherlut.app.ui.collage

import com.tetherlut.app.template.TemplateEntry
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.template.BuiltInTemplates
import com.tetherlut.edit.template.Template
import com.tetherlut.edit.template.TemplateCell
import com.tetherlut.edit.template.TemplateText
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

class CollageViewModelLogicTest {
    @Test
    fun newCollageHasFreshIdEmptySlotsAndDefaultTexts() {
        val t = BuiltInTemplates.byId("polaroid")!!
        val a = CollageViewModelLogic.newCollage(t, "c1", 100L)
        val b = CollageViewModelLogic.newCollage(t, "c2", 100L)
        assertEquals("c1", a.id)
        assertTrue(a.id != b.id)
        assertEquals("polaroid", a.templateId)
        assertTrue(a.slots.isEmpty())
        assertEquals(t.texts.associate { it.id to it.text }, a.texts)
        assertEquals(100L, a.createdAtMs)
        assertNull(a.saved)
    }

    @Test
    fun groupsFollowCategoryThenImported() {
        val builtIn = BuiltInTemplates.all().map { TemplateEntry(it, true) }
        val imported = TemplateEntry(
            Template(id = "x", name = "X", category = "Story", width = 300, height = 300, cells = listOf(TemplateCell(0f, 0f, 1f, 1f, 0))),
            false,
        )
        val groups = CollageViewModelLogic.groups(builtIn + imported)
        assertEquals(listOf("Story", "Khung", "Photobooth", null), groups.map { it.category })
        assertEquals(listOf(imported), groups.last().entries)
        assertEquals(3, groups.first().entries.size)
    }

    @Test
    fun groupsOmitEmptyImported() {
        val groups = CollageViewModelLogic.groups(BuiltInTemplates.all().map { TemplateEntry(it, true) })
        assertEquals(listOf("Story", "Khung", "Photobooth"), groups.map { it.category })
    }

    @Test
    fun changedSinceSaved() {
        val saved = SavedInfo("u", "k1", 1L)
        assertTrue(CollageViewModelLogic.changedSinceSaved(null, "k1"))
        assertTrue(CollageViewModelLogic.changedSinceSaved(saved, "k2"))
        assertTrue(CollageViewModelLogic.changedSinceSaved(saved, null))
        assertFalse(CollageViewModelLogic.changedSinceSaved(saved, "k1"))
    }

    @Test
    fun savedPhotosComeFirstKeepingOrder() {
        fun photo(id: String, saved: Boolean) = Photo(
            id, "$id.jpg", id, PhotoSource.LIBRARY, 0, 0, saved = if (saved) SavedInfo("u", "k", 1L) else null,
        )
        val s = Session(
            "s", "S", 0,
            scenes = listOf(Scene("a", "A", photoIds = listOf("p1", "p2")), Scene("b", "B", photoIds = listOf("p3", "p4"))),
            photos = listOf(photo("p1", false), photo("p2", true), photo("p3", false), photo("p4", true)).associateBy { it.id },
        )
        assertEquals(listOf("p2", "p4", "p1", "p3"), CollageViewModelLogic.photoOrder(s))
    }

    @Test
    fun dirtyFlagStaysSetUntilWriteSucceeds() {
        val f = DirtyFlag()
        assertFalse(f.isDirty)
        f.mark()
        // Ghi bắt đầu (đọc thế hệ) nhưng không bao giờ xong, ví dụ bị hủy khi chờ khóa: cờ vẫn bật.
        f.current()
        assertTrue(f.isDirty)
    }

    @Test
    fun dirtyFlagOlderWriteDoesNotClearNewerEdit() {
        val f = DirtyFlag()
        f.mark()
        val gen = f.current()
        f.mark() // sửa tiếp khi lần ghi gen đang chạy
        f.written(gen)
        assertTrue(f.isDirty)
        f.written(f.current())
        assertFalse(f.isDirty)
    }

    @Test
    fun dirtyFlagClearedByWriteOfCurrentGeneration() {
        val f = DirtyFlag()
        f.mark()
        f.written(f.current())
        assertFalse(f.isDirty)
        f.written(0)
        assertFalse(f.isDirty)
    }

    @Test
    fun defaultTextsFollowTemplate() {
        val t = Template(id = "t", name = "T", width = 300, height = 300, cells = listOf(TemplateCell(0f, 0f, 1f, 1f, 0)))
        assertEquals(emptyMap<String, String>(), CollageViewModelLogic.newCollage(t, "c", 0).texts)
        val withText = t.copy(texts = listOf(TemplateText("a", "Xin chào", 0f, 0f, 1f, 0.1f, 0.05f)))
        assertEquals(mapOf("a" to "Xin chào"), CollageViewModelLogic.newCollage(withText, "c", 0).texts)
    }
}

package com.tetherlut.edit.store

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.AtomicFiles
import com.tetherlut.edit.EditJson
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.session.EditHistory
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionStoreTest {
    private val root: File = Files.createTempDirectory("sessions").toFile()
    private val logs = mutableListOf<String>()
    private val store = SessionStore(root) { logs += it }

    private fun populated(base: Session): Session {
        val l1 = EditLayer().withLut(LutRef.Use("lut1")).with(Adjust.EXPOSURE, 20f)
        val l2 = EditLayer().withLut(LutRef.None)
        val p1 = Photo(
            "p1", "originals/p1.jpg", "IMG_1", PhotoSource.CAMERA, 1000L, 2000L,
            rawFileName = "IMG_1.NEF", layer = l1,
            history = EditHistory(listOf(EditLayer(), l1), 1),
            saved = SavedInfo("content://x/1", "key", 3000L),
        )
        val p2 = Photo("p2", "originals/p2.jpg", "IMG_2", PhotoSource.LIBRARY, 1100L, 2100L, layer = l2)
        return base.copy(
            recipeName = "R",
            recipeLayer = l2,
            scenes = listOf(Scene("s1", "Cảnh 1", l1, listOf("p1", "p2"))),
            photos = mapOf("p1" to p1, "p2" to p2),
        )
    }

    @Test
    fun createSaveLoadRoundTrip() {
        val s = populated(store.create("Buổi A", 100L))
        assertTrue(store.originalsDir(s.id).isDirectory)
        assertTrue(File(store.sessionDir(s.id), "thumbs").isDirectory)
        store.save(s)
        assertEquals(s, store.load(s.id))
    }

    @Test
    fun populatedSessionJsonRoundTrip() {
        val s = populated(Session("id", "n", 1L))
        val json = EditJson.encodeToString(Session.serializer(), s)
        assertEquals(s, EditJson.decodeFromString(Session.serializer(), json))
    }

    @Test
    fun listNewestFirst() {
        val a = store.create("A", 100L)
        val b = store.create("B", 300L)
        val c = store.create("C", 200L)
        listOf(a, b, c).forEach(store::save)
        assertEquals(listOf(b.id, c.id, a.id), store.list().map { it.id })
    }

    @Test
    fun corruptJsonFallsBackToBak() {
        val s = store.create("A", 1L)
        store.save(s)
        store.save(s.copy(name = "A2"))
        File(store.sessionDir(s.id), "session.json").writeText("{garbage")
        assertEquals(s, store.load(s.id))
    }

    @Test
    fun bothCorruptReturnsNullAndListLogs() {
        val s = store.create("A", 1L)
        store.save(s)
        store.save(s)
        File(store.sessionDir(s.id), "session.json").writeText("junk")
        File(store.sessionDir(s.id), "session.json.bak").writeText("junk")
        assertNull(store.load(s.id))
        logs.clear()
        assertEquals(emptyList(), store.list())
        assertTrue(logs.any { s.id in it })
    }

    @Test
    fun noPartFilesAfterSave() {
        val s = store.create("A", 1L)
        store.save(s)
        store.save(s)
        assertEquals(emptyList(), store.sessionDir(s.id).listFiles()!!.filter { it.name.endsWith(".part") })
    }

    @Test
    fun deleteRemovesDirectory() {
        val s = store.create("A", 1L)
        store.save(s)
        store.delete(s.id)
        assertFalse(store.sessionDir(s.id).exists())
        assertNull(store.load(s.id))
    }

    @Test
    fun atomicFilesOverwriteLeavesNoPart() {
        val f = File(root, "x.txt")
        AtomicFiles.writeText(f, "one")
        AtomicFiles.writeText(f, "two")
        assertEquals("two", f.readText())
        assertFalse(File(root, "x.txt.part").exists())
    }
}

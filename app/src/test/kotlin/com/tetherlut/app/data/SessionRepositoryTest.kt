package com.tetherlut.app.data

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.inpaint.PatchStore
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.SavedInfo
import com.tetherlut.edit.session.SessionOps
import com.tetherlut.edit.store.Cleanup
import com.tetherlut.edit.store.SessionStore
import com.tetherlut.edit.store.SettingsStore
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SessionRepositoryTest {
    private lateinit var dir: File
    private lateinit var store: SessionStore
    private lateinit var settings: SettingsStore
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val t0 = LocalDateTime.of(2026, 12, 10, 14, 30).atZone(zone).toInstant().toEpochMilli()
    private var now = t0
    private val logs = mutableListOf<String>()

    @Before fun setUp() {
        dir = Files.createTempDirectory("repo").toFile()
        store = SessionStore(File(dir, "sessions")) { logs += it }
        settings = SettingsStore(File(dir, "settings.json"))
    }

    @After fun tearDown() { dir.deleteRecursively() }

    private fun repo() = SessionRepository(store, settings, { now }, { synchronized(logs) { logs += it } }, zone)

    private fun photo(id: String, captureMs: Long, addedMs: Long = now, saved: SavedInfo? = null) = Photo(
        id = id,
        file = "originals/$id.jpg",
        displayName = "$id.jpg",
        source = PhotoSource.LIBRARY,
        captureTimeMs = captureMs,
        addedAtMs = addedMs,
        saved = saved,
    )

    @Test fun `create null dat ten mac dinh theo gio trong zone`() = runBlocking {
        val r = repo()
        val s = r.create(null)
        assertEquals("Buổi 10/12 14:30", s.name)
        assertEquals(t0, s.createdAtMs)
        assertEquals(listOf(s.id), r.sessions.value.map { it.id })
        assertEquals("Buổi 10/12 14:30", store.load(s.id)?.name)
    }

    @Test fun `create co ten giu ten`() = runBlocking {
        val s = repo().create("Lan & Minh")
        assertEquals("Lan & Minh", s.name)
    }

    @Test fun `addPhotos chia canh theo gap trong Settings`() = runBlocking {
        settings.update { it.copy(sceneGapMinutes = 5) }
        val r = repo()
        val s = r.create(null)
        val min = 60_000L
        r.addPhotos(s.id, listOf(photo("a", t0), photo("b", t0 + 4 * min), photo("c", t0 + 10 * min)))
        val scenes = r.observe(s.id).value!!.scenes
        assertEquals(listOf(listOf("a", "b"), listOf("c")), scenes.map { it.photoIds })
        assertEquals(scenes, store.load(s.id)!!.scenes)
    }

    @Test fun `addPhotos mang chinh cua anh truoc sang anh moi va luu lai`() = runBlocking {
        val r = repo()
        val s = r.create(null)
        r.addPhotos(s.id, listOf(photo("a", t0, t0)))
        r.update(s.id) { SessionOps.edit(it, EditTarget.PHOTO, "a") { l -> l.with(Adjust.EXPOSURE, 20f) } }
        r.addPhotos(s.id, listOf(photo("b", t0 + 1, t0 + 1), photo("c", t0 + 2, t0 + 2)))
        val saved = store.load(s.id)!!
        for (id in listOf("b", "c")) assertEquals(20f, SessionOps.resolvedParams(saved, id)[Adjust.EXPOSURE])
        // Ảnh trùng id gửi lại không bị ghi đè.
        r.addPhotos(s.id, listOf(photo("a", t0, t0)))
        assertEquals(saved, store.load(s.id))
    }

    @Test fun `addPhotos voi gap lon gom chung mot canh`() = runBlocking {
        settings.update { it.copy(sceneGapMinutes = 30) }
        val r = repo()
        val s = r.create(null)
        val min = 60_000L
        r.addPhotos(s.id, listOf(photo("a", t0), photo("b", t0 + 4 * min), photo("c", t0 + 10 * min)))
        assertEquals(listOf(listOf("a", "b", "c")), r.observe(s.id).value!!.scenes.map { it.photoIds })
    }

    @Test fun `activeSessionId tao buoi moi khi buoi dang mo da bi xoa`() = runBlocking {
        val r = repo()
        val s = r.create(null)
        r.setActive(s.id)
        assertEquals(s.id, r.activeSessionId())
        r.delete(s.id)
        assertNull(r.observe(s.id).value)
        val active = r.activeSessionId()
        assertNotEquals(s.id, active)
        assertNotNull(store.load(active))
        assertEquals(active, settings.get().activeSessionId)
        assertEquals(active, r.activeSessionId())
        assertEquals(listOf(active), r.sessions.value.map { it.id })
    }

    @Test fun `repository moi doc lai buoi da luu`() = runBlocking {
        val s = repo().create("A")
        val again = repo()
        val observed = again.observe(s.id)
        again.load()
        assertEquals("A", observed.value?.name)
        assertEquals(listOf(s.id), again.sessions.value.map { it.id })
    }

    @Test fun `50 update song song khong mat cap nhat nao`() = runBlocking {
        val r = repo()
        val s = r.create(null)
        (0 until 50).map { i ->
            async(Dispatchers.Default) {
                r.update(s.id) { it.copy(photos = it.photos + ("p$i" to photo("p$i", t0 + i))) }
            }
        }.awaitAll()
        assertEquals(50, r.observe(s.id).value!!.photos.size)
        assertEquals(50, store.load(s.id)!!.photos.size)
    }

    @Test fun `update khi change nem loi giu buoi cu va ghi log`() = runBlocking {
        val r = repo()
        val s = r.create("A")
        r.update(s.id) { throw NoSuchElementException("không còn ảnh") }
        assertEquals("A", r.observe(s.id).value?.name)
        assertTrue(logs.any { it.contains("không còn ảnh") })
    }

    @Test fun `update khi change nem Error giu buoi cu va ghi log`() = runBlocking {
        val r = repo()
        val s = r.create("A")
        r.update(s.id) { throw OutOfMemoryError("hết bộ nhớ") }
        assertEquals("A", r.observe(s.id).value?.name)
        assertTrue(logs.any { it.contains("hết bộ nhớ") })
    }

    @Test fun `xoa buoi xoa ca manh va`() = runBlocking {
        val r = repo()
        val s = r.create(null)
        PatchStore(store.sessionDir(s.id)) {}.save("p1", "pa", IntArray(1), 1, 1)
        r.delete(s.id)
        assertFalse(File(store.sessionDir(s.id), "patches").exists())
    }

    @Test fun `cleanupExpired xoa file goc anh chua luu qua han va giu anh da luu`() = runBlocking {
        val r = repo()
        val s = r.create(null)
        val old = now
        r.addPhotos(
            s.id,
            listOf(
                photo("old", old, addedMs = old),
                photo("kept", old + 1, addedMs = old, saved = SavedInfo("content://x", "k", old)),
                photo("fresh", old + 2, addedMs = old + Cleanup.UNSAVED_TTL_MS),
            ),
        )
        val originals = store.originalsDir(s.id)
        listOf("old", "kept", "fresh").forEach { File(originals, "$it.jpg").writeText(it) }
        val thumbs = File(store.sessionDir(s.id), "thumbs")
        File(thumbs, "old_abc.jpg").writeText("t")
        val analysis = File(store.sessionDir(s.id), "analysis").apply { mkdirs() }
        listOf("old.json", "old.mask", "kept.json", "kept.mask").forEach { File(analysis, it).writeText("a") }

        val patches = PatchStore(store.sessionDir(s.id)) {}
        patches.save("old", "pa", IntArray(1), 1, 1)
        patches.save("kept", "pb", IntArray(1), 1, 1)

        now = old + Cleanup.UNSAVED_TTL_MS + 1
        val removed = r.cleanupExpired()

        assertEquals(1, removed)
        assertNull(patches.load("old", "pa"))
        assertFalse(File(store.sessionDir(s.id), "patches/old").exists())
        assertNotNull(patches.load("kept", "pb"))
        assertFalse(File(originals, "old.jpg").exists())
        assertFalse(File(thumbs, "old_abc.jpg").exists())
        assertFalse(File(analysis, "old.json").exists())
        assertFalse(File(analysis, "old.mask").exists())
        assertTrue(File(analysis, "kept.json").exists())
        assertTrue(File(analysis, "kept.mask").exists())
        assertTrue(File(originals, "kept.jpg").exists())
        assertTrue(File(originals, "fresh.jpg").exists())
        val after = r.observe(s.id).value!!
        assertEquals(setOf("kept", "fresh"), after.photos.keys)
        assertEquals(setOf("kept", "fresh"), store.load(s.id)!!.photos.keys)
        assertTrue(after.scenes.all { sc -> sc.photoIds.none { it == "old" } })
    }

    @Test fun `activeId theo setActive va delete`() = runBlocking {
        val r = repo()
        val a = r.create("A")
        r.setActive("b")
        assertEquals("b", r.activeId.value)
        r.setActive(a.id)
        assertEquals(a.id, r.activeId.value)
        r.delete(a.id)
        assertNull(r.activeId.value)
    }

    @Test fun `activeId doc tu Cai dat sau load`() = runBlocking {
        settings.update { it.copy(activeSessionId = "a") }
        val r = repo()
        assertNull(r.activeId.value)
        r.load()
        assertEquals("a", r.activeId.value)
    }

    @Test fun `activeSessionId tao buoi moi thi activeId la id moi`() = runBlocking {
        val r = repo()
        val id = r.activeSessionId()
        assertEquals(id, r.activeId.value)
    }
}

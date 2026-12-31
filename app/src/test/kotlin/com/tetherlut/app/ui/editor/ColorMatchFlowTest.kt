package com.tetherlut.app.ui.editor

import com.tetherlut.edit.Adjust
import com.tetherlut.edit.EditLayer
import com.tetherlut.edit.LutRef
import com.tetherlut.edit.colormatch.ColorMatch
import com.tetherlut.edit.lut.CubeParser
import com.tetherlut.edit.lut.LutLibrary
import com.tetherlut.edit.session.EditTarget
import com.tetherlut.edit.session.Photo
import com.tetherlut.edit.session.PhotoSource
import com.tetherlut.edit.session.Scene
import com.tetherlut.edit.session.Session
import com.tetherlut.edit.session.SessionOps
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ColorMatchFlowTest {
    private lateinit var dir: File
    private lateinit var lib: LutLibrary
    private var session = Session(
        id = "s",
        name = "Buổi",
        createdAtMs = 0,
        scenes = listOf(Scene("c1", "Cảnh", photoIds = listOf("p1"))),
        photos = mapOf("p1" to Photo("p1", "p1.jpg", "p1.jpg", PhotoSource.LIBRARY, 1, 1)),
    )

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private val gray = IntArray(64) { argb(128, 128, 128) }
    /** Ảnh mẫu phủ tông xanh: tường, đường, mây đều ngả lam. */
    private val bluish = IntArray(64) { val v = 40 + it * 3; argb(v - 12, v, minOf(255, v + 22)) }

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("colormatch").toFile()
        lib = LutLibrary(dir).also { it.load() }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun flow(
        current: suspend () -> IntArray = { gray },
        library: LutLibrary = lib,
        now: LocalDateTime = LocalDateTime.of(2026, 12, 12, 9, 5),
    ) = ColorMatchFlow(
        decodeCurrent = current,
        library = { library },
        apply = { e -> session = SessionOps.edit(session, EditTarget.PHOTO, "p1") { it.withMatchedLut(e.id) } },
        clock = { now },
    )

    @Test
    fun `them mot LUT vao nhom Tu anh mau va ap len anh voi cuong do 100`() = runBlocking {
        val result = flow().run({ bluish }, "Xanh biển")
        val entry = (result as ColorMatchResult.Done).entry
        val group = lib.groupByName(ColorMatch.GROUP_NAME)
        assertNotNull(group)
        assertEquals(group!!.id, entry.groupId)
        assertEquals("Xanh biển", entry.name)
        assertEquals(1, lib.entries.count { it.groupId == group.id })
        val layer = session.photos.getValue("p1").layer
        assertEquals(LutRef.Use(entry.id), layer.lutId)
        assertEquals(100f, layer.values[Adjust.LUT_STRENGTH]!!, 0f)
        // LUT đã nướng nghiêng về xanh như ảnh mẫu.
        val out = FloatArray(3)
        lib.get(entry.id)!!.sample(0.5f, 0.5f, 0.5f, out)
        assertTrue(out[2] > out[0])
    }

    @Test
    fun `nhom da co thi dung lai`() = runBlocking {
        flow().run({ bluish }, "A")
        flow().run({ bluish }, "B")
        assertEquals(1, lib.groups.count { it.name == ColorMatch.GROUP_NAME })
        assertEquals(2, lib.entries.count { it.groupId == lib.groupByName(ColorMatch.GROUP_NAME)!!.id })
    }

    @Test
    fun `ap len anh la mot buoc hoan tac`() = runBlocking {
        flow().run({ bluish }, "A")
        assertNotNull(session.photos.getValue("p1").layer.lutId)
        session = SessionOps.undo(session, "p1")
        val layer = session.photos.getValue("p1").layer
        assertNull(layer.lutId)
        assertNull(layer.values[Adjust.LUT_STRENGTH])
    }

    @Test
    fun `ten trong dung ten mac dinh va tep cube mang tieu de do`() = runBlocking {
        val result = flow().run({ bluish }, "   ") as ColorMatchResult.Done
        assertEquals("Mẫu 12/12 09:05", result.entry.name)
        val text = File(dir, "${result.entry.id}.cube").readText()
        assertEquals("Mẫu 12/12 09:05", CubeParser.parse(text).title)
    }

    @Test
    fun `loi giai ma anh mau khong dong vao thu vien hay anh`() = runBlocking {
        val result = flow().run({ throw IllegalArgumentException("hỏng") }, "A")
        assertEquals(ColorMatchResult.ReferenceUnreadable, result)
        assertNull(lib.groupByName(ColorMatch.GROUP_NAME))
        assertNull(session.photos.getValue("p1").layer.lutId)
    }

    @Test
    fun `loi giai ma anh dang sua khong doi gi`() = runBlocking {
        val result = flow(current = { throw OutOfMemoryError() }).run({ bluish }, "A")
        assertEquals(ColorMatchResult.CurrentUnreadable, result)
        assertNull(lib.groupByName(ColorMatch.GROUP_NAME))
        assertNull(session.photos.getValue("p1").layer.lutId)
    }

    @Test
    fun `thu vien nem loi thi bao LibraryFailed va khong doi anh`() = runBlocking {
        // Thư mục thư viện là một tệp thường: mọi lần ghi (lưu chỉ mục) đều thất bại.
        val notADir = File(dir, "x").also { it.writeText("không phải thư mục") }
        val result = flow(library = LutLibrary(notADir)).run({ bluish }, "A")
        assertEquals(ColorMatchResult.LibraryFailed, result)
        assertNull(session.photos.getValue("p1").layer.lutId)
    }

    @Test
    fun `layer helper dat LUT va cuong do trong cung mot lop`() {
        val l = EditLayer().withMatchedLut("id1")
        assertEquals(LutRef.Use("id1"), l.lutId)
        assertEquals(100f, l.values[Adjust.LUT_STRENGTH]!!, 0f)
    }
}

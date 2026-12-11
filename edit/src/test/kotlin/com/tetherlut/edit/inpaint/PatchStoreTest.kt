package com.tetherlut.edit.inpaint

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.Deflater
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PatchStoreTest {
    private val dir: File = Files.createTempDirectory("patches").toFile()
    private val logs = mutableListOf<String>()
    private val store = PatchStore(dir) { logs += it }

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun file(photo: String, patch: String): File =
        dir.walkTopDown().first { it.isFile && it.name.startsWith(patch) && it.path.contains(photo) }

    @Test
    fun roundTrip() {
        val px = IntArray(12) { (0x80 shl 24) or (it * 1000003) }
        store.save("p1", "a", px, 4, 3)
        val got = assertNotNull(store.load("p1", "a"))
        assertEquals(4, got.w)
        assertEquals(3, got.h)
        assertContentEquals(px, got.argb)
    }

    @Test
    fun missingAndCorruptReturnNull() {
        assertNull(store.load("p1", "none"))
        store.save("p1", "a", IntArray(4) { 7 }, 2, 2)
        val f = file("p1", "a")
        val b = f.readBytes()
        f.writeBytes(b.copyOf(b.size - 3))
        assertNull(store.load("p1", "a"))
        f.writeBytes(byteArrayOf(1, 2, 3))
        assertNull(store.load("p1", "a"))
        val bad = b.copyOf()
        bad[0] = 'X'.code.toByte()
        f.writeBytes(bad)
        assertNull(store.load("p1", "a"))
        assertTrue(logs.isNotEmpty())
    }

    private fun raw(w: Int, h: Int, payload: Int): ByteArray {
        val head = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .put("TLPT".toByteArray()).putInt(w).putInt(h).array()
        val d = Deflater()
        d.setInput(ByteArray(payload))
        d.finish()
        val buf = ByteArray(payload + 64)
        val n = d.deflate(buf)
        d.end()
        return head + buf.copyOf(n)
    }

    @Test
    fun sizeMismatchAndHugeRejected() {
        store.save("p1", "a", IntArray(4), 2, 2)
        val f = file("p1", "a")
        f.writeBytes(raw(2, 2, 15))
        assertNull(store.load("p1", "a"))
        f.writeBytes(raw(5000, 5000, 100))
        assertNull(store.load("p1", "a"))
        f.writeBytes(raw(0, 4, 0))
        assertNull(store.load("p1", "a"))
        f.writeBytes(raw(2, 2, 16))
        assertNotNull(store.load("p1", "a"))
    }

    @Test
    fun saveEnforcesTheSameSizeCapAsLoad() {
        val over = 4097   // 4097 * 4097 > MAX_PIXELS
        assertFailsWith<IllegalArgumentException> { store.save("p1", "big", IntArray(over * over), over, over) }
        assertFailsWith<IllegalArgumentException> { store.save("p1", "zero", IntArray(0), 0, 5) }
        assertNull(store.load("p1", "big"))
        val ok = 2048
        store.save("p1", "max", IntArray(ok * ok), ok, ok)
        assertEquals(ok, store.load("p1", "max")!!.w)
    }

    @Test
    fun invalidIdsRejected() {
        assertFailsWith<IllegalArgumentException> { store.save("../x", "a", IntArray(1), 1, 1) }
        assertFailsWith<IllegalArgumentException> { store.save("p1", "a/b", IntArray(1), 1, 1) }
        assertFailsWith<IllegalArgumentException> { store.save("p1", "", IntArray(1), 1, 1) }
        assertNull(store.load("..", "a"))
        assertNull(store.load("p1", "a.b"))
        assertNull(store.load("p1", "x".repeat(65)))
    }

    @Test
    fun implausiblySmallCompressedFileRejected() {
        store.save("p1", "a", IntArray(4), 2, 2)
        val head = ByteBuffer.allocate(14).order(ByteOrder.LITTLE_ENDIAN)
            .put("TLPT".toByteArray()).putInt(4096).putInt(4096).put(0).put(0).array()
        file("p1", "a").writeBytes(head)
        assertNull(store.load("p1", "a"))
    }

    @Test
    fun deleteUnreferencedKeepsListed() {
        for (id in listOf("a", "b", "c")) store.save("p1", id, IntArray(1), 1, 1)
        store.save("p2", "z", IntArray(1), 1, 1)
        store.deleteUnreferenced("p1", setOf("b"))
        assertNull(store.load("p1", "a"))
        assertNotNull(store.load("p1", "b"))
        assertNull(store.load("p1", "c"))
        assertNotNull(store.load("p2", "z"))
        assertFalse(dir.walkTopDown().any { it.name.endsWith(".part") })
    }

    @Test
    fun deleteRemovesOnlyOnePatchAndIgnoresBadIds() {
        for (id in listOf("a", "b")) store.save("p1", id, IntArray(1), 1, 1)
        store.delete("p1", "a")
        assertNull(store.load("p1", "a"))
        assertNotNull(store.load("p1", "b"))
        store.delete("p1", "missing")
        store.delete("../p1", "b")
        store.delete("p1", "../b")
        assertNotNull(store.load("p1", "b"))
    }

    @Test
    fun deletePhotoRemovesAllItsPatchesAndTheDirectory() {
        for (id in listOf("a", "b")) store.save("p1", id, IntArray(1), 1, 1)
        store.save("p2", "z", IntArray(1), 1, 1)
        store.deletePhoto("p1")
        assertNull(store.load("p1", "a"))
        assertFalse(File(dir, "patches/p1").exists())
        assertNotNull(store.load("p2", "z"))
        store.deletePhoto("../p2")
        assertNotNull(store.load("p2", "z"))
    }
}

package com.tetherlut.edit.beauty

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnalysisStoreTest {
    private val dir: File = Files.createTempDirectory("analysis").toFile()
    private val logs = mutableListOf<String>()
    private val store = AnalysisStore(dir) { logs += it }

    @AfterTest
    fun cleanup() {
        dir.deleteRecursively()
    }

    private fun analysis() = PhotoAnalysis(
        imageW = 4000,
        imageH = 3000,
        faces = listOf(SyntheticFace.frontal(0.3f), SyntheticFace.frontal(0.7f)),
        maskW = 4,
        maskH = 3,
    )

    private fun mask() = CategoryMask(4, 3, ByteArray(12) { (it % 6).toByte() })

    private val jsonFile get() = File(dir, "analysis/p1.json")
    private val maskFile get() = File(dir, "analysis/p1.mask")

    @Test
    fun roundTripIsEqual() {
        val a = analysis()
        store.save("p1", a, mask())
        val (a2, m2) = assertNotNull(store.load("p1"))
        assertEquals(a, a2)
        assertEquals(a.key, a2.key)
        assertEquals(4, m2.w)
        assertEquals(3, m2.h)
        assertContentEquals(mask().data, m2.data)
        assertTrue(dir.walkTopDown().none { it.name.endsWith(".part") })
    }

    @Test
    fun missingGivesNull() {
        assertNull(store.load("nope"))
    }

    @Test
    fun badMagicGivesNullAndLogs() {
        store.save("p1", analysis(), mask())
        val b = maskFile.readBytes()
        b[0] = 'X'.code.toByte()
        maskFile.writeBytes(b)
        assertNull(store.load("p1"))
        assertTrue(logs.isNotEmpty())
    }

    @Test
    fun truncatedMaskGivesNullAndLogs() {
        store.save("p1", analysis(), mask())
        maskFile.writeBytes(maskFile.readBytes().copyOf(maskFile.length().toInt() - 1))
        assertNull(store.load("p1"))
        assertTrue(logs.isNotEmpty())
    }

    @Test
    fun oversizedHeaderGivesNull() {
        store.save("p1", analysis(), mask())
        val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .put("TLMK".toByteArray()).putInt(5000).putInt(5000).array()
        maskFile.writeBytes(header + ByteArray(16))
        assertNull(store.load("p1"))
        assertTrue(logs.isNotEmpty())
    }

    @Test
    fun corruptJsonGivesNull() {
        store.save("p1", analysis(), mask())
        jsonFile.writeText("{not json")
        assertNull(store.load("p1"))
        assertTrue(logs.isNotEmpty())
    }

    @Test
    fun deleteRemovesBothFiles() {
        store.save("p1", analysis(), mask())
        assertTrue(jsonFile.exists() && maskFile.exists())
        store.delete("p1")
        assertFalse(jsonFile.exists())
        assertFalse(maskFile.exists())
        store.delete("p1")
    }

    @Test
    fun keyChangesWhenOneLandmarkChanges() {
        val a = analysis()
        val lm = a.faces[0].landmarks.copyOf().also { it[10] += 0.001f }
        val b = a.copy(faces = listOf(FaceData(lm), a.faces[1]))
        assertNotEquals(a.key, b.key)
        assertEquals(a.key, analysis().key)
        assertTrue(Regex("v1-[0-9a-f]{16}").matches(a.key), a.key)
    }
}

package com.tetherlut.ptp.canon

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals

internal fun le32(v: Long): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v.toInt()).array()

/** Dựng một bản ghi ObjectAddedEx (0xC181) hoặc ObjectAddedEx64 (0xC1A7). */
internal fun objectAddedRecord(
    handle: Long,
    format: Int,
    size: Long,
    name: String,
    is64: Boolean = false,
    storage: Long = 0x00010001,
): ByteArray {
    val nameOffset = if (is64) 0x2C else 0x28
    val total = (nameOffset + name.length + 1 + 3) / 4 * 4
    val b = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
    b.putInt(0, total)
    b.putInt(4, if (is64) 0xC1A7 else 0xC181)
    b.putInt(8, handle.toInt())
    b.putInt(0xC, storage.toInt())
    b.putShort(0x10, format.toShort())
    if (is64) b.putLong(0x1C, size) else b.putInt(0x1C, size.toInt())
    val nb = name.toByteArray(Charsets.US_ASCII)
    for (i in nb.indices) b.put(nameOffset + i, nb[i])
    return b.array()
}

internal fun terminator(): ByteArray = ByteArray(8).also { it[0] = 8 }

internal fun events(vararg parts: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    parts.forEach { out.write(it) }
    out.write(terminator())
    return out.toByteArray()
}

class CanonEventsTest {
    private val expected = CanonObjectAdded(0x90000001.toInt(), 0x10001, 0x3801, 9_000_000, "IMG_1234.JPG")

    @Test
    fun `parseCanonEvents 0xC181`() {
        val data = events(objectAddedRecord(0x90000001, 0x3801, 9_000_000, "IMG_1234.JPG"))
        assertEquals(listOf(expected), parseCanonEvents(data))
    }

    @Test
    fun `parseCanonEvents 0xC1A7`() {
        val data = events(objectAddedRecord(0x90000001, 0x3801, 9_000_000, "IMG_1234.JPG", is64 = true))
        assertEquals(listOf(expected), parseCanonEvents(data))
    }

    @Test
    fun `parseCanonEvents bo qua ban ghi la`() {
        val other = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).putInt(20).putInt(0xC189).array()
        val data = events(other, objectAddedRecord(0x90000001, 0x3801, 9_000_000, "IMG_1234.JPG"))
        assertEquals(listOf(expected), parseCanonEvents(data))
    }

    @Test
    fun `parseCanonEvents du lieu cut`() {
        val first = objectAddedRecord(0x90000001, 0x3801, 9_000_000, "IMG_1234.JPG")
        val second = objectAddedRecord(0x90000002, 0xB108, 30_000_000, "IMG_1234.CR3")
        val data = first + second.copyOfRange(0, second.size - 6)
        assertEquals(listOf(expected), parseCanonEvents(data))
    }
}
